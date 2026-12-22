package app.irisoptic.uimobile.shell

import androidx.compose.runtime.Composable
import app.irisoptic.designsystem.liquid.optics.LiquidRenderTierOverride
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.uimobile.settings.SettingsFullScreen

/**
 * Shell route adapter forwarding [MobileRoute.Settings] to [SettingsFullScreen].
 */
@Composable
fun MobileSettingsRouteScreen(
    initialSection: String?,
    model: IrisAppViewModel,
    glassTransparency: Float,
    renderTierOverride: LiquidRenderTierOverride,
    onGlassTransparencyChange: (Float) -> Unit,
    onRenderTierOverrideChange: (LiquidRenderTierOverride) -> Unit,
    onBack: () -> Unit,
) {
    SettingsFullScreen(
        initialSection = initialSection,
        model = model,
        glassTransparency = glassTransparency,
        onGlassTransparencyChange = onGlassTransparencyChange,
        renderTierOverride = renderTierOverride,
        onRenderTierOverrideChange = onRenderTierOverrideChange,
        onBack = onBack,
    )
}
