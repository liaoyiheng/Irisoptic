package app.irisoptic.uimobile.player

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.ViewTreeObserver
import java.util.WeakHashMap

private const val OrientationReleaseFallbackTimeoutMs = 800L
private val PendingOrientationCleanups = WeakHashMap<Activity, () -> Unit>()

internal data class PlayerOrientationExitPlan(
    val immediateOrientation: Int,
    val releaseOrientation: Int?,
)

internal fun isActivityCurrentlyPortrait(activity: Activity?): Boolean =
    activity?.resources?.configuration?.orientation != Configuration.ORIENTATION_LANDSCAPE

// Player locks are temporary, independent of the system rotation preference.
@Suppress("UNUSED_PARAMETER")
internal fun resolvePlayerOrientationExitPlan(
    initialOrientation: Int,
    enteredFromPortrait: Boolean,
    autoRotateEnabled: Boolean = false,
): PlayerOrientationExitPlan {
    val unlocked = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    return if (enteredFromPortrait) {
        PlayerOrientationExitPlan(ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT, unlocked)
    } else {
        PlayerOrientationExitPlan(unlocked, null)
    }
}

internal fun enterPlayerLandscapeOrientation(activity: Activity?) {
    if (activity == null || activity.isFinishing || activity.isDestroyed) return
    cancelPendingOrientationRelease(activity)
    activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
}

internal fun restorePlayerPortraitOrientation(
    activity: Activity?,
    initialOrientation: Int,
    enteredFromPortrait: Boolean = true,
) {
    if (activity == null || activity.isFinishing || activity.isDestroyed) return
    cancelPendingOrientationRelease(activity)
    val plan = resolvePlayerOrientationExitPlan(
        initialOrientation = initialOrientation,
        enteredFromPortrait = enteredFromPortrait,
    )
    activity.requestedOrientation = plan.immediateOrientation
    val releaseOrientation = plan.releaseOrientation ?: return
    scheduleOrientationReleaseAfterPortrait(activity, releaseOrientation)
}

private fun scheduleOrientationReleaseAfterPortrait(
    activity: Activity,
    releaseOrientation: Int,
) {
    val decorView = activity.window?.decorView ?: run {
        activity.requestedOrientation = releaseOrientation
        return
    }
    var settled = false
    lateinit var layoutListener: ViewTreeObserver.OnGlobalLayoutListener
    lateinit var fallbackRunnable: Runnable

    val cleanup: () -> Unit = {
        settled = true
        decorView.removeCallbacks(fallbackRunnable)
        val observer = decorView.viewTreeObserver
        if (observer.isAlive) {
            observer.removeOnGlobalLayoutListener(layoutListener)
        }
        PendingOrientationCleanups.remove(activity)
    }

    val finishRelease = {
        if (!settled) {
            cleanup()
            if (!activity.isFinishing && !activity.isDestroyed) {
                activity.requestedOrientation = releaseOrientation
            }
        }
    }

    fallbackRunnable = Runnable { finishRelease() }
    layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
        if (activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT) {
            finishRelease()
        }
    }

    PendingOrientationCleanups[activity] = cleanup
    decorView.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
    if (!decorView.postDelayed(fallbackRunnable, OrientationReleaseFallbackTimeoutMs)) finishRelease()
}

private fun cancelPendingOrientationRelease(activity: Activity) {
    PendingOrientationCleanups.remove(activity)?.invoke()
}
