package app.irisoptic.uimobile.live

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.components.controls.LiquidSlider
import app.irisoptic.designsystem.liquid.components.controls.LiquidTextField
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.player.danmaku.DanmakuStyleConfig
import kotlin.math.roundToInt

/**
 * Liquid Glass danmaku style tuning panel using Wave 2A [LiquidSlider].
 */
@Composable
internal fun DanmakuStyleTuningCard(
    styleConfig: DanmakuStyleConfig,
    onUpdateStyle: (DanmakuStyleConfig) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.grouped.copy(alpha = 0.85f))
            .border(1.dp, colors.hairline, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DanmakuSliderRow(
            label = "透明度",
            valueLabel = "${(styleConfig.opacity.coerceIn(0.2f, 1f) * 100f).roundToInt()}%",
            value = styleConfig.opacity.coerceIn(0.2f, 1f),
            valueRange = 0.2f..1f,
            steps = 7,
            onValueChange = { onUpdateStyle(styleConfig.copy(opacity = it)) },
        )
        DanmakuSliderRow(
            label = "显示区域",
            valueLabel = "${(styleConfig.areaRatio.coerceIn(0.25f, 1f) * 100f).roundToInt()}%",
            value = styleConfig.areaRatio.coerceIn(0.25f, 1f),
            valueRange = 0.25f..1f,
            steps = 2,
            onValueChange = { onUpdateStyle(styleConfig.copy(areaRatio = it)) },
        )
        DanmakuSliderRow(
            label = "弹幕字号",
            valueLabel = "${styleConfig.fontSizeSp.coerceIn(12f, 24f).roundToInt()}sp",
            value = styleConfig.fontSizeSp.coerceIn(12f, 24f),
            valueRange = 12f..24f,
            steps = 5,
            onValueChange = { onUpdateStyle(styleConfig.copy(fontSizeSp = it)) },
        )
    }
}

@Composable
private fun DanmakuSliderRow(
    label: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
) {
    LiquidSlider(label, valueLabel, value, onValueChange, valueRange = valueRange, steps = steps)
}

/**
 * Danmaku blocklist management card connected directly to `SettingsPresenter.liveDanmakuBlocklist`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DanmakuBlocklistCard(
    blocklist: List<String>,
    onUpdateBlocklist: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    var draft by rememberSaveable { mutableStateOf("") }

    val addKeyword: () -> Unit = {
        val cleaned = draft.trim()
        if (cleaned.isNotEmpty()) {
            val next = (blocklist + cleaned).distinct()
            onUpdateBlocklist(next)
            draft = ""
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.grouped.copy(alpha = 0.85f))
            .border(1.dp, colors.hairline, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BlocklistInput(draft, { draft = it }, addKeyword)
        if (blocklist.isEmpty()) {
            Text(
                text = "暂无屏蔽词，添加后将实时过滤包含该词的弹幕与发送者。",
                color = colors.muted,
                fontSize = 12.sp,
            )
            return@Column
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (keyword in blocklist) {
                BlockedKeyword(keyword, onUpdateBlocklist, blocklist)
            }
        }
    }
}

@Composable
private fun BlockedKeyword(keyword: String, onUpdateBlocklist: (List<String>) -> Unit, blocklist: List<String>) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(colors.ctrlBg)
            .border(1.dp, colors.ctrlBorder, RoundedCornerShape(percent = 50))
            .tactilePress(scale = TactilePressScale.Pill, role = Role.Button) {
                onUpdateBlocklist(blocklist.filterNot { it == keyword })
            }
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(keyword, color = colors.fg, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Icon(
            imageVector = LiquidIcons.Close,
            contentDescription = "移除屏蔽词 $keyword",
            tint = colors.muted,
            modifier = Modifier.size(12.dp),
        )
    }
}

@Composable
private fun BlocklistInput(draft: String, onChange: (String) -> Unit, addKeyword: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LiquidTextField(
            value = draft,
            onValueChange = onChange,
            placeholder = "添加弹幕屏蔽关键词…",
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { addKeyword() }),
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(percent = 50))
                .background(if (draft.isNotBlank()) colors.accent else colors.ctrlBg)
                .tactilePress(
                    scale = TactilePressScale.Pill,
                    enabled = draft.isNotBlank(),
                    role = Role.Button,
                    onClick = addKeyword,
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "屏蔽",
                color = if (draft.isNotBlank()) androidx.compose.ui.graphics.Color.White else colors.muted,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
