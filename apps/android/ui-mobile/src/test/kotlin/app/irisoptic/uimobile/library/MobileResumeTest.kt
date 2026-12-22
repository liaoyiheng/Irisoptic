package app.irisoptic.uimobile.library

import app.irisoptic.corebridge.*
import app.irisoptic.featurestate.*
import app.irisoptic.player.engine.*
import app.irisoptic.uimobile.home.continueItems
import kotlinx.coroutines.runBlocking

object MobileResumeTest {
    private val key = obj("configId" to "pack", "siteKey" to "site", "itemId" to "item")
    private val raw = obj("mediaKey" to key, "title" to "作品", "episodeKey" to "old",
        "seasonNumber" to 2, "episodeNumber" to 7, "fileName" to "file", "siteName" to "原站",
        "thumbRef" to "frame", "positionMs" to 100, "durationMs" to 400)

    @JvmStatic
    fun main(args: Array<String>) {
        val sites = mapOf("site" to "映射名")
        val library = LibraryState(dramaContinue = listOf(raw), animeContinue = listOf(raw.with("siteName" to null)))
        val item = continueItems("movie", library, sites).single()
        check(item == continueItems("tv", library, sites).single())
        check(item.siteName == "原站" && item.progress == .25f && item.thumbnailRef == "frame")
        check(item.episodeName == "第2季 第7集 · file")
        check(continueItems("anime", library, sites).single().siteName == "映射名")
        check(continueItems("movie", LibraryState(), sites).isEmpty())
        for (code in listOf("SITE_UNAVAILABLE", "SHARE_INVALID", "EPISODE_UNAVAILABLE", "DETAIL_UNAVAILABLE")) {
            val error = resolveHistoryResumeAction(item, historyFailure(code, "")) as LibraryResumeAction.ShowError
            check(error.message.isNotBlank() && error.searchTitle == item.title)
        }
        val matched = raw.with("lineKey" to "replacement", "episodeKey" to "new")
        for (outcome in listOf(LibraryResumeOutcome.NeedsAuth(obj()), LibraryResumeOutcome.FileChoices(obj()))) {
            check(resolveHistoryResumeAction(item, outcome) == LibraryResumeAction.StayForOverlay)
            val pending = HistoryResumeContinuation(item, 0, matched, 4)
            val state = PlaybackState(scene = PlaybackScene.VOD, target = matched, historyAttempt = 4,
                engine = PlayerSnapshot(requestId = 2, phase = PlaybackPhase.CONNECTING))
            check(pending.action(state.copy(historyAttempt = null)) == null)
            check(pending.action(state.copy(historyAttempt = 5)) == null)
            check((pending.action(state) as LibraryResumeAction.OpenPlayer).route.title == item.title)
        }
        chooseEpisode(item)
    }

    private fun chooseEpisode(item: LibraryHistoryItem) = runBlocking {
        val episode = obj("lineKey" to "line", "episodeKey" to "new", "episodeToken" to "fixture")
        val gateway = object : IrisCoreGateway by PreviewIrisCoreGateway(this) {
            override suspend fun callJson(method: String, paramsJson: String) = CoreCallResult.Success(when (method) {
                "playback.resume_history" -> obj("outcome" to "episodeChoices",
                    "candidates" to listOf(episode, episode.with("lineKey" to "b")))
                "playback.select" -> obj("outcome" to "media", "state" to obj("requestId" to 1),
                    "playRequest" to obj("uri" to "preview:fixture"))
                "playback.engine_event" -> obj()
                else -> error(method)
            })
        }
        val app = IrisAppContainer(gateway, this, simulatePreview = false)
        val action = resolveHistoryResumeAction(item, app.library.resumeAndAwait(raw)) as LibraryResumeAction.ChooseEpisode
        val result = app.library.chooseEpisodeAndAwait(action.choices, action.choices.candidates.last())
        check((resolveHistoryResumeAction(item, result) as LibraryResumeAction.OpenPlayer).route.title == item.title)
    }
}
