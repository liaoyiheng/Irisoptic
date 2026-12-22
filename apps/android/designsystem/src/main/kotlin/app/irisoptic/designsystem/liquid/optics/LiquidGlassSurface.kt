package app.irisoptic.designsystem.liquid.optics

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.liquid.theme.DarkLiquidColors
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.designsystem.liquid.theme.LiquidGlassConfig
import app.irisoptic.designsystem.liquid.theme.LiquidGlassMode
import app.irisoptic.designsystem.liquid.theme.LiquidGlassOpticsParams
import app.irisoptic.designsystem.liquid.theme.resolveLiquidGlassOptics
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Three-layer contamination-free Liquid Glass surface:
 * - Layer 1 (optional backdrop sampler): samples [LocalLiquidBackdropState] under hardware `RenderEffect`
 *   (API 33+ AGSL SDF bezel refraction + blur chain, or API 31-32 hardware blur + saturation).
 * - Layer 2 (glaze + specular rim + sheen + touch glow): drawn strictly outside any `RenderEffect`.
 * - Layer 3 (foreground [content]): drawn strictly outside any `RenderEffect`, 100% razor-sharp on all tiers.
 */
@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    bezelDp: Dp = 14.dp,
    refractionScale: Float = 9f,
    isSheet: Boolean = false,
    adaptiveDarkOnLight: Boolean = false,
    touchOffset: Offset? = null,
    touchWeight: Float = 0f,
    config: LiquidGlassConfig = IrisLiquidTheme.config,
    content: @Composable BoxScope.() -> Unit,
) {
    val effectiveDark = config.darkTheme || adaptiveDarkOnLight
    val effectiveConfig = remember(config, effectiveDark) {
        if (effectiveDark == config.darkTheme) config else config.copy(darkTheme = true)
    }
    val optics = remember(effectiveConfig, isSheet) {
        resolveLiquidGlassOptics(effectiveConfig, isSheet = isSheet)
    }
    val policy = rememberLiquidRenderPolicy(effectiveConfig)
    val capability = policy.capability
    val isAccessibilitySolid = policy.accessibilitySolid
    val backdropState = LocalLiquidBackdropState.current
    val controller = LocalLiquidBackdropController.current
    val scale = glassSampleScale(isSheet, controller?.downsampleScale ?: DefaultBackdropDownsampleScale)
    val allowTouchGlow = controller?.shouldRenderTouchHighlight != false &&
        !effectiveConfig.reducedMotion && touchOffset != null && touchWeight > 0.01f
    var surfaceSize by remember { mutableStateOf(IntSize.Zero) }
    var surfaceOriginInWindow by remember { mutableStateOf(Offset.Zero) }
    val contentColor = if (effectiveDark) DarkLiquidColors.fg else IrisLiquidTheme.colors.fg

    val renderEffect = if (backdropState?.recordingEnabled == true &&
        capability != LiquidRenderCapability.SolidFallback && surfaceSize.width > 0 && surfaceSize.height > 0
    ) {
        rememberGlassRenderEffect(
            capability, optics, surfaceSize, shape, bezelDp, refractionScale, effectiveDark, scale,
        )
    } else {
        null
    }
    val hasLiveBackdrop = renderEffect != null
    val shadow = remember(isAccessibilitySolid, shape, effectiveDark) {
        if (isAccessibilitySolid) Modifier else Modifier.glassShadow(shape, glassShadows(effectiveDark))
    }
    val glaze = rememberGlassGlaze(
        isAccessibilitySolid, hasLiveBackdrop, optics, effectiveDark, adaptiveDarkOnLight,
        shape, allowTouchGlow, touchOffset, touchWeight,
    )

    Box(
        modifier = modifier.then(shadow)
            .onGloballyPositioned { coords ->
                if (backdropState != null) {
                    surfaceSize = coords.size
                    surfaceOriginInWindow = coords.positionInWindow()
                }
            }
            .clip(shape),
    ) {
        if (backdropState != null && renderEffect != null) {
            LiquidBackdropSampleLayer(
                backdropState = backdropState,
                surfaceOriginProvider = { surfaceOriginInWindow },
                downsampleScale = scale,
                renderEffect = renderEffect,
                modifier = Modifier.matchParentSize(),
            )
        }
        Box(modifier = Modifier.matchParentSize().then(glaze))
        CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
    }
}

internal fun glassSampleScale(isSheet: Boolean, base: Float) =
    if (isSheet) base else maxOf(0.50f, base)

@Composable
private fun rememberGlassGlaze(
    isAccessibilitySolid: Boolean,
    hasLiveBackdrop: Boolean,
    optics: LiquidGlassOpticsParams,
    effectiveDark: Boolean,
    adaptiveDark: Boolean,
    shape: Shape,
    allowTouchGlow: Boolean,
    touchOffset: Offset?,
    touchWeight: Float,
): Modifier {
    val backgroundBrush = rememberGlassBackgroundBrush(
        isAccessibilitySolid, hasLiveBackdrop, optics, effectiveDark, adaptiveDark,
    )
    return Modifier
        .background(backgroundBrush, shape)
        .glassRim(shape, effectiveDark, optics.mode == LiquidGlassMode.Clear, isAccessibilitySolid)
        .drawGlassSheenAndTouch(
            drawTopSheen = !isAccessibilitySolid,
            effectiveDark = effectiveDark,
            isClear = optics.mode == LiquidGlassMode.Clear,
            drawTouch = allowTouchGlow,
            touchOffset = touchOffset,
            touchWeight = touchWeight,
        )
}

@Composable
private fun LiquidBackdropSampleLayer(
    backdropState: LiquidBackdropState,
    surfaceOriginProvider: () -> Offset,
    downsampleScale: Float,
    renderEffect: RenderEffect,
    modifier: Modifier = Modifier,
) {
    DisposableEffect(backdropState) {
        backdropState.registerSampler()
        onDispose { backdropState.unregisterSampler() }
    }
    val sample = rememberGraphicsLayer()
    Box(
        modifier = modifier.graphicsLayer().drawBehind {
            if (!backdropState.recordingEnabled) return@drawBehind
            // Subscribe here so scroll invalidations only redraw this layer.
            backdropState.drawVersion
            val target = computeDownsampledBackdropSize(IntSize(size.width.toInt(), size.height.toInt()), downsampleScale)
            val offset = scaledBackdropOffset(surfaceOriginProvider(), backdropState.hostOriginInWindow, downsampleScale)
            sample.clip = true
            sample.renderEffect = renderEffect
            sample.record(target) {
                drawScaledBackdrop(backdropState, offset, downsampleScale)
            }
            // The parent clips to the exact full-resolution shape, including fractional edges.
            scale(1f / downsampleScale, pivot = Offset.Zero) { drawLayer(sample) }
        },
    )
}

internal fun scaledBackdropOffset(surface: Offset, host: Offset, scale: Float): Offset =
    (surface - host) * scale

private fun DrawScope.drawScaledBackdrop(state: LiquidBackdropState, offset: Offset, factor: Float) {
    translate(-offset.x, -offset.y) {
        scale(factor, pivot = Offset.Zero) { drawLayer(state.layer) }
    }
}

@Composable
fun LiquidGlassPill(
    modifier: Modifier = Modifier,
    adaptiveDarkOnLight: Boolean = false,
    touchOffset: Offset? = null,
    touchWeight: Float = 0f,
    config: LiquidGlassConfig = IrisLiquidTheme.config,
    content: @Composable BoxScope.() -> Unit,
) {
    LiquidGlassSurface(
        modifier = modifier,
        shape = RoundedCornerShape(percent = 50),
        bezelDp = 11.dp,
        refractionScale = 9f,
        isSheet = false,
        adaptiveDarkOnLight = adaptiveDarkOnLight,
        touchOffset = touchOffset,
        touchWeight = touchWeight,
        config = config,
        content = content,
    )
}

@Composable
fun LiquidGlassCircle(
    modifier: Modifier = Modifier,
    adaptiveDarkOnLight: Boolean = false,
    touchOffset: Offset? = null,
    touchWeight: Float = 0f,
    config: LiquidGlassConfig = IrisLiquidTheme.config,
    content: @Composable BoxScope.() -> Unit,
) {
    LiquidGlassSurface(
        modifier = modifier,
        shape = CircleShape,
        bezelDp = 12.dp,
        refractionScale = 11f,
        isSheet = false,
        adaptiveDarkOnLight = adaptiveDarkOnLight,
        touchOffset = touchOffset,
        touchWeight = touchWeight,
        config = config,
        content = content,
    )
}

@Composable
fun LiquidGlassSheet(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    adaptiveDarkOnLight: Boolean = false,
    config: LiquidGlassConfig = IrisLiquidTheme.config,
    content: @Composable BoxScope.() -> Unit,
) {
    LiquidGlassSurface(
        modifier = modifier,
        shape = shape,
        bezelDp = 20.dp,
        refractionScale = 4f,
        isSheet = true,
        adaptiveDarkOnLight = adaptiveDarkOnLight,
        config = config,
        content = content,
    )
}

@Composable
fun DarkFrostedHudSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(percent = 50),
    content: @Composable BoxScope.() -> Unit,
) {
    val bgBrush = remember {
        Brush.linearGradient(colors = listOf(Color(0xD618181E), Color(0xC20E0E12)))
    }
    val rimBrush = remember {
        Brush.linearGradient(colors = listOf(Color(0x3DFFFFFF), Color(0x14FFFFFF), Color(0x26FFFFFF)))
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(bgBrush, shape)
            .border(width = 1.dp, brush = rimBrush, shape = shape),
    ) {
        CompositionLocalProvider(LocalContentColor provides DarkLiquidColors.darkHudFg) {
            content()
        }
    }
}

private fun resolveCornerRadiusPx(
    shape: Shape,
    surfaceSize: IntSize,
    density: androidx.compose.ui.unit.Density,
): Float {
    val maxRadius = min(surfaceSize.width, surfaceSize.height) * 0.5f
    if (maxRadius <= 0f) return 0f
    if (shape is CornerBasedShape) {
        val size = Size(surfaceSize.width.toFloat(), surfaceSize.height.toFloat())
        return shape.topStart.toPx(size, density).coerceIn(0f, maxRadius)
    }
    return maxRadius
}

@Composable
private fun rememberGlassRenderEffect(
    capability: LiquidRenderCapability,
    optics: LiquidGlassOpticsParams,
    surfaceSize: IntSize,
    shape: Shape,
    bezelDp: Dp,
    refractionScale: Float,
    effectiveDark: Boolean,
    downsampleScale: Float,
): RenderEffect? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val density = LocalDensity.current
    val cornerRadiusPx = remember(shape, surfaceSize, density) {
        resolveCornerRadiusPx(shape, surfaceSize, density)
    }
    val bezelPx = with(density) { bezelDp.toPx() }
    val refractionPx = refractionScale * density.density
    val blurRadiusPx = with(density) { optics.blurDp.dp.toPx() }
    val useAgsl = capability == LiquidRenderCapability.AgslRefraction &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        optics.refractionEnabled

    val agslSession = remember(LIQUID_GLASS_AGSL_SOURCE, useAgsl) {
        if (useAgsl && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            LiquidGlassRenderEffectFactory.createReusableAgslSession(LIQUID_GLASS_AGSL_SOURCE)
        } else {
            null
        }
    }

    val uniforms = remember(
        useAgsl, surfaceSize, cornerRadiusPx, bezelPx, refractionPx, optics, effectiveDark, downsampleScale,
    ) {
        if (!useAgsl) return@remember null
        val tint = Color.Transparent
        LiquidAgslUniforms(
            widthPx = surfaceSize.width.toFloat(),
            heightPx = surfaceSize.height.toFloat(),
            cornerRadiusPx = cornerRadiusPx,
            bezelPx = bezelPx,
            refractionStrength = refractionPx.coerceIn(6f, 32f),
            chromaticAberration = density.density * if (effectiveDark) 1.6f else 1.4f,
            saturation = optics.saturation,
            brightness = optics.brightness,
            tintColor = tint,
            specularStrength = if (effectiveDark) 0.55f else 0.72f,
            darkMode = effectiveDark,
        ).downsampled(downsampleScale)
    }
    val blur = scaleBlurRadiusForDownsample(blurRadiusPx.coerceIn(0f, 96f), downsampleScale)
    val agslEffect = remember(agslSession, uniforms, blur) {
        if (agslSession == null || uniforms == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return@remember null
        }
        val cachedPureBlur = LiquidGlassRenderEffectFactory.createPureBlurRenderEffect(blur)
            ?: return@remember null
        LiquidGlassRenderEffectFactory
            .updateAgslSessionRenderEffect(
                session = agslSession,
                uniforms = uniforms,
                cachedBlurEffect = cachedPureBlur,
            )
            ?.asComposeRenderEffect()
    }
    if (agslEffect != null) return agslEffect

    return rememberNativeGlassBlur(blurRadiusPx, optics.saturation, downsampleScale)
}

@Composable
private fun rememberNativeGlassBlur(blurRadiusPx: Float, saturation: Float, scale: Float): RenderEffect? {
    val nativeRadius = (blurRadiusPx * 0.90f).coerceIn(6f, 76f)
    val refinedBlurPxInt = scaleBlurRadiusForDownsample(nativeRadius, scale).roundToInt().coerceAtLeast(1)
    val subtleSatKey = ((1f + (saturation - 1f) * 0.35f).coerceIn(1f, 1.45f) * 50f).roundToInt()
    return remember(refinedBlurPxInt, subtleSatKey) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            LiquidGlassRenderEffectFactory
                .createNativeBlurRenderEffect(
                    blurRadiusPx = refinedBlurPxInt.toFloat(),
                    saturation = subtleSatKey / 50f,
                )
                ?.asComposeRenderEffect()
        } else {
            null
        }
    }
}
