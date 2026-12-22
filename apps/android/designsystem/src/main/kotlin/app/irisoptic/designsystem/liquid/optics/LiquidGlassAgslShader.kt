package app.irisoptic.designsystem.liquid.optics

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * AGSL shader implementing Apple OS 27 Liquid Glass SDF convex bezel refraction:
 * - Analytical rounded-box / capsule / circle SDF (`sdRoundedBox` + `gradRoundedBox`)
 * - Refraction restricted to the outer `uBezelPx` rim so the inner 80% stays optically flat
 * - Convex lens slope `pow(t, 1.75) * sin(t * 2.67035) * smoothstep(0.0, 1.0, d)`
 * - Subtle R/G/B chromatic aberration along the bezel normal
 * - Saturation & brightness boost and subtle Fresnel falloff
 */
internal const val LIQUID_GLASS_AGSL_SOURCE: String = """
uniform shader backdrop;
uniform float2 uSize;
uniform float uCornerRadius;
uniform float uBezelPx;
uniform float uRefractionStrength;
uniform float uChromaticAberration;
uniform float uSaturation;
uniform float uBrightness;
uniform float4 uTintColor;
uniform float uDarkMode;

float sdRoundedBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}

float2 gradRoundedBox(float2 p, float2 b, float r) {
    float2 s = sign(p);
    float2 q = abs(p) - b + float2(r);
    float2 outer = max(q, float2(0.0));
    float outerLen = length(outer);
    float2 g = (outerLen > 0.0001)
        ? (outer / outerLen)
        : ((q.x > q.y) ? float2(1.0, 0.0) : float2(0.0, 1.0));
    return g * s;
}

half4 main(float2 fragCoord) {
    float2 safeSize = max(uSize, float2(2.0));
    float2 maxCoord = max(safeSize - float2(0.5), float2(0.5));
    float2 halfSize = safeSize * 0.5;
    float radius = clamp(uCornerRadius, 0.0, min(halfSize.x, halfSize.y));
    float2 p = fragCoord - halfSize;

    float d = max(0.0, -sdRoundedBox(p, halfSize, radius));
    float bezel = max(uBezelPx, 1.0);
    float t = clamp(1.0 - d / bezel, 0.0, 1.0);
    float edgeFeather = smoothstep(0.0, 1.0, d);
    float slope = pow(t, 1.75) * sin(t * 2.67035) * edgeFeather;
    float2 n2d = gradRoundedBox(p, halfSize, radius);

    float2 refractOffset = -n2d * slope * uRefractionStrength;
    float2 disp = -n2d * slope * uChromaticAberration;

    float2 baseCoord = clamp(fragCoord + refractOffset, float2(0.5), maxCoord);
    float2 rCoord = clamp(baseCoord + disp, float2(0.5), maxCoord);
    float2 bCoord = clamp(baseCoord - disp, float2(0.5), maxCoord);

    half4 baseSample = backdrop.eval(baseCoord);
    half4 rSample = backdrop.eval(rCoord);
    half4 bSample = backdrop.eval(bCoord);
    float invBaseA = baseSample.a > 0.001 ? (1.0 / baseSample.a) : 0.0;
    float invRA = rSample.a > 0.001 ? (1.0 / rSample.a) : 0.0;
    float invBA = bSample.a > 0.001 ? (1.0 / bSample.a) : 0.0;
    float3 col = float3(
        rSample.r * invRA,
        baseSample.g * invBaseA,
        bSample.b * invBA
    );

    float luma = dot(col, float3(0.2126, 0.7152, 0.0722));
    col = mix(float3(luma), col, uSaturation) * uBrightness;

    float edgeDarken = (1.0 - smoothstep(0.0, bezel * 0.65, d)) * mix(0.05, 0.12, uDarkMode);
    float3 glass = mix(col * (1.0 - edgeDarken), uTintColor.rgb, uTintColor.a);

    glass = clamp(glass, float3(0.0), float3(1.0));
    float outAlpha = clamp(max(baseSample.a, uTintColor.a), 0.0, 1.0);
    return half4(glass * outAlpha, outAlpha);
}
"""

@Immutable
data class LiquidAgslUniforms(
    val widthPx: Float,
    val heightPx: Float,
    val cornerRadiusPx: Float,
    val bezelPx: Float,
    val refractionStrength: Float,
    val chromaticAberration: Float,
    val saturation: Float,
    val brightness: Float,
    val tintColor: Color,
    val specularStrength: Float,
    // Retained for source compatibility only. Touch lighting belongs to the glaze layer.
    val touchPos: Offset = Offset.Zero,
    val touchWeight: Float = 0f,
    val darkMode: Boolean,
)

internal fun LiquidAgslUniforms.downsampled(scale: Float): LiquidAgslUniforms = copy(
    widthPx = widthPx * scale,
    heightPx = heightPx * scale,
    cornerRadiusPx = cornerRadiusPx * scale,
    bezelPx = bezelPx * scale,
    refractionStrength = refractionStrength * scale,
    chromaticAberration = chromaticAberration * scale,
)

/**
 * Builds Android [RenderEffect] instances for API 33+ AGSL refraction and API 31+ hardware blur.
 * Isolated behind `@RequiresApi` helper objects so ART class verification on API 23..30 never
 * touches `RuntimeShader` or `RenderEffect` symbols.
 */
object LiquidGlassRenderEffectFactory {
    private const val TAG = "LiquidGlassShader"

    @Volatile
    var shaderCompilationFailed: Boolean = false
        private set

    @Volatile
    var lastShaderFailure: String? = null
        private set

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun createReusableAgslSession(
        agslSource: String = LIQUID_GLASS_AGSL_SOURCE,
    ): Any? {
        if (shaderCompilationFailed) return null
        return runCatching {
            Api33AgslSession(agslSource)
        }.onFailure { error ->
            shaderCompilationFailed = true
            lastShaderFailure = error.message ?: error::class.java.simpleName
            Log.w(TAG, "AGSL RuntimeShader compilation failed; falling back to NativeBlur", error)
        }.getOrNull()
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun updateAgslSessionRenderEffect(
        session: Any,
        uniforms: LiquidAgslUniforms,
        cachedBlurEffect: RenderEffect?,
    ): RenderEffect? {
        if (shaderCompilationFailed) return null
        if (uniforms.widthPx < 2f || uniforms.heightPx < 2f) return null
        val agslSession = session as? Api33AgslSession ?: return null
        return runCatching {
            agslSession.buildEffect(uniforms, cachedBlurEffect)
        }.onFailure { error ->
            shaderCompilationFailed = true
            lastShaderFailure = error.message ?: error::class.java.simpleName
            Log.w(TAG, "AGSL RenderEffect update failed; falling back to NativeBlur", error)
        }.getOrNull()
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun createAgslGlassRenderEffect(
        uniforms: LiquidAgslUniforms,
        blurRadiusPx: Float,
        downsampleScale: Float = DefaultBackdropDownsampleScale,
    ): RenderEffect? {
        if (shaderCompilationFailed) return null
        if (uniforms.widthPx < 2f || uniforms.heightPx < 2f) return null
        return runCatching {
            val scale = normalizeBackdropScale(downsampleScale)
            val blurEffect = Api31BlurHelper.cachedPureBlur(scaleBlurRadiusForDownsample(blurRadiusPx, scale))
            Api33AgslSession(LIQUID_GLASS_AGSL_SOURCE).buildEffect(uniforms.downsampled(scale), blurEffect)
        }.onFailure { error ->
            shaderCompilationFailed = true
            lastShaderFailure = error.message ?: error::class.java.simpleName
            Log.w(TAG, "AGSL RuntimeShader compilation failed; falling back to NativeBlur", error)
        }.getOrNull()
    }

    @RequiresApi(Build.VERSION_CODES.S)
    fun createPureBlurRenderEffect(blurRadiusPx: Float): RenderEffect? =
        Api31BlurHelper.cachedPureBlur(blurRadiusPx)

    @RequiresApi(Build.VERSION_CODES.S)
    fun createNativeBlurRenderEffect(
        blurRadiusPx: Float,
        saturation: Float = 1f,
    ): RenderEffect? {
        if (blurRadiusPx < 0.5f) return null
        return Api31BlurHelper.cachedBlurWithSaturation(blurRadiusPx, saturation)
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class Api33AgslSession(agslSource: String) {
    private val shader = RuntimeShader(agslSource)

    fun buildEffect(
        uniforms: LiquidAgslUniforms,
        cachedBlurEffect: RenderEffect?,
    ): RenderEffect {
        shader.setFloatUniform("uSize", uniforms.widthPx, uniforms.heightPx)
        shader.setFloatUniform("uCornerRadius", uniforms.cornerRadiusPx)
        shader.setFloatUniform("uBezelPx", uniforms.bezelPx)
        shader.setFloatUniform("uRefractionStrength", uniforms.refractionStrength)
        shader.setFloatUniform("uChromaticAberration", uniforms.chromaticAberration)
        shader.setFloatUniform("uSaturation", uniforms.saturation)
        shader.setFloatUniform("uBrightness", uniforms.brightness)
        shader.setFloatUniform(
            "uTintColor",
            uniforms.tintColor.red,
            uniforms.tintColor.green,
            uniforms.tintColor.blue,
            uniforms.tintColor.alpha,
        )
        shader.setFloatUniform("uDarkMode", if (uniforms.darkMode) 1f else 0f)

        val refractEffect = RenderEffect.createRuntimeShaderEffect(shader, "backdrop")
        return if (cachedBlurEffect == null) {
            refractEffect
        } else {
            RenderEffect.createChainEffect(refractEffect, cachedBlurEffect)
        }
    }
}

@RequiresApi(Build.VERSION_CODES.S)
private object Api31BlurHelper {
    private const val MAX_SAT_CACHE_SIZE = 64
    private val pureBlurCache = ConcurrentHashMap<Int, RenderEffect>()
    private val saturatedBlurCache = ConcurrentHashMap<Long, RenderEffect>()

    fun cachedPureBlur(blurRadiusPx: Float): RenderEffect? {
        val radiusInt = blurRadiusPx.coerceIn(0f, 96f).roundToInt()
        if (radiusInt < 1) return null
        return pureBlurCache.getOrPut(radiusInt) {
            val radius = radiusInt.toFloat()
            RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
        }
    }

    fun cachedBlurWithSaturation(blurRadiusPx: Float, saturation: Float): RenderEffect? {
        val blur = cachedPureBlur(blurRadiusPx) ?: return null
        val clampedSat = saturation.coerceIn(1f, 2.2f)
        if (clampedSat <= 1.02f) return blur

        val radiusInt = blurRadiusPx.coerceIn(0f, 96f).roundToInt()
        val satKey = (clampedSat * 50f).roundToInt()
        val cacheKey = (radiusInt.toLong() shl 16) or (satKey.toLong() and 0xFFFFL)
        if (saturatedBlurCache.size >= MAX_SAT_CACHE_SIZE && !saturatedBlurCache.containsKey(cacheKey)) {
            saturatedBlurCache.clear()
        }
        return saturatedBlurCache.getOrPut(cacheKey) {
            val matrix = ColorMatrix().apply { setSaturation(satKey / 50f) }
            val colorFilterEffect = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(matrix))
            RenderEffect.createChainEffect(colorFilterEffect, blur)
        }
    }
}
