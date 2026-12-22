package app.irisoptic.uimobile.settings

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.buildIrisImageRequest
import app.irisoptic.designsystem.liquid.components.controls.LiquidSegmentedControl
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.optics.LiquidBackdropSource
import app.irisoptic.designsystem.liquid.optics.LiquidGlassCircle
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.optics.LiquidRenderCapability
import app.irisoptic.designsystem.liquid.optics.LiquidRenderTierOverride
import app.irisoptic.designsystem.liquid.optics.LocalLiquidBackdropState
import app.irisoptic.designsystem.liquid.optics.rememberLiquidBackdropState
import app.irisoptic.designsystem.liquid.optics.rememberLiquidRenderCapability
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.designsystem.liquid.theme.LiquidGlassMode
import app.irisoptic.featurestate.CatalogState
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.SettingsState
import coil.compose.AsyncImage
import kotlinx.serialization.json.JsonObject
import kotlin.math.roundToInt

private val RenderTierOptions = listOf(
    LiquidRenderTierOverride.Auto to "自动",
    LiquidRenderTierOverride.Api33Agsl to "AGSL",
    LiquidRenderTierOverride.Api31Blur to "模糊",
    LiquidRenderTierOverride.LegacyFallback to "降级",
)

private val GlassStylePresets = listOf(
    0.5f to "通透 Clear",
    0.2f to "磨砂 Tinted",
)

@Composable
internal fun AppearanceSettingsSection(
    model: IrisAppViewModel,
    settings: SettingsState,
    glassTransparency: Float,
    onGlassTransparencyChange: (Float) -> Unit,
    renderTierOverride: LiquidRenderTierOverride,
    onRenderTierOverrideChange: (LiquidRenderTierOverride) -> Unit,
) {
    val config = IrisLiquidTheme.config
    val capability = rememberLiquidRenderCapability(config)
    val systemDark = isSystemInDarkTheme()
    var followSystem by rememberSaveable { mutableStateOf(false) }

    val catalogState by model.catalog.state.collectAsStateWithLifecycle()
    val dunePreviewUrl = remember(catalogState, settings.tmdb) {
        resolveDunePreviewImageUrl(catalogState, settings.tmdb)
    }

    LaunchedEffect(followSystem, systemDark) {
        if (followSystem && settings.darkTheme != systemDark) {
            model.settings.setDarkTheme(systemDark)
        }
    }
    LaunchedEffect(settings.darkTheme, systemDark) {
        if (followSystem && settings.darkTheme != systemDark) {
            followSystem = false
        }
    }

    val themeMode = resolveThemeMode(followSystem = followSystem, darkTheme = settings.darkTheme)
    val themeModes = remember { SettingsThemeMode.entries }
    val selectedThemeIdx = themeModes.indexOf(themeMode).coerceAtLeast(0)
    val selectedGlassIdx = if (config.effectiveMode == LiquidGlassMode.Clear) 0 else 1
    val selectedTierIdx = RenderTierOptions.indexOfFirst { it.first == renderTierOverride }.coerceAtLeast(0)
    val percent = (glassTransparency * 100f).roundToInt()
    val modeLabel = if (config.effectiveMode == LiquidGlassMode.Clear) "Clear 通透" else "Tinted 雾面"

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        AppearanceMaterialCard(
            themeLabels = themeModes.map { it.label },
            selectedThemeIdx = selectedThemeIdx,
            onSelectTheme = { idx ->
                val chosen = themeModes[idx]
                followSystem = chosen == SettingsThemeMode.System
                model.settings.setDarkTheme(resolveDarkThemeForMode(chosen, systemDark))
            },
            selectedGlassIdx = selectedGlassIdx,
            glassTransparency = glassTransparency,
            transparencyPercent = percent,
            modeLabel = modeLabel,
            onGlassTransparencyChange = onGlassTransparencyChange,
            reducedMotion = settings.reducedMotion,
            onReducedMotionChange = { model.settings.setReducedMotion(it) },
        )
        Text("剧照预览", modifier = Modifier.padding(start = 12.dp), color = IrisLiquidTheme.colors.muted, fontSize = 13.sp)
        DuneGlassPreviewCard(
            duneImageUrl = dunePreviewUrl,
            mode = config.effectiveMode,
            capability = capability,
            transparency = config.clampedTransparency,
        )
        RenderDiagnostics(capability, selectedTierIdx, onRenderTierOverrideChange)
    }
}

@Composable
private fun AppearanceMaterialCard(
    themeLabels: List<String>,
    selectedThemeIdx: Int,
    onSelectTheme: (Int) -> Unit,
    selectedGlassIdx: Int,
    glassTransparency: Float,
    transparencyPercent: Int,
    modeLabel: String,
    onGlassTransparencyChange: (Float) -> Unit,
    reducedMotion: Boolean,
    onReducedMotionChange: (Boolean) -> Unit,
) {
    SettingsGroupCard(
        title = "显示与材质",
        footer = "系统减少透明度或增强对比度时，优先使用系统设置；≤ 30% 自动切换为 Tinted 雾面模式。",
    ) {
        SettingsSegmentRow(
            title = "外观模式",
            items = themeLabels,
            selectedIndex = selectedThemeIdx,
            onSelect = onSelectTheme,
        )
        SettingsDivider()
        SettingsSegmentRow("液态玻璃风格", GlassStylePresets.map { it.second }, selectedGlassIdx) {
            onGlassTransparencyChange(GlassStylePresets[it].first)
        }
        SettingsSliderRow(
            title = "玻璃透明度（$modeLabel）",
            valueLabel = "$transparencyPercent%",
            value = glassTransparency,
            valueRange = 0f..1f,
            onValueChange = onGlassTransparencyChange,
        )
        SettingsDivider()
        SettingsSwitchRow(
            title = "减弱动态效果",
            subtitle = "简化页面过渡、透镜放大与骨架微光动效",
            checked = reducedMotion,
            onCheckedChange = onReducedMotionChange,
        )
    }
}

@Composable
private fun DuneGlassPreviewCard(
    duneImageUrl: String,
    mode: LiquidGlassMode,
    capability: LiquidRenderCapability,
    transparency: Float,
) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(22.dp)
    val previewBackdropState = rememberLiquidBackdropState()
    var imageFailed by remember(duneImageUrl) { mutableStateOf(false) }

    LaunchedEffect(mode, capability, transparency) {
        previewBackdropState.invalidateBackdrop()
    }

    CompositionLocalProvider(LocalLiquidBackdropState provides previewBackdropState) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(178.dp)
                .clip(shape),
        ) {
            LiquidBackdropSource(
                state = previewBackdropState,
                modifier = Modifier.fillMaxSize(),
            ) {
                DuneStillBackdrop(modifier = Modifier.fillMaxSize())
                if (duneImageUrl.isNotBlank() && !imageFailed) {
                    AsyncImage(
                        model = buildIrisImageRequest(context, duneImageUrl, IrisImageUsage.LandscapeCard),
                        contentDescription = "《沙丘》剧照",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        onSuccess = { previewBackdropState.invalidateBackdrop() },
                        onError = { imageFailed = true },
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.42f to Color.Transparent,
                                1.0f to Color(0x88100A07),
                            ),
                        ),
                )
            }

            Text("沙丘", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.BottomStart).padding(16.dp))

            DunePreviewFloatingControls(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            )
        }
    }
}

private fun resolveDunePreviewImageUrl(catalog: CatalogState, tmdb: JsonObject): String {
    val candidates = buildList {
        addAll(catalog.drama)
        addAll(catalog.discover)
        catalog.movieShelves.forEach { addAll(it.items("items")) }
    }
    val matched = candidates.firstOrNull { it.text("id") == "438631" }
    val fromCatalog = matched?.text("backdropUrl", matched.text("stillUrl", matched.text("posterUrl"))).orEmpty()
    if (fromCatalog.isNotBlank()) return fromCatalog
    val imageBase = tmdb.text("imageBase").ifBlank { "https://image.tmdb.org/t/p" }.trimEnd('/')
    return "$imageBase/w780/jYEW5xZkZk2WTrdbMGAPFuBqbDc.jpg"
}

@Composable
private fun DunePreviewFloatingControls(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LiquidGlassPill(adaptiveDarkOnLight = true) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .background(Color.White.copy(alpha = 0.22f))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = LiquidIcons.Movie,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = "电影",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
                Text(
                    text = "剧集",
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )

            }
        }
        LiquidGlassCircle(
            modifier = Modifier.size(42.dp),
            adaptiveDarkOnLight = true,
        ) {
            Icon(
                imageVector = LiquidIcons.Search,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(18.dp),
            )
        }
    }
}

@Composable
private fun DuneStillBackdrop(modifier: Modifier = Modifier) {
    val skyBrush = remember {
        Brush.verticalGradient(
            0.0f to Color(0xFF2B1B12),
            0.34f to Color(0xFF8C4E24),
            0.62f to Color(0xFFD88B44),
            1.0f to Color(0xFF23130B),
        )
    }
    Canvas(modifier = modifier.background(skyBrush)) {
        val w = size.width
        val h = size.height

        drawDuneSun(w, h)

        val farDune = Path().apply {
            moveTo(0f, h * 0.56f)
            cubicTo(w * 0.24f, h * 0.44f, w * 0.48f, h * 0.50f, w * 0.74f, h * 0.58f)
            cubicTo(w * 0.86f, h * 0.62f, w * 0.94f, h * 0.54f, w, h * 0.52f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(
            path = farDune,
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFFC27739), Color(0xFF6B391B)),
                startY = h * 0.44f,
                endY = h,
            ),
        )

        val midDune = Path().apply {
            moveTo(0f, h * 0.68f)
            cubicTo(w * 0.18f, h * 0.60f, w * 0.38f, h * 0.76f, w * 0.64f, h * 0.62f)
            cubicTo(w * 0.80f, h * 0.54f, w * 0.92f, h * 0.64f, w, h * 0.60f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(
            path = midDune,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFFE09B52), Color(0xFF8C4B21), Color(0xFF3E1E0F)),
                start = Offset(w * 0.65f, h * 0.56f),
                end = Offset(w * 0.15f, h),
            ),
        )

        val foregroundDune = Path().apply {
            moveTo(0f, h * 0.84f)
            cubicTo(w * 0.26f, h * 0.70f, w * 0.52f, h * 0.88f, w, h * 0.74f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(
            path = foregroundDune,
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFF562812), Color(0xFF1F0E08)),
                startY = h * 0.70f,
                endY = h,
            ),
        )

        // Subtle wind-swept dust streaks for crisp refractive texture behind the glass pill.
        for (i in 0..3) {
            val y = h * (0.48f + i * 0.11f)
            drawLine(
                color = Color(0xFFFFE5B4).copy(alpha = 0.18f),
                start = Offset(w * 0.08f, y),
                end = Offset(w * 0.92f, y - h * 0.06f),
                strokeWidth = 2.5f,
            )
        }
    }
}

@Composable
private fun RenderDiagnostics(
    capability: LiquidRenderCapability, selectedTierIdx: Int, onRenderTierOverrideChange: (LiquidRenderTierOverride) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    SettingsGroupCard("高级诊断") {
        SettingsActionRow("玻璃渲染档位", renderCapabilityLabel(capability), if (expanded) "收起" else "展开") {
            expanded = !expanded
        }
        if (expanded) {
                LiquidSegmentedControl(
                    items = RenderTierOptions.map { it.second },
                    selectedIndex = selectedTierIdx,
                    onSelect = { idx -> onRenderTierOverrideChange(RenderTierOptions[idx].first) },
                    modifier = Modifier.fillMaxWidth(),
                )
        }
    }
}

private fun renderCapabilityLabel(capability: LiquidRenderCapability): String = when (capability) {
    LiquidRenderCapability.AgslRefraction -> "API 33+ AGSL 折射"
    LiquidRenderCapability.NativeBlur -> "API 31–32 硬件模糊"
    LiquidRenderCapability.SolidFallback -> "多层玻璃降级"
}

private fun DrawScope.drawDuneSun(w: Float, h: Float) {
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFFFFE4A8).copy(alpha = 0.85f),
                Color(0xFFE69648).copy(alpha = 0.42f),
                Color.Transparent,
            ),
            center = Offset(w * 0.72f, h * 0.34f),
            radius = h * 0.65f,
        ),
        radius = h * 0.65f,
        center = Offset(w * 0.72f, h * 0.34f),
    )
}
