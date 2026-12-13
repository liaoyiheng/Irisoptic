package app.irisoptic.app

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import app.irisoptic.corebridge.CoreCallResult
import app.irisoptic.corebridge.CoreError
import app.irisoptic.corebridge.IrisCoreGateway
import app.irisoptic.corebridge.NativeIrisCoreGatewayFactory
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class IrisApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        installIrisImageLoader(this)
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
    private fun instance(): IrisCoreGateway? {
        if (closed) return null
        return delegate ?: open().also { delegate = it }
    }
    override suspend fun callJson(method: String, paramsJson: String): CoreCallResult = withContext(Dispatchers.IO) {
        instance()?.callJson(method, paramsJson) ?: CoreCallResult.Failure(CoreError("CORE_CLOSED", "核心已关闭"))
    }
    override fun startSourceSearch(paramsJson: String, onEvent: (String) -> Unit): Long = checkNotNull(delegate).startSourceSearch(paramsJson, onEvent)
    override fun cancelRequest(requestId: Long) { delegate?.cancelRequest(requestId) }
    override fun subscribeEvents(onEvent: (String) -> Unit): Long = checkNotNull(delegate).subscribeEvents(onEvent)
    override fun unsubscribeEvents(subId: Long) { delegate?.unsubscribeEvents(subId) }
    @Synchronized
    override fun close() {
        closed = true
        delegate?.close()
        delegate = null
    }
}
