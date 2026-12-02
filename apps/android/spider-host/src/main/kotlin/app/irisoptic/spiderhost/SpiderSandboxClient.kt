package app.irisoptic.spiderhost

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Main-process IPC client for [SpiderSandboxService].
 * Supports call timeouts, disconnect failure propagation, and automatic reconnect on next call.
 */
class SpiderSandboxClient(
    context: Context,
    private val connectTimeoutMs: Long = DEFAULT_CONNECT_TIMEOUT_MS,
    private val ipcGraceMs: Long = DEFAULT_IPC_GRACE_MS,
) : Closeable {

    private val appContext = context.applicationContext
    private val closed = AtomicBoolean(false)
    private val requestSeq = AtomicLong(1L)
    private val pending = ConcurrentHashMap<Long, PendingCall>()

    private val replyThread = HandlerThread("iris-spider-client-ipc").apply { start() }
    private val replyMessenger = Messenger(ReplyHandler(replyThread.looper))

    private val connectionLock = Any()
    @Volatile
    private var serviceMessenger: Messenger? = null
    @Volatile
    private var isBound: Boolean = false
    private var connectLatch = CountDownLatch(1)

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            synchronized(connectionLock) {
                serviceMessenger = service?.let(::Messenger)
                connectLatch.countDown()
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            handleDisconnect("Spider sandbox process disconnected unexpectedly")
        }

        override fun onBindingDied(name: ComponentName?) {
            handleDisconnect("Spider sandbox binding died")
            synchronized(connectionLock) {
                unbindLocked()
            }
        }
    }

    fun execute(
        jarPath: String,
        className: String,
        call: SpiderCallRequest,
        expectedSha256: String? = null,
        initExtend: String = "",
        siteKey: String = "",
    ): SpiderCallResult {
        if (closed.get()) {
            return SpiderCallResult.failure("SpiderSandboxClient is closed")
        }
        if (call.timeoutMs <= 0L) {
            return SpiderCallResult.failure("Invalid timeoutMs: ${call.timeoutMs}")
        }

        val remote = ensureConnected()
            ?: return SpiderCallResult.failure(
                "Failed to connect to SpiderSandboxService within ${connectTimeoutMs}ms"
            )

        val requestId = requestSeq.getAndIncrement()
        val pendingCall = PendingCall()
        pending[requestId] = pendingCall

        val request = SpiderSandboxRequest(
            requestId = requestId,
            jarPath = jarPath,
            expectedSha256 = expectedSha256,
            className = className,
            initExtend = initExtend,
            call = call,
            siteKey = siteKey,
        )

        val message = Message.obtain(null, SpiderSandboxProtocol.MSG_EXECUTE).apply {
            replyTo = replyMessenger
            data = SpiderSandboxProtocol.toBundle(request)
        }

        try {
            remote.send(message)
        } catch (e: RemoteException) {
            pending.remove(requestId)
            handleDisconnect("Spider sandbox remote send failed: ${e.message ?: e::class.java.simpleName}")
            return SpiderCallResult.failure(
                "Spider sandbox IPC send failed: ${e.message ?: e::class.java.simpleName}"
            )
        }

        val totalWaitMs = call.timeoutMs + ipcGraceMs
        return try {
            val completed = pendingCall.latch.await(totalWaitMs, TimeUnit.MILLISECONDS)
            if (!completed) {
                pending.remove(requestId)
                SpiderCallResult.failure(
                    "Spider sandbox IPC timed out after ${totalWaitMs}ms"
                )
            } else {
                pendingCall.result.get()
                    ?: SpiderCallResult.failure("Spider sandbox returned empty result")
            }
        } catch (_: InterruptedException) {
            pending.remove(requestId)
            Thread.currentThread().interrupt()
            SpiderCallResult.failure("Spider sandbox call interrupted")
        }
    }

    fun destroyRemoteSpiders() {
        val remote = serviceMessenger ?: return
        runCatching {
            remote.send(Message.obtain(null, SpiderSandboxProtocol.MSG_DESTROY_ALL))
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        destroyRemoteSpiders()
        handleDisconnect("SpiderSandboxClient closed")
        synchronized(connectionLock) {
            unbindLocked()
        }
        replyThread.quitSafely()
    }

    private fun ensureConnected(): Messenger? {
        serviceMessenger?.let { return it }

        val latchToAwait: CountDownLatch
        synchronized(connectionLock) {
            serviceMessenger?.let { return it }
            if (!isBound) {
                connectLatch = CountDownLatch(1)
                val intent = Intent(appContext, SpiderSandboxService::class.java)
                val bound = appContext.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
                if (!bound) {
                    return null
                }
                isBound = true
            }
            latchToAwait = connectLatch
        }

        return try {
            if (latchToAwait.await(connectTimeoutMs, TimeUnit.MILLISECONDS)) {
                serviceMessenger
            } else {
                null
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        }
    }

    private fun handleDisconnect(reason: String) {
        synchronized(connectionLock) {
            serviceMessenger = null
            connectLatch = CountDownLatch(1)
        }
        val iterator = pending.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            iterator.remove()
            entry.value.complete(SpiderCallResult.failure(reason))
        }
    }

    private fun unbindLocked() {
        if (!isBound) return
        isBound = false
        serviceMessenger = null
        runCatching { appContext.unbindService(serviceConnection) }
    }

    private inner class ReplyHandler(looper: Looper) : Handler(looper) {
        override fun handleMessage(msg: Message) {
            if (msg.what != SpiderSandboxProtocol.MSG_RESULT) {
                super.handleMessage(msg)
                return
            }
            val (requestId, result) = SpiderSandboxProtocol.fromResultBundle(msg.data)
            pending.remove(requestId)?.complete(result)
        }
    }

    private class PendingCall {
        val latch = CountDownLatch(1)
        val result = AtomicReference<SpiderCallResult>()

        fun complete(callResult: SpiderCallResult) {
            if (result.compareAndSet(null, callResult)) {
                latch.countDown()
            }
        }
    }

    companion object {
        const val DEFAULT_CONNECT_TIMEOUT_MS: Long = 5_000L
        const val DEFAULT_IPC_GRACE_MS: Long = 1_500L
    }
}
