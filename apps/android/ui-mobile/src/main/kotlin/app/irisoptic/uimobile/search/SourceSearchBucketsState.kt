package app.irisoptic.uimobile.search

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import app.irisoptic.corebridge.bool
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.text
import app.irisoptic.featurestate.SourceSearchState

@Composable
internal fun rememberSourceSearchBuckets(state: SourceSearchState): SourceSearchBuckets {
    val installed = state.pack.bool("installed")
    val configId = state.pack.text("configId", state.pack.text("packId"))
    val sites = remember(state.pack["sites"]) { state.pack.items("sites") }
    return remember(installed, configId, sites, state.siteResults, state.searching) {
        parseSourceSearchBuckets(installed, configId, sites, state.siteResults, state.searching, state::siteTier)
    }
}
