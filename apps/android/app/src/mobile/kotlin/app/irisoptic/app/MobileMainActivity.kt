package app.irisoptic.app

import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.RequiresApi
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.uimobile.IrisMobileRoot
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MobileMainActivity : ComponentActivity() {
    private val model: IrisAppViewModel by viewModels {
        (application as IrisApplication).viewModelFactory(preview = intent.getStringExtra("iris_mode") == "preview")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        var appliedTheme = model.settings.state.value.darkTheme
        applyEdgeToEdge(appliedTheme)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.settings.state.map { it.darkTheme }.distinctUntilChanged().collect { dark ->
                    if (dark != appliedTheme) applyEdgeToEdge(dark)
                    appliedTheme = dark
                }
            }
        }
        setContent { IrisMobileRoot(model) }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && canEnterPictureInPicture()) {
            enterPictureInPictureMode(buildPictureInPictureParams())
        }
    }

    override fun onStop() {
        super.onStop()
        val inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode
        if (!isChangingConfigurations && !inPip && isLocalPlaybackActive()) {
            model.playback.pause()
        }
    }

    // Leave/stop are discrete events. Read the current flags even after collection stops.
    private fun isLocalPlaybackActive(): Boolean =
        !model.cast.state.value.remoteActive && model.playback.stableState.value.engine.isPlaying

    private fun applyEdgeToEdge(darkTheme: Boolean) {
        val style = if (darkTheme) {
            SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !darkTheme
            isAppearanceLightNavigationBars = !darkTheme
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun canEnterPictureInPicture(): Boolean {
        if (isInPictureInPictureMode) return false
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return false
        return isLocalPlaybackActive()
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun buildPictureInPictureParams(): PictureInPictureParams =
        PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .build()
}
