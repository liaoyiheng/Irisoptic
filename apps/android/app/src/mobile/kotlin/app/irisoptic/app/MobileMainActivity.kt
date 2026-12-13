package app.irisoptic.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.uimobile.IrisMobileRoot

class MobileMainActivity : ComponentActivity() {
    private val model: IrisAppViewModel by viewModels {
        (application as IrisApplication).viewModelFactory(preview = intent.getStringExtra("iris_mode") == "preview")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            val settings by model.settings.state.collectAsState()
            val darkTheme = settings.darkTheme
            SideEffect {
                val style = if (darkTheme) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
            IrisMobileRoot(model)
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !model.cast.state.value.remoteActive && model.playback.state.value.engine.isPlaying) {
            model.playback.pause()
        }
    }
}
