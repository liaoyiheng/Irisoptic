package app.irisoptic.uimobile.shell

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

internal fun shouldUseLightStatusBarIcons(
    darkTheme: Boolean,
    overDarkHero: Boolean,
    settingsOpen: Boolean = false,
): Boolean = darkTheme || (overDarkHero && !settingsOpen)

@Composable
internal fun MobileStatusBar(
    darkTheme: Boolean,
    overDarkHero: Boolean,
    settingsOpen: Boolean = false,
) {
    val view = LocalView.current
    val window = remember(view) { view.context.statusBarActivity()?.window } ?: return
    val controller = remember(window, view) { WindowCompat.getInsetsController(window, view) }
    val defaultLightAppearance = rememberUpdatedState(!darkTheme)
    DisposableEffect(controller) {
        onDispose { controller.isAppearanceLightStatusBars = defaultLightAppearance.value }
    }
    SideEffect {
        controller.isAppearanceLightStatusBars =
            !shouldUseLightStatusBarIcons(darkTheme, overDarkHero, settingsOpen)
    }
}

private tailrec fun Context.statusBarActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext?.statusBarActivity()
    else -> null
}
