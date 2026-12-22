package app.irisoptic.uimobile.shell

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.text
import app.irisoptic.corebridge.with
import app.irisoptic.designsystem.liquid.components.controls.LiquidTextField
import app.irisoptic.designsystem.liquid.components.controls.LiquidConfirmDialog
import app.irisoptic.featurestate.normalizePanId
import app.irisoptic.uimobile.player.MobileWebViewSniffer
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassSheet
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.IrisAppViewModel
import java.util.Locale
import kotlinx.serialization.json.JsonObject

/**
 * Global top-level host for source-resolution overlays (`auth`, `files`, `parserUrl`).
 * Mounted above both `Player` and `Settings` so pan authorization and file picking are
 * always visible and interactive regardless of the active route.
 */
@Composable
fun MobileSourceAuthHost(
    model: IrisAppViewModel,
    modifier: Modifier = Modifier,
) {
    val sourceState by model.sourceSearch.state.collectAsStateWithLifecycle()
    var dismissedFilesRef by remember { mutableStateOf<List<JsonObject>?>(null) }
    var dismissedParserUrl by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(sourceState.files) {
        if (sourceState.files.isEmpty()) dismissedFilesRef = null
    }
    LaunchedEffect(sourceState.parserUrl) {
        if (sourceState.parserUrl.isNullOrBlank()) dismissedParserUrl = null
    }
    LaunchedEffect(sourceState.selection) {
        dismissedFilesRef = null
        dismissedParserUrl = null
    }

    val playback by model.playback.state.collectAsStateWithLifecycle()
    playback.sniffRequest?.let { MobileWebViewSniffer(it, model.playback) }
    val sourcePrompt = sourceState.sharePasswordRequirement
    val playPrompt = playback.sharePasswordRequirement
    val activeAuth = sourceState.auth?.normalizedPanAuth()?.takeUnless {
        it.text("entry") == "playback" &&
            (playback.error?.code == "PAN_QUOTA_FULL" || sourceState.detailError?.code == "PAN_QUOTA_FULL")
    }
    val activeFiles = sourceState.files.takeIf { it.isNotEmpty() && it !== dismissedFilesRef }
    val activeParserUrl = sourceState.parserUrl?.takeIf { it.isNotBlank() && it != dismissedParserUrl }

    when {
        playPrompt != null -> SharePasswordDialog(
            requirement = playPrompt,
            current = { model.playback.state.value.sharePasswordRequirement },
            submit = model.playback::submitSharePassword,
            dismiss = { model.playback.dismissHistoryPrompt(); model.playback.dismissSharePassword() },
        )
        sourcePrompt != null -> SharePasswordDialog(
            requirement = sourcePrompt,
            current = { model.sourceSearch.state.value.sharePasswordRequirement },
            submit = model.sourceSearch::submitSharePassword,
            dismiss = model.sourceSearch::dismissSharePassword,
        )
        activeAuth != null -> GlobalPanAuthSheet(
            auth = activeAuth,
            onStart = model.sourceSearch::startAuth,
            onConfirm = model.sourceSearch::confirmAuth,
            onCancel = { model.playback.dismissHistoryPrompt(); model.sourceSearch.cancelAuth() },
            modifier = modifier,
        )

        activeFiles != null -> GlobalFileChoicesSheet(
            files = activeFiles,
            onChoose = { file -> model.sourceSearch.chooseFile(file) },
            onDismiss = { model.playback.dismissHistoryPrompt(); dismissedFilesRef = activeFiles },
            modifier = modifier,
        )

        activeParserUrl != null -> GlobalExternalParserSheet(
            parserUrl = activeParserUrl,
            onDismiss = { dismissedParserUrl = activeParserUrl },
            modifier = modifier,
        )
    }
}

internal fun JsonObject.normalizedPanAuth(): JsonObject? {
    val id = normalizePanId(text("panId").ifBlank { text("pan").ifBlank { text("provider") } })
    if (id == "direct" || text("code") == "PAN_QUOTA_FULL") return null
    return if (id.isBlank()) this else with("panId" to id)
}

@Composable
private fun SharePasswordDialog(
    requirement: JsonObject,
    current: () -> JsonObject?,
    submit: (String) -> Unit,
    dismiss: () -> Unit,
) {
    var password by remember(requirement) { mutableStateOf("") }
    val source = listOf(
        requirement.text("siteName").ifBlank { requirement.text("siteKey") },
        requirement.text("flag"),
        normalizePanId(requirement.text("pan")),
    ).filter { it.isNotBlank() && it != "direct" }.joinToString(" · ")
    LiquidConfirmDialog(
        visible = true,
        title = "需要分享提取码",
        message = listOf(requirement.text("message"), source).filter(String::isNotBlank).joinToString("\n"),
        confirmLabel = "确认",
        confirmEnabled = password.isNotBlank(),
        onConfirm = {
            val input = password.trim()
            password = ""
            if (input.isNotEmpty() && current() == requirement) submit(input)
        },
        onDismiss = { if (current() == requirement) dismiss() },
        extraContent = {
            LiquidTextField(
                value = password, onValueChange = { password = it },
                placeholder = "请输入分享提取码", isPassword = true,
            )
        },
    )
}

@Composable
internal fun SourceOverlayFrame(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    BackHandler(onBack = onDismiss)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.56f))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        LiquidGlassSheet(
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 600.dp)
                .imePadding()
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) {},
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SourceOverlayHeaderRow(title = title, onDismiss = onDismiss)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = content,
                )
            }
        }
    }
}

@Composable
private fun SourceOverlayHeaderRow(
    title: String,
    onDismiss: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            color = colors.fg,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(colors.ctrlBg)
                .tactilePress(TactilePressScale.Icon, onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Icon(LiquidIcons.Close, contentDescription = "关闭", modifier = Modifier.size(16.dp), tint = colors.fg)
        }
    }
}

internal fun formatFileChoiceSize(file: JsonObject): String {
    val label = file.text("sizeLabel").trim().ifEmpty { file.text("sizeText").trim() }
    if (label.isNotEmpty()) return label

    val bytes = file.text("sizeBytes").toLongOrNull()?.takeIf { it > 0 }
        ?: file.text("size").toLongOrNull()?.takeIf { it > 0 }
        ?: return ""
    val (divisor, unit) = when {
        bytes >= (1L shl 30) -> (1L shl 30) to "GB"
        bytes >= (1L shl 20) -> (1L shl 20) to "MB"
        bytes >= (1L shl 10) -> (1L shl 10) to "KB"
        else -> return "$bytes B"
    }
    val value = String.format(Locale.ROOT, "%.2f", bytes.toDouble() / divisor).trimEnd('0').trimEnd('.')
    return "$value $unit"
}

@Composable
private fun GlobalFileChoicesSheet(
    files: List<JsonObject>,
    onChoose: (JsonObject) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SourceOverlayFrame(title = "选择视频文件（${files.size}）", onDismiss = onDismiss, modifier = modifier) {
        files.forEach { file -> FileChoiceRow(file) { onChoose(file) } }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun FileChoiceRow(file: JsonObject, onChoose: () -> Unit) {
    val name = file.text("name", file.text("fileName", file.text("fileId", file.text("id", "未命名文件"))))
    SourceChoiceRow(name, formatFileChoiceSize(file), onChoose)
}

@Composable
internal fun SourceChoiceRow(name: String, sizeLabel: String, onChoose: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.ctrlBg)
            .border(1.dp, colors.ctrlBorder, RoundedCornerShape(14.dp))
            .tactilePress(TactilePressScale.Row, onClick = onChoose)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(LiquidIcons.Folder, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.accent)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, color = colors.fg, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (sizeLabel.isNotBlank()) {
                Text(sizeLabel, color = colors.muted, style = MaterialTheme.typography.labelSmall)
            }
        }
        Icon(LiquidIcons.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp), tint = colors.muted)
    }
}

@Composable
private fun GlobalExternalParserSheet(
    parserUrl: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = IrisLiquidTheme.colors
    SourceOverlayFrame(title = "需要外部解析播放", onDismiss = onDismiss, modifier = modifier) {
        Text(
            text = "当前片源未提供直链，可尝试在系统浏览器中打开解析地址。",
            color = colors.muted,
            style = MaterialTheme.typography.bodyMedium,
        )
        AuthInfoBanner(parserUrl)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AuthActionButton(
                label = "打开外部解析",
                enabled = true,
                primary = true,
                onClick = {
                    openExternalUrl(context, parserUrl)
                    onDismiss()
                },
                modifier = Modifier.weight(1f),
            )
            AuthActionButton(label = "关闭", enabled = true, primary = false, onClick = onDismiss)
        }
        Spacer(Modifier.height(4.dp))
    }
}

internal fun openExternalUrl(context: Context, rawUrl: String): Boolean {
    val uri = runCatching { Uri.parse(rawUrl.trim()) }.getOrNull() ?: return false
    if (uri.scheme.isNullOrBlank()) return false
    return runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)
}
