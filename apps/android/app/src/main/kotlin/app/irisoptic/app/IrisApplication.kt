package app.irisoptic.app

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import app.irisoptic.corebridge.CoreCallResult
import app.irisoptic.corebridge.CoreError
import app.irisoptic.corebridge.IrisBridgeLoader
import app.irisoptic.corebridge.IrisCoreGateway
import app.irisoptic.corebridge.NativeIrisCoreGatewayFactory
import app.irisoptic.corebridge.obj
import app.irisoptic.designsystem.IrisHistoryThumbStore
import app.irisoptic.designsystem.installIrisImageLoader
import app.irisoptic.featurestate.HISTORY_THUMBNAIL_DIRECTORY
import app.irisoptic.featurestate.IrisAppContainer
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.PlaybackThumbnailCapture
import app.irisoptic.platform.KeystoreSecureStore
import app.irisoptic.player.engine.SurfacePlayerFrameCapture
import app.irisoptic.player.engine.UnifiedIrisPlayerController
import app.irisoptic.player.exo.ExoPlayerEngine
import app.irisoptic.player.mpv.MpvPlayerEngine
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class IrisApplication : Application() {
    private val warmupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        installIrisImageLoader(this)
        warmupScope.launch {
            runCatching { IrisBridgeLoader.load() }
                .onFailure { Log.w("IrisApplication", "Native bridge warmup failed", it) }
        }
        warmupScope.launch {
            runCatching {
                // Coil 2 is a runtime dependency of this module through :designsystem.
                Class.forName("coil.Coil").getMethod("imageLoader", Context::class.java)
                    .invoke(null, this@IrisApplication)
            }.onFailure { Log.w("IrisApplication", "Image loader warmup failed", it) }
        }
    }

    fun viewModelFactory(preview: Boolean = false, isTv: Boolean = false): ViewModelProvider.Factory =
        object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T = modelClass.cast(IrisAppViewModel(createContainer(preview, isTv)))!!
        }

    fun createContainer(preview: Boolean = false, isTv: Boolean = false): IrisAppContainer {
        val gateway = DeferredCoreGateway {
            NativeIrisCoreGatewayFactory.create(filesDir.resolve("irisoptic.sqlite").absolutePath, cacheDir.absolutePath,
                KeystoreSecureStore(this), preview)
        }
        return IrisAppContainer(gateway, controllerFactory = { scope ->
            UnifiedIrisPlayerController(ExoPlayerEngine(this), MpvPlayerEngine(this), scope)
        }, canSend = !isTv, canReceive = isTv, thumbnailCaptureFactory = ::createThumbnailCapture)
    }

    private fun createThumbnailCapture(controller: UnifiedIrisPlayerController): PlaybackThumbnailCapture {
        val capture = SurfacePlayerFrameCapture(controller)
        val store = IrisHistoryThumbStore(filesDir.resolve(HISTORY_THUMBNAIL_DIRECTORY))
        return PlaybackThumbnailCapture { checkpoint ->
            val frame = capture.capture(checkpoint.engineRequestId, checkpoint.positionMs) ?: return@PlaybackThumbnailCapture null
            try {
                withContext(Dispatchers.IO) {
                    val buffer = ByteArrayOutputStream()
                    if (!frame.bitmap.compress(Bitmap.CompressFormat.JPEG, 85, buffer)) return@withContext null
                    store.write(buffer.toByteArray(), *checkpoint.storageKeyParts())
                }
            } catch (_: IOException) {
                null
            } finally {
                frame.bitmap.recycle()
            }
        }
    }
}

private class DeferredCoreGateway(private val open: () -> IrisCoreGateway) : IrisCoreGateway {
    private var delegate: IrisCoreGateway? = null
    private var closed = false

    @Synchronized
    private fun ensureDelegate(): IrisCoreGateway? {
        if (closed) return null
        return delegate ?: open().also { delegate = it }
    }

    override suspend fun callJson(method: String, paramsJson: String): CoreCallResult = withContext(Dispatchers.IO) {
        ensureDelegate()?.callJson(method, paramsJson) ?: CoreCallResult.Failure(CoreError("CORE_CLOSED", "核心已关闭"))
    }

    override fun startSourceSearch(paramsJson: String, onEvent: (String) -> Unit): Long {
        synchronized(this) {
            ensureDelegate()?.let { return it.startSourceSearch(paramsJson, onEvent) }
        }
        onEvent(obj(
            "kind" to "search_finished", "requestId" to 0, "outcome" to "failed",
            "error" to obj("code" to "CORE_CLOSED", "message" to "核心已关闭"),
        ).toString())
        return 0L
    }

    @Synchronized
    override fun cancelRequest(requestId: Long) {
        delegate?.cancelRequest(requestId)
    }

    @Synchronized
    override fun subscribeEvents(onEvent: (String) -> Unit): Long =
        ensureDelegate()?.subscribeEvents(onEvent) ?: 0L

    @Synchronized
    override fun unsubscribeEvents(subId: Long) {
        delegate?.unsubscribeEvents(subId)
    }

    override fun close() {
        val instance = synchronized(this) {
            closed = true
            delegate.also { delegate = null }
        }
        instance?.close()
    }
}
