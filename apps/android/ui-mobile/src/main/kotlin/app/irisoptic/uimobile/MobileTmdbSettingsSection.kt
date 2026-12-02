package app.irisoptic.uimobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisCinemaButton
import app.irisoptic.designsystem.IrisCinemaButtonVariant
import app.irisoptic.designsystem.IrisHairlineSectionHeader
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.TabularNums
import app.irisoptic.featurestate.IrisUiState
import app.irisoptic.featurestate.TMDB_DEFAULT_API_BASE
import app.irisoptic.featurestate.TMDB_DEFAULT_IMAGE_BASE
import app.irisoptic.featurestate.TMDB_DEFAULT_REGION

private val TmdbPresetRegions = listOf("CN", "HK", "TW", "US", "JP", "KR", "GB", "ALL")

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MobileTmdbSettingsSection(
    state: IrisUiState,
    onSaveTmdbConfig: (apiKey: String, region: String, apiBaseUrl: String, imageBaseUrl: String) -> Unit,
    onTestTmdbConnection: (apiKey: String, region: String, apiBaseUrl: String, imageBaseUrl: String) -> Unit,
) {
    val palette = IrisTheme.palette
    val cfg = state.tmdbConfig
    var apiKey by remember(cfg.apiKey) { mutableStateOf(cfg.apiKey) }
    var region by remember(cfg.region) { mutableStateOf(cfg.region.ifBlank { TMDB_DEFAULT_REGION }) }
    var apiBaseUrl by remember(cfg.apiBaseUrl) { mutableStateOf(cfg.apiBaseUrl) }
    var imageBaseUrl by remember(cfg.imageBaseUrl) { mutableStateOf(cfg.imageBaseUrl) }
    var showApiKey by rememberSaveable { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        IrisHairlineSectionHeader(title = "TMDB 影库配置")
        MobileGroupCard {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Movie, null, Modifier.size(18.dp), tint = palette.accent)
                    Column(Modifier.weight(1f)) {
                        Text("TMDB API 与影库数据源", style = IrisTypography.label, color = palette.tx)
                        Text(
                            text = if (cfg.isConfigured) "已配置密钥 · 地区 ${cfg.region.ifBlank { TMDB_DEFAULT_REGION }}" else "未配置密钥，首页与片库将无法加载 TMDB 榜单",
                            style = IrisTypography.micro,
                            color = if (cfg.isConfigured) palette.ok else palette.warn,
                        )
                    }
                }

                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("API Key / Read Access Token", fontSize = 12.sp) },
                    placeholder = { Text("输入 TMDB v3 API Key 或 v4 Bearer Token", fontSize = 12.sp) },
                    singleLine = true,
                    visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showApiKey = !showApiKey }) {
                            Icon(
                                imageVector = if (showApiKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (showApiKey) "隐藏密钥" else "显示密钥",
                                tint = palette.tx3,
                            )
                        }
                    },
                    colors = irisOutlinedTextFieldColors(),
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("内容地区 (Region)", style = IrisTypography.caption, color = palette.tx2)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TmdbPresetRegions.forEach { code ->
                            MobileChipButton(
                                label = if (code == "ALL") "ALL 全球" else code,
                                selected = region.trim().equals(code, ignoreCase = true),
                                onClick = { region = code },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = region,
                        onValueChange = { next ->
                            val clean = next.uppercase().filter { it.isLetter() }.take(3)
                            region = clean
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("自定义两位地区代码（如 DE / FR，或 ALL）", fontSize = 12.sp) },
                        placeholder = { Text(TMDB_DEFAULT_REGION, fontSize = 12.sp) },
                        singleLine = true,
                        colors = irisOutlinedTextFieldColors(),
                    )
                }

                OutlinedTextField(
                    value = apiBaseUrl,
                    onValueChange = { apiBaseUrl = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("可选 API 反代地址（留空默认官方）", fontSize = 12.sp) },
                    placeholder = { Text(TMDB_DEFAULT_API_BASE, fontSize = 12.sp) },
                    singleLine = true,
                    colors = irisOutlinedTextFieldColors(),
                )

                OutlinedTextField(
                    value = imageBaseUrl,
                    onValueChange = { imageBaseUrl = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("可选图片反代地址（留空默认官方）", fontSize = 12.sp) },
                    placeholder = { Text(TMDB_DEFAULT_IMAGE_BASE, fontSize = 12.sp) },
                    singleLine = true,
                    colors = irisOutlinedTextFieldColors(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MobilePrimaryButton(
                        onClick = { onSaveTmdbConfig(apiKey, region, apiBaseUrl, imageBaseUrl) },
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = "保存并应用",
                            style = IrisTypography.caption.copy(fontWeight = FontWeight.SemiBold, color = LocalContentColor.current),
                        )
                    }
                    IrisCinemaButton(
                        onClick = { onTestTmdbConnection(apiKey, region, apiBaseUrl, imageBaseUrl) },
                        enabled = !state.tmdbTesting,
                        variant = IrisCinemaButtonVariant.SurfaceGlass,
                        tvFocusRing = false,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        if (state.tmdbTesting) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = palette.tx)
                            Spacer(Modifier.width(6.dp))
                            Text("测试中…", style = IrisTypography.caption, color = palette.tx2)
                        } else {
                            Text("测试连通性", style = IrisTypography.caption, color = palette.tx)
                        }
                    }
                }

                state.tmdbTestResult?.let { result ->
                    val tint = if (result.ok) palette.ok else palette.err
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = tint.copy(alpha = 0.10f),
                        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = if (result.ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = buildString {
                                    append(result.message)
                                    if (result.latencyMs > 0L) append(" · ${result.latencyMs} ms")
                                },
                                style = IrisTypography.micro.merge(TabularNums),
                                color = tint,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}
