package app.irisoptic.uimobile.library

import app.irisoptic.featurestate.LibraryPresenter

internal fun refreshLibraryOnEntry(presenter: LibraryPresenter) {
    val state = presenter.state.value
    if (!state.refreshing) {
        presenter.refresh()
        return
    }
    // A history read may already be in progress while another tab changes favorites.
    if (state.favoriteChannels.isEmpty() || state.followedAnchors.isEmpty()) {
        presenter.refreshFavorites()
    } else {
        presenter.refreshFollowedAnchors()
        presenter.refreshFavoriteChannels()
    }
}

internal fun <T> cancelPendingIfEmpty(historyEmpty: Boolean, pending: MutableList<T>): Boolean {
    if (historyEmpty) pending.clear()
    return historyEmpty
}
