package app.irisoptic.uimobile.library

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.LibraryResumeOutcome
import app.irisoptic.uimobile.navigation.MobileRoute
import app.irisoptic.uimobile.search.normalizeSourceQuery
import app.irisoptic.uimobile.shell.AuthActionButton
import app.irisoptic.uimobile.shell.SourceChoiceRow
import app.irisoptic.uimobile.shell.SourceOverlayFrame
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

internal fun JsonObject.historyEpisodeLabel(): String {
    val season = number("seasonNumber")
    val episode = number("episodeNumber")
    val name = text("episodeName").ifBlank {
        if (episode > 0) (if (season > 0) "第${season}季 " else "") + "第${episode}集" else ""
    }
    return listOf(name, text("fileName")).filter(String::isNotBlank).distinct().joinToString(" · ")
}

@Composable
internal fun rememberSiteNames(model: IrisAppViewModel): Map<String, String> {
    val state by model.sourceSearch.state.collectAsStateWithLifecycle()
    return remember(state.pack["sites"]) {
        state.pack.items("sites").mapNotNull { site ->
            val key = site.text("siteKey", site.text("key")).trim()
            val name = site.text("name", site.text("siteName", site.text("label"))).trim()
            if (key.isNotEmpty() && name.isNotEmpty()) key to name else null
        }.toMap()
    }
}

internal class ResumeActions(val resolving: Boolean, val resume: (LibraryHistoryItem) -> Unit)

@Composable
internal fun rememberHistoryResume(
    model: IrisAppViewModel, openPlayer: (MobileRoute.Player) -> Unit, openSources: (String) -> Unit,
): ResumeActions {
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var resolving by remember { mutableStateOf(false) }
    var sequence by remember { mutableLongStateOf(0) }
    var choice by remember { mutableStateOf<Pair<LibraryHistoryItem, LibraryResumeOutcome.EpisodeChoices>?>(null) }
    var failure by remember { mutableStateOf<LibraryResumeAction.ShowError?>(null) }
    val player by rememberUpdatedState(openPlayer)
    fun start(item: LibraryHistoryItem, resolve: suspend () -> LibraryResumeOutcome) {
        val attempt = ++sequence
        val before = model.playback.state.value.engine.requestId
        job?.cancel()
        choice = null
        failure = null
        resolving = true
        job = scope.launch {
            val outcome = try { resolve() } finally {
                if (attempt == sequence) resolving = false
            }
            val initial = resolveHistoryResumeAction(item, outcome)
            val action = if (initial == LibraryResumeAction.StayForOverlay) {
                val state = model.playback.state.value
                val owner = state.historyAttempt ?: return@launch
                val pending = HistoryResumeContinuation(item, before, state.target, owner)
                model.playback.stableState.takeWhile(pending::matchesTarget).mapNotNull(pending::action).firstOrNull()
            } else initial
            when (action) {
                is LibraryResumeAction.OpenPlayer -> player(action.route)
                is LibraryResumeAction.ChooseEpisode -> choice = item to action.choices
                is LibraryResumeAction.ShowError -> failure = action
                else -> Unit
            }
        }
    }
    DisposableEffect(model) {
        onDispose {
            job?.cancel()
            choice?.let { model.library.dismissEpisodes(it.second) }
        }
    }
    choice?.let { (item, choices) ->
        val dismiss = { model.library.dismissEpisodes(choices); choice = null }
        ResumeSheet("选择续播线路", dismiss) {
            choices.candidates.forEachIndexed { index, candidate ->
                val line = candidate.text("lineName").ifBlank { "线路 ${index + 1}" }
                SourceChoiceRow(line, candidate.text("episodeName")) {
                    start(item) { model.library.chooseEpisodeAndAwait(choices, candidate) }
                }
            }
        }
    }
    failure?.let { error ->
        ResumeSheet("暂时无法继续观看", { failure = null }) {
            Text(error.message, color = IrisLiquidTheme.colors.fg)
            error.searchTitle?.let { title ->
                Text("已保留《$title》的观看记录", color = IrisLiquidTheme.colors.muted)
                AuthActionButton("按片名重新搜源", true, true, {
                    failure = null
                    val query = normalizeSourceQuery(title)
                    model.sourceSearch.search(query)
                    openSources(query)
                })
            }
        }
    }
    return ResumeActions(resolving) { item -> start(item) { model.library.resumeAndAwait(item.raw) } }
}

@Composable
private fun ResumeSheet(title: String, dismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        SourceOverlayFrame(title, dismiss) { content() }
    }
}
