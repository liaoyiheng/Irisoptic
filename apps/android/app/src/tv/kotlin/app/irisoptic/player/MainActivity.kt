package app.irisoptic.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.IrisCoreProvider
import app.irisoptic.uitv.IrisTvRoot

class MainActivity : ComponentActivity() {
    private val appViewModel: IrisAppViewModel by viewModels {
        IrisAppViewModel.factory {
            IrisCoreProvider.createAndroidCore(applicationContext, isTv = true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            IrisTheme(darkTheme = true) {
                IrisTvRoot(viewModel = appViewModel)
            }
        }
    }
}
