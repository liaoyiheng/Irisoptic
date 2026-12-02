package app.irisoptic.spiderhost

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import com.github.catvod.crawler.SpiderDebug
import java.io.File

/**
 * Isolated process (`:spider`) host service for executing third-party CatVod JAR spiders
 * concurrently and serving localhost `/proxy` playback streams.
 */
class SpiderSandboxService : Service() {

    private lateinit var ipcThread: HandlerThread
    private lateinit var messenger: Messenger
    private lateinit var loader: JarSpiderLoader
    private lateinit var dispatcher: SpiderSandboxDispatcher
    private var proxyServer: SpiderLocalProxyServer? = null

    override fun onCreate() {
        super.onCreate()
        loader = JarSpiderLoader(File(cacheDir, "spider-sandbox"))
        dispatcher = SpiderSandboxDispatcher(
            loader = loader,
            context = applicationContext,
            proxyPortProvider = {
                proxyServer?.listeningPort?.takeIf { it > 0 }
                    ?: SpiderLocalProxyServer.activePortOrDefault()
            },
        )
        proxyServer = SpiderLocalProxyServer(
            spiderLookup = { siteKey -> dispatcher.findSpiderBySiteKey(siteKey) },
            fallbackSpiders = { dispatcher.activeSpiders() },
            jarProxyFallback = { params, siteKey -> loader.invokeJarProxy(params, siteKey) },
            onPortBound = { port -> loader.updateProxyPort(port) },
        ).also { server ->
            runCatching { server.start() }
                .onFailure { SpiderDebug.log(it) }
        }
        ipcThread = HandlerThread("iris-spider-sandbox-ipc").apply { start() }
        messenger = Messenger(IncomingHandler(ipcThread.looper))
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        dispatcher.shutdown()
        runCatching { proxyServer?.stop() }
        proxyServer = null
        ipcThread.quitSafely()
        super.onDestroy()
    }

    private inner class IncomingHandler(looper: Looper) : Handler(looper) {
        override fun handleMessage(msg: Message) {
            when (msg.what) {
                SpiderSandboxProtocol.MSG_EXECUTE -> handleExecuteAsync(msg)
                SpiderSandboxProtocol.MSG_DESTROY_ALL -> dispatcher.destroyAll()
                else -> super.handleMessage(msg)
            }
        }
    }

    private fun handleExecuteAsync(msg: Message) {
        val replyTo = msg.replyTo ?: return
        val data = Bundle(msg.data)
        val requestId = data.getLong(SpiderSandboxProtocol.KEY_REQUEST_ID, -1L)

        dispatcher.executeAsync(
            requestProvider = { SpiderSandboxProtocol.fromRequestBundle(data) },
            onResult = { result ->
                val reply = Message.obtain(null, SpiderSandboxProtocol.MSG_RESULT).apply {
                    this.data = SpiderSandboxProtocol.toResultBundle(requestId, result)
                }
                try {
                    replyTo.send(reply)
                } catch (_: RemoteException) {
                    // Caller process disconnected before receiving reply.
                }
            },
        )
    }
}
