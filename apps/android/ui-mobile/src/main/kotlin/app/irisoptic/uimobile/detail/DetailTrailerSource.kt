package app.irisoptic.uimobile.detail

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.sp

@Composable
internal fun TrailerSource(url: String?) {
    val handler = LocalUriHandler.current
    var unavailable by remember(url) { mutableStateOf(false) }
    val source = remember(url) {
        url?.let(Uri::parse)?.takeIf { it.scheme == "https" && !it.host.isNullOrBlank() }
    }
    val label = when {
        source == null -> "暂未收录该预告片的在线播放链接"
        unavailable -> "无法打开来源，点此重试"
        else -> "前往 ${source.host} 观看"
    }
    Text(label, color = Color.White, fontSize = 14.sp, modifier = Modifier.clickable(enabled = source != null) {
        try {
            handler.openUri(source.toString())
        } catch (_: IllegalArgumentException) {
            unavailable = true
        }
    })
}
