package app.irisoptic.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.IrisCoreProvider
import app.irisoptic.uitv.IrisTvRoot
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class MainActivity : ComponentActivity() {
    private val appViewModel: IrisAppViewModel by viewModels {
        IrisAppViewModel.factory(
            webSnifferHandle = IrisCoreProvider.createAndroidWebSniffer(applicationContext),
        ) {
            IrisCoreProvider.createAndroidCore(
                context = applicationContext,
                isTv = true,
                jarSpiderHost = AndroidJarSpiderHostBridge.get(applicationContext),
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val buildInfo = AndroidApkInstaller.readAppBuildInfo(applicationContext)
        appViewModel.configureAppUpdateRuntime(
            versionName = buildInfo.versionName,
            versionCode = buildInfo.versionCode,
            platform = "android-tv",
            arch = buildInfo.primaryAbi,
            cacheDir = applicationContext.cacheDir.absolutePath,
            triggerSilentCheck = true,
        )
        setContent {
            val darkTheme by remember(appViewModel) {
                appViewModel.uiState.map { it.darkTheme }.distinctUntilChanged()
            }.collectAsState(initial = true)
            IrisTheme(darkTheme = darkTheme) {
                IrisTvRoot(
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
