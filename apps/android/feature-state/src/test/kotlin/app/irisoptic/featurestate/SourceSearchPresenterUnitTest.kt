package app.irisoptic.featurestate

import app.irisoptic.corebridge.CoreCallResult
import app.irisoptic.corebridge.CoreError
import app.irisoptic.corebridge.IrisCoreGateway
import app.irisoptic.corebridge.PreviewIrisCoreGateway
import app.irisoptic.corebridge.obj
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SourceSearchPresenterUnitTest {
    @Test fun runtimeExceptionDuringSearchStartReportsErrorAndClearsSearching() = runTest {
        val preview = PreviewIrisCoreGateway(backgroundScope)
        val gateway = object : IrisCoreGateway by preview {
            override suspend fun callJson(method: String, paramsJson: String): CoreCallResult =
                if (method == "source_pack.status") CoreCallResult.Success(obj("installed" to true))
                else preview.callJson(method, paramsJson)

            override fun startSourceSearch(paramsJson: String, onEvent: (String) -> Unit): Long {
                throw IllegalStateException("Search startup failed")
            }
        }
        val errors = mutableListOf<CoreError>()
        val runtime = FeatureRuntime(gateway, this, onError = { errors.add(it) })
        val playback = PlaybackPresenter(runtime, null, simulatePreview = false, thumbnailCapture = null)
        val presenter = SourceSearchPresenter(runtime, playback)

        presenter.search("样本剧")
        assertTrue(presenter.state.value.searching)
        runCurrent()

        assertFalse(presenter.state.value.searching)
        assertNull(presenter.state.value.requestId)
        assertEquals(listOf(CoreError("SEARCH_START_FAILED", "无法启动片源搜索", true)), errors)
    }
}
