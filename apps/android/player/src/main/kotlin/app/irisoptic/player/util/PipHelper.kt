package app.irisoptic.player.util

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.util.Rational

object PipHelper {
    fun isSupported(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return false
        }
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }

    fun enterPip(
        context: Context,
        aspectWidth: Int = 16,
        aspectHeight: Int = 9,
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return false
        }
        val activity = context.findActivity() ?: return false
        if (!isSupported(activity)) {
            return false
        }
        val safeWidth = aspectWidth.coerceAtLeast(1)
        val safeHeight = aspectHeight.coerceAtLeast(1)
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(safeWidth, safeHeight))
            .build()
        return runCatching {
            activity.enterPictureInPictureMode(params)
        }.getOrDefault(false)
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
