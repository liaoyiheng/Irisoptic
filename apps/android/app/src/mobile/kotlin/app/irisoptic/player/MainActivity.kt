package app.irisoptic.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.IrisCoreProvider
import app.irisoptic.uimobile.IrisMobileRoot

class MainActivity : ComponentActivity() {
    private val appViewModel: IrisAppViewModel by viewModels {
        IrisAppViewModel.factory {
            IrisCoreProvider.createAndroidCore(applicationContext, isTv = false)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            IrisTheme {
                IrisMobileRoot(viewModel = appViewModel)
            }
        }
    }
}
