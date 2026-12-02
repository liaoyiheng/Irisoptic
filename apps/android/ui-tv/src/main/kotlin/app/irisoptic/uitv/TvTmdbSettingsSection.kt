package app.irisoptic.uitv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.tabularNums
import app.irisoptic.featurestate.IrisUiState
import app.irisoptic.featurestate.TMDB_DEFAULT_API_BASE
import app.irisoptic.featurestate.TMDB_DEFAULT_IMAGE_BASE
import app.irisoptic.featurestate.TMDB_DEFAULT_REGION

private val tmdbRegionOptions = listOf(
    "CN" to "CN · 大陆",
    "HK" to "HK · 香港",
    "TW" to "TW · 台湾",
    "US" to "US · 美国",
    "JP" to "JP · 日本",
    "KR" to "KR · 韩国",
    "GB" to "GB · 英国",
    "ALL" to "ALL · 全球",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TvTmdbConfigSection(
    state: IrisUiState,
    onSaveTmdbConfig: (apiKey: String, region: String, apiBaseUrl: String, imageBaseUrl: String) -> Unit,
    onTestTmdbConnection: (apiKey: String, region: String, apiBaseUrl: String, imageBaseUrl: String) -> Unit,
) {
    val palette = IrisTheme.palette
    val clipboard = LocalClipboardManager.current
    val cfg = state.tmdbConfig

    var apiKey by rememberSaveable(cfg.apiKey) { mutableStateOf(cfg.apiKey) }
    var region by rememberSaveable(cfg.region) {
        mutableStateOf(cfg.region.trim().uppercase().ifBlank { "ALL" })
    }
    var apiBaseUrl by rememberSaveable(cfg.apiBaseUrl) { mutableStateOf(cfg.apiBaseUrl) }
    var imageBaseUrl by rememberSaveable(cfg.imageBaseUrl) { mutableStateOf(cfg.imageBaseUrl) }
    var revealKey by rememberSaveable { mutableStateOf(false) }
    var pasteHint by remember { mutableStateOf<String?>(null) }

    TvSettingsGroupCard("TMDB 影库配置") {
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "支持 TMDB v3 API Key 或 v4 Read Access Token。配置保存后自动启用首页榜单、4 维发现片库与演职员/分季详情。",
                style = IrisTypography.body,
                color = palette.tx2,
            )

            TvStatusHairlineRow(
                label = "配置状态",
                value = if (cfg.isConfigured) "已配置 (${cfg.region.ifBlank { TMDB_DEFAULT_REGION }})" else "未配置 API Key",
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("API Key / Token", style = IrisTypography.label.copy(fontSize = 15.5.sp), color = palette.tx)
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = {
                        apiKey = it
                        pasteHint = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("输入 TMDB v3 Key 或 v4 Bearer Token") },
                    singleLine = true,
                    visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation(),
                    colors = tvOutlinedTextFieldColors(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvWorkspacePillButton(
                        text = if (revealKey) "隐藏密钥" else "显示密钥",
                        onClick = { revealKey = !revealKey },
                        icon = if (revealKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        fontSize = 13.5.sp,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    )
                    TvWorkspacePillButton(
                        text = "粘贴剪贴板",
                        onClick = {
                            val pasted = clipboard.getText()?.text?.trim().orEmpty()
                            if (pasted.isNotBlank()) {
                                apiKey = pasted
                                pasteHint = null
                            } else {
                                pasteHint = "剪贴板为空"
                            }
                        },
                        icon = Icons.Rounded.ContentPaste,
                        fontSize = 13.5.sp,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
                pasteHint?.let { hint ->
                    Text(hint, style = IrisTypography.caption, color = palette.warn)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("地区偏好（上映与流媒体平台）", style = IrisTypography.label.copy(fontSize = 15.5.sp), color = palette.tx)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    tmdbRegionOptions.forEach { (code, label) ->
                        TvFocusChip(
                            text = label,
                            selected = region.equals(code, ignoreCase = true),
                            onClick = { region = code },
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("可选反代地址（留空使用官方默认）", style = IrisTypography.label.copy(fontSize = 15.5.sp), color = palette.tx)
                OutlinedTextField(
                    value = apiBaseUrl,
                    onValueChange = { apiBaseUrl = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("API 反代地址") },
                    placeholder = { Text(TMDB_DEFAULT_API_BASE) },
                    singleLine = true,
                    colors = tvOutlinedTextFieldColors(),
                )
                OutlinedTextField(
                    value = imageBaseUrl,
                    onValueChange = { imageBaseUrl = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("图片反代地址") },
                    placeholder = { Text(TMDB_DEFAULT_IMAGE_BASE) },
                    singleLine = true,
                    colors = tvOutlinedTextFieldColors(),
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TvWorkspacePillButton(
                    text = "保存并应用",
                    onClick = { onSaveTmdbConfig(apiKey, region, apiBaseUrl, imageBaseUrl) },
                    icon = Icons.Rounded.Save,
                    primary = true,
                    fontSize = 14.5.sp,
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                )
                TvWorkspacePillButton(
                    text = if (state.tmdbTesting) "测试中…" else "测试连通性",
                    onClick = { onTestTmdbConnection(apiKey, region, apiBaseUrl, imageBaseUrl) },
                    icon = if (state.tmdbTesting) null else Icons.Rounded.NetworkCheck,
                    enabled = !state.tmdbTesting,
                    fontSize = 14.5.sp,
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                )
                if (state.tmdbTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = palette.accent,
                    )
                }
            }

            TvTmdbStatusBanner(state)
        }
    }
}

@Composable
private fun TvTmdbStatusBanner(state: IrisUiState) {
    val palette = IrisTheme.palette
    val testResult = state.tmdbTestResult
    when {
        testResult != null -> {
            val tone = if (testResult.ok) palette.ok else palette.err
            val icon = if (testResult.ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline
            val latencyText = if (testResult.latencyMs > 0L) " · ${testResult.latencyMs} ms" else ""
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tone.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                    .border(1.dp, tone.copy(alpha = 0.38f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, contentDescription = null, tint = tone, modifier = Modifier.size(18.dp))
                Text(
                    text = "${testResult.message}$latencyText",
                    style = IrisTypography.body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium).tabularNums(),
                    color = tone,
                )
            }
        }
        state.tmdbMissingKey -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.warn.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                    .border(1.dp, palette.warn.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = palette.warn, modifier = Modifier.size(18.dp))
                Text(
                    text = "尚未配置有效的 TMDB API Key，保存后即可刷新放映室与片库。",
                    style = IrisTypography.body.copy(fontSize = 14.sp),
                    color = palette.warn,
                )
            }
        }
    }
}
