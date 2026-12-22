package app.irisoptic.uimobile.settings

import app.irisoptic.featurestate.IrisAppViewModel
internal fun refreshSettingsScreen(model: IrisAppViewModel) {
    model.settings.refresh()
    model.settings.refreshSourcePacks()
    model.sourceSearch.loadPack(autoCheckUpdate = false)
    model.iptv.load(restore = false)
}
