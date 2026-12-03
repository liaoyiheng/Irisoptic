package app.irisoptic.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowInsetsControllerCompat
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.IrisCoreProvider
import app.irisoptic.uimobile.IrisMobileRoot
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class MainActivity : ComponentActivity() {
    private val appViewModel: IrisAppViewModel by viewModels {
        IrisAppViewModel.factory(
            webSnifferHandle = IrisCoreProvider.createAndroidWebSniffer(applicationContext),
        ) {
            IrisCoreProvider.createAndroidCore(
                context = applicationContext,
                isTv = false,
                jarSpiderHost = AndroidJarSpiderHostBridge.get(applicationContext),
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val buildInfo = AndroidApkInstaller.readAppBuildInfo(applicationContext)
        appViewModel.configureAppUpdateRuntime(
            versionName = buildInfo.versionName,
            versionCode = buildInfo.versionCode,
            platform = "android-mobile",
            arch = buildInfo.primaryAbi,
            cacheDir = applicationContext.cacheDir.absolutePath,
            triggerSilentCheck = true,
        )
        setContent {
            val darkTheme by remember(appViewModel) {
                appViewModel.uiState.map { it.darkTheme }.distinctUntilChanged()
            }.collectAsState(initial = true)
            val view = LocalView.current
            if (!view.isInEditMode) {
                LaunchedEffect(darkTheme) {
                    WindowInsetsControllerCompat(window, view).apply {
                        isAppearanceLightStatusBars = !darkTheme
                        isAppearanceLightNavigationBars = !darkTheme
                    }
                }
            }
            IrisTheme(darkTheme = darkTheme) {
                IrisMobileRoot(
                    viewModel = appViewModel,
                    onInstallApk = { apkPath ->
                        val res = AndroidApkInstaller.installApk(this, apkPath)
                        appViewModel.reportAppUpdateInstallMessage(res.message)
                    },
                )
            }
        }
    }
}
