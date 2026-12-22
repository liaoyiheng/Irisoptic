package app.irisoptic.designsystem.liquid.components.media

import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.Dp
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.shape.RoundedCornerShape
import android.content.res.Configuration
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.buildIrisImageRequest
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlin.math.min

const val DefaultAmbientVisibleAreaThreshold: Float = 0.65f
internal const val AmbientBackdropWidthPx = 180
internal const val AmbientBackdropHeightPx = 320

/**
 * Pure aspect-ratio guard matching `docs/13-mobile.md` §4:
 * returns `true` when `ContentScale.Crop` would preserve less than [minVisibleAreaFraction]
 * (default 65%) of the source image inside the target container.
 */
fun shouldUseAmbientFrame(
    imageAspectRatio: Float,
    containerAspectRatio: Float,
    minVisibleAreaFraction: Float = DefaultAmbientVisibleAreaThreshold,
): Boolean {
    if (!imageAspectRatio.isFinite() || !containerAspectRatio.isFinite()) return false
    if (imageAspectRatio <= 0f || containerAspectRatio <= 0f) return false
    val visibleFraction = min(
        imageAspectRatio / containerAspectRatio,
        containerAspectRatio / imageAspectRatio,
    )
    return visibleFraction < minVisibleAreaFraction
}

/**
 * Reusable Hero artwork surface with automatic blurred ambient framing for mismatched aspect ratios.
 * - Normal aspect ratios render crisp full-bleed `ContentScale.Crop`.
 * - Narrow/mismatched artwork (or [forceAmbientContain] = true) renders a blurred ambient backdrop
 *   behind a centered `ContentScale.Fit` foreground image so artwork is never destructively cropped.
 * [crossfadeMs] is retained for source compatibility. Network fades follow the shared image policy.
 */
@Composable
@Suppress("UNUSED_PARAMETER")
fun HeroAmbientImage(
    imageUrl: String?,
    fallbackUrl: String? = null,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
    forceAmbientContain: Boolean = false,
    fallbackSeed: String = imageUrl.orEmpty(),
    fallbackTitle: String = contentDescription.orEmpty(),
    crossfadeMs: Int = 280,
    onAllFailed: (() -> Unit)? = null,
) {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    HeroAmbientImage(
        imageUrl, fallbackUrl, contentDescription, modifier, forceAmbientContain,
        fallbackSeed, fallbackTitle, resolveHeroImageUsage(null, landscape), IntSize.Zero, onAllFailed,
    )
}

@Composable
internal fun HeroAmbientImage(
    imageUrl: String?,
    fallbackUrl: String?,
    contentDescription: String?,
    modifier: Modifier,
    forceAmbientContain: Boolean,
    fallbackSeed: String,
    fallbackTitle: String,
    imageUsage: IrisImageUsage,
    targetSize: IntSize,
    onAllFailed: (() -> Unit)? = null,
    posterCover: Boolean = false,
    cropPortrait: Boolean = false,
) {
    val context = LocalContext.current
    val primaryUrl = imageUrl?.trim()?.takeIf { it.isNotEmpty() }
    val secondaryUrl = fallbackUrl?.trim()?.takeIf { it.isNotEmpty() && it != primaryUrl }

    var primaryFailed by remember(primaryUrl, imageUsage) { mutableStateOf(false) }
    var secondaryFailed by remember(secondaryUrl, imageUsage) { mutableStateOf(false) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    val activeUrl = when {
        primaryUrl != null && !primaryFailed -> primaryUrl
        secondaryUrl != null && !secondaryFailed -> secondaryUrl
        else -> null
    }

    var decodedAspectRatio by remember(activeUrl) { mutableStateOf(0f) }
    val requestSize = if (targetSize != IntSize.Zero) targetSize else containerSize
    val frameSize = if (containerSize != IntSize.Zero) containerSize else requestSize
    val containerAspectRatio = frameSize.width.toFloat() / frameSize.height
    val cropPoster = cropPortrait && activeUrl == primaryUrl
    val useAmbient = posterCover || forceAmbientContain ||
        (!cropPoster && shouldUseAmbientFrame(decodedAspectRatio, containerAspectRatio))
    val request = remember(activeUrl, context, imageUsage, requestSize) {
        activeUrl?.takeIf { requestSize.width > 0 && requestSize.height > 0 }?.let {
            buildIrisImageRequest(context, it, imageUsage, requestSize.width, targetHeightPx = requestSize.height)
        }
    }

    Box(
        modifier = modifier.background(IrisLiquidTheme.colors.bg).clipToBounds().onSizeChanged { containerSize = it },
        contentAlignment = Alignment.Center,
    ) {
        PosterArtFallback(
            seed = fallbackSeed,
            title = fallbackTitle,
            showTitle = false,
            modifier = Modifier.fillMaxSize(),
        )

        if (request == null || activeUrl == null) return@Box
        if (useAmbient) AmbientBackdropLayer(request)
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            contentScale = if (useAmbient && !posterCover) ContentScale.Fit else ContentScale.Crop,
            onSuccess = {
                val drawable = it.result.drawable
                decodedAspectRatio = drawable.intrinsicWidth.toFloat() / drawable.intrinsicHeight
            },
            onError = {
                handleImageFailure(activeUrl, primaryUrl, secondaryUrl,
                    { primaryFailed = true }, { secondaryFailed = true }, onAllFailed)
            },
            modifier = if (posterCover) {
                Modifier.align(Alignment.TopEnd).posterCoverFrame(frameSize, LocalSidebarContentInsetDp.current > 0.dp)
            } else Modifier.fillMaxSize(),
        )
    }
}

internal fun HeroSlideModel.needsPosterCover(landscape: Boolean): Boolean =
    landscape && !posterUrl.isNullOrBlank() && (backdropUrl.isNullOrBlank() || backdropUrl == posterUrl)

internal fun resolveHeroCoverMaxWidth(viewportWidth: Dp, sidebarOpen: Boolean): Dp =
    if (sidebarOpen) minOf(viewportWidth * 0.36f, 290.dp) else minOf(viewportWidth * 0.44f, 372.dp)

internal fun resolveHeroCoverEndPadding(viewportWidth: Dp, sidebarOpen: Boolean): Dp =
    if (sidebarOpen) (viewportWidth * 0.04f).coerceIn(24.dp, 68.dp) else viewportWidth * 0.08f

@Composable
private fun Modifier.posterCoverFrame(size: IntSize, sidebarOpen: Boolean): Modifier =
    with(androidx.compose.ui.platform.LocalDensity.current) {
        val width = size.width.toDp()
        val height = (size.height.toDp() * 0.82f - 54.dp).coerceIn(0.dp, minOf(440.dp, width * 0.60f))
        padding(top = 54.dp, end = resolveHeroCoverEndPadding(width, sidebarOpen))
            .widthIn(max = resolveHeroCoverMaxWidth(width, sidebarOpen))
            .height(height)
            .aspectRatio(2f / 3f)
            .shadow(18.dp, RoundedCornerShape(14.dp), clip = true)
    }

@Composable
private fun AmbientBackdropLayer(foreground: ImageRequest) {
    val request = remember(foreground) {
        foreground.newBuilder()
            .size(AmbientBackdropWidthPx, AmbientBackdropHeightPx)
            .allowHardware(false)
            .allowRgb565(true)
            .memoryCacheKey("${foreground.memoryCacheKey?.key}:ambient:${AmbientBackdropWidthPx}x${AmbientBackdropHeightPx}")
            .build()
    }
    val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = 1.14f
                scaleY = 1.14f
            }
            .blur(28.dp)
    } else {
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = 1.18f
                scaleY = 1.18f
                alpha = 0.45f
            }
    }
    AsyncImage(
        model = request,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = blurModifier,
    )
    val atmosphereBrush = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Brush.verticalGradient(
                0.0f to Color(0x52080A10),
                0.5f to Color(0x3D080A10),
                1.0f to Color(0x66080A10),
            )
        } else {
            Brush.verticalGradient(
                0.0f to Color(0xA6080A10),
                0.5f to Color(0x8C080A10),
                1.0f to Color(0xBA080A10),
            )
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(atmosphereBrush),
    )
}

private fun handleImageFailure(
    activeUrl: String,
    primaryUrl: String?,
    secondaryUrl: String?,
    onPrimaryFailed: () -> Unit,
    onSecondaryFailed: () -> Unit,
    onAllFailed: (() -> Unit)?,
) {
    if (activeUrl == primaryUrl) {
        onPrimaryFailed()
        if (secondaryUrl == null) onAllFailed?.invoke()
    } else {
        onSecondaryFailed()
        onAllFailed?.invoke()
    }
}
