package app.irisoptic.player.util

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import app.irisoptic.player.engine.PlaybackMediaSpec

object ExternalPlayerLauncher {
    fun launch(context: Context, spec: PlaybackMediaSpec): Result<Unit> = runCatching {
        val uri = Uri.parse(spec.url)
        val headers = spec.normalizedHeaders()
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/*")
            putExtra("title", spec.title)
            if (headers.isNotEmpty()) {
                val flatHeaders = headers.entries.flatMap { listOf(it.key, it.value) }.toTypedArray()
                putExtra("headers", flatHeaders)
                headers["User-Agent"]?.let { putExtra("user_agent", it) }
            }
            if (uri.scheme.equals("content", ignoreCase = true)) {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        val chooser = Intent.createChooser(intent, "选择外部播放器").apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(chooser)
    }
}
