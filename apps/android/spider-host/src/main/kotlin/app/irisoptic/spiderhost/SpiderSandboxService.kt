package app.irisoptic.spiderhost

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import com.github.catvod.crawler.Spider
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Isolated process (`:spider`) host service for executing third-party CatVod JAR spiders.
 * Communicates with the main process over [Messenger] + [android.os.Bundle].
 */
class SpiderSandboxService : Service() {

    private lateinit var ipcThread: HandlerThread
    private lateinit var messenger: Messenger
    private lateinit var loader: JarSpiderLoader
    private val executor = SpiderExecutor()
    private val loadedSpiders = ConcurrentHashMap<String, Spider>()

    override fun onCreate() {
        super.onCreate()
        loader = JarSpiderLoader(File(cacheDir, "spider-sandbox"))
        ipcThread = HandlerThread("iris-spider-sandbox-ipc").apply { start() }
        messenger = Messenger(IncomingHandler(ipcThread.looper))
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        destroyAllSpiders()
        executor.shutdown()
        ipcThread.quitSafely()
        super.onDestroy()
    }

    private inner class IncomingHandler(looper: Looper) : Handler(looper) {
        override fun handleMessage(msg: Message) {
            when (msg.what) {
                SpiderSandboxProtocol.MSG_EXECUTE -> handleExecute(msg)
                SpiderSandboxProtocol.MSG_DESTROY_ALL -> destroyAllSpiders()
                else -> super.handleMessage(msg)
            }
        }
    }

    private fun handleExecute(msg: Message) {
        val replyTo = msg.replyTo ?: return
        val data = msg.data
        val requestId = data.getLong(SpiderSandboxProtocol.KEY_REQUEST_ID, -1L)

        val result = try {
            val request = SpiderSandboxProtocol.fromRequestBundle(data)
            val spider = getOrLoadSpider(request)
            executor.execute(spider, request.call)
        } catch (t: Throwable) {
            val detail = t.message?.takeIf { it.isNotBlank() } ?: t::class.java.simpleName
            SpiderCallResult.failure("Sandbox execution failed: $detail")
        }

        val reply = Message.obtain(null, SpiderSandboxProtocol.MSG_RESULT).apply {
            this.data = SpiderSandboxProtocol.toResultBundle(requestId, result)
        }
        try {
            replyTo.send(reply)
        } catch (_: RemoteException) {
            // Caller process disconnected before receiving reply.
        }
    }

    private fun getOrLoadSpider(request: SpiderSandboxRequest): Spider {
        val cacheKey = "${request.jarPath}|${request.expectedSha256.orEmpty()}|${request.className}|${request.initExtend}"
        loadedSpiders[cacheKey]?.let { return it }

        val spider = loader.loadSpider(
            jarFile = File(request.jarPath),
            className = request.className,
            expectedSha256 = request.expectedSha256,
            context = applicationContext,
            extend = request.initExtend,
            invokeInit = true,
        )
        val existing = loadedSpiders.putIfAbsent(cacheKey, spider)
        if (existing != null) {
            runCatching { spider.destroy() }
            return existing
        }
        return spider
    }

    private fun destroyAllSpiders() {
        val iterator = loadedSpiders.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            iterator.remove()
            runCatching { entry.value.destroy() }
        }
    }
}
