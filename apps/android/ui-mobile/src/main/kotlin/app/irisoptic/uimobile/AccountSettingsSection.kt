package app.irisoptic.uimobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.IrisStatusCard
import app.irisoptic.designsystem.IrisTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class MobileAccountStatus(val label: String) {
    LoggedOut("未登录"),
    Valid("有效"),
    Checking("检查中"),
    Unverified("待确认"),
    Expired("已失效"),
}

data class MobileAccountEntry(
    val platformId: String,
    val platformName: String,
    val category: String,
    val accountName: String,
    val status: MobileAccountStatus,
    val lastChecked: String,
)

private fun defaultMobileAccounts(): List<MobileAccountEntry> = listOf(
    MobileAccountEntry(
        platformId = "aliyun_drive",
        platformName = "阿里云盘",
        category = "网盘",
        accountName = "iris_cloud_01",
        status = MobileAccountStatus.Valid,
        lastChecked = "刚刚",
    ),
    MobileAccountEntry(
        platformId = "quark_drive",
        platformName = "夸克网盘",
        category = "网盘",
        accountName = "quark_media",
        status = MobileAccountStatus.Unverified,
        lastChecked = "10 分钟前",
    ),
    MobileAccountEntry(
        platformId = "bilibili_vod",
        platformName = "哔哩哔哩影视",
        category = "影视平台",
        accountName = "bili_tv_user",
        status = MobileAccountStatus.Expired,
        lastChecked = "2 小时前",
    ),
    MobileAccountEntry(
        platformId = "drive_115",
        platformName = "115 网盘",
        category = "网盘",
        accountName = "未绑定",
        status = MobileAccountStatus.LoggedOut,
        lastChecked = "未检查",
    ),
)

@Composable
private fun MobileAccountStatus.badgeColor(): Color {
    val palette = IrisTheme.palette
    return when (this) {
        MobileAccountStatus.Valid -> palette.ok
        MobileAccountStatus.Checking -> palette.info
        MobileAccountStatus.Unverified -> palette.warn
        MobileAccountStatus.Expired -> palette.err
        MobileAccountStatus.LoggedOut -> palette.tx3
    }
}

private fun MobileAccountStatus.guidanceText(): String = when (this) {
    MobileAccountStatus.Valid ->
        "凭据已安全保存至本机加密存储，会话状态正常。"
    MobileAccountStatus.Checking ->
        "正在联网校验当前会话状态，请稍候…"
    MobileAccountStatus.Unverified ->
        "当前因断网、超时或限流暂无法确认，本地凭据已保留，无需重新扫码，可稍后点击「立即检查」。"
    MobileAccountStatus.Expired ->
        "授权已失效或被远端撤销，请点击「重新登录」重新扫码授权。"
    MobileAccountStatus.LoggedOut ->
        "尚未绑定账号，可按需点击「扫码登录」完成授权。"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountSettingsSection(modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var accounts by remember { mutableStateOf(defaultMobileAccounts()) }
    var qrTarget by remember { mutableStateOf<MobileAccountEntry?>(null) }

    IrisStatusCard(
        title = "账号与授权",
        modifier = modifier,
    ) {
        Text(
            text = "管理网盘与影视平台会话；断网或限流仅标记为「待确认」，无需重新扫码。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MobileAccountStatus.entries.forEach { status ->
                val color = status.badgeColor()
                Text(
                    text = "● ${status.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = color,
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        accounts.forEach { entry ->
            MobileAccountRowCard(
                entry = entry,
                onCheckNow = {
                    if (entry.status == MobileAccountStatus.LoggedOut ||
                        entry.status == MobileAccountStatus.Checking
                    ) {
                        return@MobileAccountRowCard
                    }
                    val previousStatus = entry.status
                    accounts = accounts.map { item ->
                        if (item.platformId == entry.platformId) {
                            item.copy(status = MobileAccountStatus.Checking)
                        } else {
                            item
                        }
                    }
                    scope.launch {
                        delay(500L)
                        val resolved = if (previousStatus == MobileAccountStatus.Expired) {
                            MobileAccountStatus.Expired
                        } else {
                            MobileAccountStatus.Valid
                        }
                        accounts = accounts.map { item ->
                            if (item.platformId == entry.platformId) {
                                item.copy(status = resolved, lastChecked = "刚刚")
                            } else {
                                item
                            }
                        }
                    }
                },
                onRelogin = { qrTarget = entry },
                onSignOut = {
                    accounts = accounts.map { item ->
                        if (item.platformId == entry.platformId) {
                            item.copy(
                                accountName = "未绑定",
                                status = MobileAccountStatus.LoggedOut,
                                lastChecked = "未检查",
                            )
                        } else {
                            item
                        }
                    }
                },
            )
        }
    }

    qrTarget?.let { target ->
        MobileQrLoginDialog(
            platformName = target.platformName,
            onDismiss = { qrTarget = null },
            onCompleteMockScan = {
                accounts = accounts.map { item ->
                    if (item.platformId == target.platformId) {
                        val resolvedName = if (item.accountName == "未绑定") {
                            "iris_mobile_user"
                        } else {
                            item.accountName
                        }
                        item.copy(
                            accountName = resolvedName,
                            status = MobileAccountStatus.Valid,
                            lastChecked = "刚刚",
                        )
                    } else {
                        item
                    }
                }
                qrTarget = null
            },
        )
    }
}

@Composable
private fun MobileAccountRowCard(
    entry: MobileAccountEntry,
    onCheckNow: () -> Unit,
    onRelogin: () -> Unit,
    onSignOut: () -> Unit,
) {
    val palette = IrisTheme.palette
    val badgeColor = entry.status.badgeColor()
    val borderColor = if (entry.status == MobileAccountStatus.Expired) palette.err else palette.line2

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = palette.bgElev2,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${entry.platformName} · ${entry.category}",
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.tx,
                    )
                    Text(
                        text = "账号：${entry.accountName}  |  上次检查：${entry.lastChecked}",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.tx2,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = badgeColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, badgeColor),
                ) {
                    Text(
                        text = entry.status.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = badgeColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            Text(
                text = entry.status.guidanceText(),
                style = MaterialTheme.typography.bodySmall,
                color = when (entry.status) {
                    MobileAccountStatus.Unverified -> palette.warn
                    MobileAccountStatus.Expired -> palette.err
                    else -> palette.tx2
                },
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onCheckNow,
                    enabled = entry.status != MobileAccountStatus.LoggedOut &&
                        entry.status != MobileAccountStatus.Checking,
                ) {
                    Text(if (entry.status == MobileAccountStatus.Checking) "检查中…" else "立即检查")
                }
                Button(onClick = onRelogin) {
                    Text(if (entry.status == MobileAccountStatus.LoggedOut) "扫码登录" else "重新登录")
                }
                TextButton(
                    onClick = onSignOut,
                    enabled = entry.status != MobileAccountStatus.LoggedOut,
                ) {
                    Text("退出")
                }
            }
        }
    }
}

@Composable
private fun MobileQrLoginDialog(
    platformName: String,
    onDismiss: () -> Unit,
    onCompleteMockScan: () -> Unit,
) {
    val palette = IrisTheme.palette
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$platformName · 按需扫码授权") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "请使用「$platformName」官方 App 扫描二维码完成授权，凭据仅加密存储在本地设备。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.tx2,
                )
                Box(
                    modifier = Modifier
                        .size(160.dp)
                        .background(palette.bgElev2, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "QR",
                            style = MaterialTheme.typography.headlineMedium,
                            color = palette.accent,
                        )
                        Text(
                            text = "扫码弹窗骨架",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.tx2,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onCompleteMockScan) {
                Text("完成扫码（骨架）")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}
