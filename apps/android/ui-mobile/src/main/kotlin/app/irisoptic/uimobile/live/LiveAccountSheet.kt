package app.irisoptic.uimobile.live

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.IrisIcons
import app.irisoptic.designsystem.IrisQrCode
import app.irisoptic.designsystem.liquid.components.controls.LiquidConfirmDialog
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.optics.LiquidGlassSheet
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.LivePresenter
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject

/**
 * Quick entry bar for live platform accounts (Bilibili QR login & account status).
 */
@Composable
fun LiveAccountQuickBar(
    accounts: List<LiveAccountUi>,
    startingQr: Boolean,
    onStartBiliLogin: () -> Unit,
    onClearAccount: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val biliAccount = remember(accounts) {
        accounts.firstOrNull { it.platform == LivePlatforms.Bilibili.id && it.authenticated }
    }
    var confirmLogout by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = metrics.pageMargin)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.grouped.copy(alpha = 0.72f))
            .border(1.dp, colors.hairline, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(LivePlatforms.Bilibili.brandColor),
            contentAlignment = Alignment.Center,
        ) {
            Text("B", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (biliAccount != null) "哔哩哔哩已登录 · ${biliAccount.displayName}" else "哔哩哔哩账号未登录",
                color = colors.fg,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (biliAccount != null) "已解锁高画质与完整弹幕" else "扫码登录后可解锁原画流与完整弹幕",
                color = colors.muted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        AccountAction(biliAccount != null, startingQr, onStartBiliLogin) { confirmLogout = true }
    }

    LiquidConfirmDialog(
        visible = confirmLogout && biliAccount != null,
        title = "退出哔哩哔哩账号？",
        message = "退出后将恢复访客画质，如需原画流需重新扫码登录。",
        confirmLabel = "退出登录",
        dismissLabel = "取消",
        isDestructive = true,
        onConfirm = {
            confirmLogout = false
            onClearAccount(LivePlatforms.Bilibili.id)
        },
        onDismiss = { confirmLogout = false },
    )
}

/**
 * Bilibili QR login sheet reusing [IrisQrCode] and polling [LivePresenter.pollQrLogin].
 */
@Composable
fun LiveBiliQrLoginSheet(
    qr: JsonObject,
    presenter: LivePresenter,
) {
    val link = qr.text("url", qr.text("qrUrl"))
    val isPreview = link.startsWith("https://preview.invalid/")
    val status = qr.text("state", "waitingScan")
    val isExpired = status == "expired"
    val isFailed = status in setOf("failed", "error")

    LaunchedEffect(qr["sessionId"], isExpired, isFailed, isPreview) {
        if (!isPreview && !isExpired && !isFailed) {
            while (true) {
                delay(2_000L)
                presenter.pollQrLogin()
            }
        }
    }

    val statusText = when {
        isPreview -> "示范扫码授权"
        status == "waitingScan" -> "请使用哔哩哔哩 App 扫描上方二维码"
        status == "pendingConfirm" -> "已扫码，请在手机端确认登录"
        status in setOf("confirmed", "authorized", "success", "succeeded", "authenticated") -> "登录成功"
        isExpired -> "二维码已过期，请点击刷新"
        isFailed -> "登录失败，请刷新重试"
        else -> status
    }

    Dialog(
        onDismissRequest = presenter::cancelQrLogin,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x99000000))
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            LiquidGlassSheet(shape = RoundedCornerShape(26.dp), modifier = Modifier.fillMaxWidth()) {
                LoginContent(presenter, link, statusText, isPreview, isExpired)
            }
        }
    }
}

@Composable
private fun AccountAction(signedIn: Boolean, startingQr: Boolean, onStartBiliLogin: () -> Unit, onLogout: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    if (signedIn) {
        LiquidGlassPill(
            modifier = Modifier
                .defaultMinSize(minHeight = 34.dp)
                .tactilePress(scale = TactilePressScale.Pill, role = Role.Button) {
                    onLogout()
                },
        ) {
            Text(
                text = "退出",
                color = colors.fg,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    } else {
        LiquidGlassPill(
            modifier = Modifier
                .defaultMinSize(minHeight = 34.dp)
                .tactilePress(scale = TactilePressScale.Pill, enabled = !startingQr, role = Role.Button, onClick = onStartBiliLogin),
        ) {
            Row(
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(IrisIcons.Qr, null, tint = LivePlatforms.Bilibili.brandColor, modifier = Modifier.size(14.dp))
                Text(
                    text = if (startingQr) "获取中…" else "扫码登录",
                    color = colors.fg,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun LoginActions(presenter: LivePresenter, isPreview: Boolean) {
    val colors = IrisLiquidTheme.colors
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        LiquidGlassPill(
            modifier = Modifier
                .weight(1f)
                .height(42.dp)
                .tactilePress(scale = TactilePressScale.Pill, role = Role.Button) {
                    presenter.startQrLogin()
                },
        ) {
            Text(
                text = "刷新二维码",
                color = colors.fg,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.Center),
            )
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .height(42.dp)
                .clip(RoundedCornerShape(percent = 50))
                .background(LivePlatforms.Bilibili.brandColor)
                .tactilePress(scale = TactilePressScale.Pill, role = Role.Button) {
                    presenter.pollQrLogin()
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (isPreview) "确认示范登录" else "检查登录状态",
                color = Color.White,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun LoginHeader(presenter: LivePresenter) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("哔哩哔哩扫码登录", color = colors.fg, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Icon(
            imageVector = LiquidIcons.Close,
            contentDescription = "关闭",
            tint = colors.muted,
            modifier = Modifier
                .size(22.dp)
                .tactilePress(scale = TactilePressScale.Pill, role = Role.Button) {
                    presenter.cancelQrLogin()
                },
        )
    }
}

@Composable
private fun LoginContent(presenter: LivePresenter, link: String, statusText: String, isPreview: Boolean, isExpired: Boolean) {
    val colors = IrisLiquidTheme.colors
    Column(
        modifier = Modifier.fillMaxWidth().padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        LoginHeader(presenter)
        IrisQrCode(
            text = if (isPreview) "" else link,
            modifier = Modifier.size(196.dp),
            expired = isExpired,
            loading = !isPreview && link.isBlank(),
            previewLabel = if (isPreview) "示范扫码" else null,
            onRefresh = presenter::startQrLogin,
        )
        Text(statusText, color = colors.muted, fontSize = 13.5.sp)
        LoginActions(presenter, isPreview)
    }
}
