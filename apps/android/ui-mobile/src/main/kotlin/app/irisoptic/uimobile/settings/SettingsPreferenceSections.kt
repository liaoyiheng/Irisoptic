package app.irisoptic.uimobile.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.corebridge.bool
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.liquid.components.controls.LiquidSegmentedControl
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.PlaybackState
import app.irisoptic.featurestate.SettingsState
import app.irisoptic.player.engine.PlayerEngineKind
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val EngineOptions = listOf(
    PlayerEngineKind.EXO to "Media3 (ExoPlayer)",
    PlayerEngineKind.MPV to "mpv",
)

private val DanmakuAreaOptions = listOf(0.25f to "25%", 0.50f to "50%", 1.0f to "全屏")
private val DanmakuFontOptions = listOf(13f to "小", 16f to "标准", 20f to "大")
private val LanguageOptions = listOf(
    "zh-CN" to "简体中文",
    "zh-TW" to "繁體中文",
    "en-US" to "English",
    "ja-JP" to "日本語",
)
private val RegionOptions = listOf(
    "CN" to "中国大陆",
    "HK" to "香港",
    "TW" to "台湾",
    "JP" to "日本",
    "US" to "美国",
    "GB" to "英国",
    "KR" to "韩国",
)
private val CertificationOptions = listOf(
    "" to "默认不限",
    "G" to "G · 普遍级",
    "PG-13" to "PG-13",
    "R" to "R · 限制级",
)

@Composable
internal fun PreferencesSettingsSection(
    model: IrisAppViewModel,
    settings: SettingsState,
) {
    val prefs = settings.catalogPreferences
    val language = prefs.text("language", "zh-CN")
    val backendRegion = prefs.text("region", "CN")
    val regions = resolveCatalogRegionPair(backendRegion, prefs.text("watchRegion"))
    val certification = prefs.text("certification", "")
    val includeAdult = prefs.bool("includeAdult", false)

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SettingsGroupCard(
            title = "资料语言与观看地区",
            footer = "用于资料检索展示语言、发行与观看服务地区及内容分级偏好，发行与观看地区可独立设置。",
        ) {
            PreferencesCoreRows(
                language = language,
                releaseRegion = regions.releaseRegion,
                watchRegion = regions.watchRegion,
                onSelectLanguage = { next ->
                    model.settings.setCatalogPreferences(
                        next, regions.releaseRegion, certification, includeAdult, watchRegion = regions.watchRegion,
                    )
                },
                onSelectReleaseRegion = { next ->
                    model.settings.setCatalogPreferences(
                        language, next, certification, includeAdult, watchRegion = regions.watchRegion,
                    )
                },
                onSelectWatchRegion = { next ->
                    model.settings.setCatalogPreferences(
                        language, regions.releaseRegion, certification, includeAdult, watchRegion = next,
                    )
                },
            )
            SettingsDivider()
            PreferencesRatingRows(
                certification = certification,
                includeAdult = includeAdult,
                onSelectCertification = { next ->
                    model.settings.setCatalogPreferences(
                        language, regions.releaseRegion, next, includeAdult, watchRegion = regions.watchRegion,
                    )
                },
                onToggleAdult = { next ->
                    model.settings.setCatalogPreferences(
                        language, regions.releaseRegion, certification, next, watchRegion = regions.watchRegion,
                    )
                },
            )
        }
    }
}

@Composable
private fun PreferencesCoreRows(
    language: String,
    releaseRegion: String,
    watchRegion: String,
    onSelectLanguage: (String) -> Unit,
    onSelectReleaseRegion: (String) -> Unit,
    onSelectWatchRegion: (String) -> Unit,
) {
    SettingsDropdownRow(
        title = "TMDB 资料语言",
        subtitle = "用于作品名称、简介与演职表语言。",
        options = LanguageOptions,
        selectedId = language,
        onSelect = onSelectLanguage,
    )
    SettingsDivider()
    SettingsDropdownRow(
        title = "默认发行地区",
        subtitle = "用于发行日期与分级。",
        options = RegionOptions,
        selectedId = releaseRegion,
        onSelect = onSelectReleaseRegion,
    )
    SettingsDivider()
    SettingsDropdownRow(
        title = "观看服务地区",
        subtitle = "用于观看平台（watchRegion）资料。",
        options = RegionOptions,
        selectedId = watchRegion,
        onSelect = onSelectWatchRegion,
    )
}

@Composable
private fun PreferencesRatingRows(
    certification: String,
    includeAdult: Boolean,
    onSelectCertification: (String) -> Unit,
    onToggleAdult: (Boolean) -> Unit,
) {
    SettingsDropdownRow(
        title = "内容分级标准",
        subtitle = "用于探索页影片年龄分级筛选。",
        options = CertificationOptions,
        selectedId = certification,
        onSelect = onSelectCertification,
    )
    SettingsDivider()
    SettingsSwitchRow(
        title = "包含成人分级内容",
        subtitle = "开启后在 TMDB 探索与检索结果中包含成人内容分级。",
        checked = includeAdult,
        onCheckedChange = onToggleAdult,
    )
}

@Composable
internal fun PlaybackSettingsSection(
    model: IrisAppViewModel,
    settings: SettingsState,
    playback: PlaybackState,
) {
    val selectedEngineIdx = EngineOptions.indexOfFirst { it.first == settings.defaultEngine }.coerceAtLeast(0)
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SettingsGroupCard(
            title = "播放内核",
            footer = "此偏好适用于 Android；播放页内仍可临时切换内核。",
        ) {
            SettingsSegmentRow("默认播放内核", EngineOptions.map { it.second }, selectedEngineIdx) {
                model.settings.setDefaultEngine(EngineOptions[it].first)
            }
        }
        SettingsGroupCard(title = "点播播放偏好") {
            SettingsSwitchRow(
                title = "点播自动连播",
                subtitle = "当前集自然播完后，自动继续播放当前线路的下一集。",
                checked = playback.autoNext,
                onCheckedChange = { model.playback.setAutoNext(it) },
            )
            SettingsDivider()
            SettingsSwitchRow(
                title = "播放信息常显",
                subtitle = "播放时持续展示分辨率、解码器与缓冲诊断摘要。",
                checked = playback.showInformation,
                onCheckedChange = { model.playback.setInformation(it) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LiveSettingsSection(
    model: IrisAppViewModel,
    settings: SettingsState,
    playback: PlaybackState,
) {
    val style = playback.danmakuStyle
    val areaIdx = DanmakuAreaOptions.indices.minByOrNull { abs(DanmakuAreaOptions[it].first - style.areaRatio) } ?: 2
    val fontIdx = DanmakuFontOptions.indices.minByOrNull { abs(DanmakuFontOptions[it].first - style.fontSizeSp) } ?: 1


    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SettingsGroupCard(title = "直播弹幕开关") {
            SettingsSwitchRow(
                title = "默认开启弹幕",
                subtitle = "进入直播间或播放带弹幕内容时自动显示弹幕。",
                checked = playback.danmaku,
                onCheckedChange = { model.playback.setDanmaku(it) },
            )
        }
        SettingsGroupCard(title = "弹幕显示样式") {
            SettingsSegmentRow("显示区域", DanmakuAreaOptions.map { it.second }, areaIdx) {
                model.playback.updateDanmakuStyle(style.copy(areaRatio = DanmakuAreaOptions[it].first))
            }
            SettingsSegmentRow("弹幕字号", DanmakuFontOptions.map { it.second }, fontIdx) {
                model.playback.updateDanmakuStyle(style.copy(fontSizeSp = DanmakuFontOptions[it].first))
            }
            SettingsSliderRow(
                title = "弹幕透明度",
                valueLabel = "${(style.opacity * 100f).roundToInt()}%",
                value = style.opacity.coerceIn(0f, 1f),
                valueRange = 0f..1f,
                onValueChange = { model.playback.updateDanmakuStyle(style.copy(opacity = it)) },
            )
            SettingsSliderRow(
                title = "弹幕速度",
                valueLabel = "${String.format(Locale.US, "%.1f", style.speedFactor)}×",
                value = style.speedFactor.coerceIn(0.5f, 2.0f),
                valueRange = 0.5f..2.0f,
                onValueChange = { model.playback.updateDanmakuStyle(style.copy(speedFactor = it)) },
            )
        }
        LiveKeywords(model, settings)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveKeywords(model: IrisAppViewModel, settings: SettingsState) {
    var keywordInput by remember { mutableStateOf("") }
    val blockedKeywords = settings.liveDanmakuBlocklist
    SettingsGroupCard(
        title = "关键词屏蔽",
        footer = "点击已添加的屏蔽词可立即移除；屏蔽词实时持久化并同步用于直播间弹幕过滤。",
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SettingsTextField(
                value = keywordInput,
                onValueChange = { keywordInput = it },
                label = "",
                placeholder = "输入要屏蔽的弹幕关键词",
                modifier = Modifier.weight(1f),
            )
            SettingsPillButton(
                label = "添加",
                onClick = {
                    val word = keywordInput.trim()
                    if (word.isNotEmpty() && word !in blockedKeywords) {
                        model.settings.setLiveDanmakuBlocklist(blockedKeywords + word)
                        keywordInput = ""
                    }
                },
                primary = true,
                enabled = keywordInput.isNotBlank(),
                compact = true,
            )
        }
        if (blockedKeywords.isEmpty()) {
            SettingsNote(text = "暂无屏蔽词")
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                blockedKeywords.forEach { word ->
                    LiveKeywordChip(
                        word = word,
                        onRemove = {
                            model.settings.setLiveDanmakuBlocklist(blockedKeywords.filterNot { it == word })
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveKeywordChip(word: String, onRemove: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(colors.ctrlBg, CircleShape)
            .border(1.dp, colors.ctrlBorder, CircleShape)
            .tactilePress(scale = TactilePressScale.Pill, onClick = onRemove)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = word,
            color = colors.fg,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        Icon(
            imageVector = LiquidIcons.Close,
            contentDescription = "移除 $word",
            tint = colors.muted,
            modifier = Modifier.size(13.dp),
        )
    }
}
