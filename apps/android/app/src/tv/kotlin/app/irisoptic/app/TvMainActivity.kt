package app.irisoptic.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModelProvider
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.uitv.IrisTvRoot

class TvMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        val preview = intent.getStringExtra("iris_mode") == "preview"
        val factory = (application as IrisApplication).viewModelFactory(preview = preview, isTv = true)
        val model = ViewModelProvider(this, factory)[IrisAppViewModel::class.java]
        setContent { IrisTvRoot(model) }
    }
}
