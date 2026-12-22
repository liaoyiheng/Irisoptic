package app.irisoptic.uimobile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.uimobile.shell.IrisLiquidMobileRoot
import kotlinx.serialization.json.JsonObject

/**
 * Public mobile UI root entry point consumed by `MobileMainActivity`.
 * Delegates directly to the Liquid Glass multi-stack root shell.
 */
@Composable
fun IrisMobileRoot(model: IrisAppViewModel) {
    IrisLiquidMobileRoot(model = model)
}

// Preserved internal composition locals referenced by legacy mobile screen files.
internal class MobileHistoryRemoval(
    val pending: Map<String, Unit>,
    val remove: (JsonObject) -> Unit,
)

internal val LocalMobileHistoryRemoval = staticCompositionLocalOf { MobileHistoryRemoval(emptyMap()) {} }
internal val LocalMobileFullscreenActive = staticCompositionLocalOf { false }
