package app.irisoptic.uitv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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

enum class TvAccountStatus(val label: String) {
    LoggedOut("未登录"),
    Valid("有效"),
    Checking("检查中"),
    Unverified("待确认"),
    Expired("已失效"),
}

data class TvAccountEntry(
    val platformId: String,
    val platformName: String,
    val category: String,
    val accountName: String,
    val status: TvAccountStatus,
    val lastChecked: String,
)

private fun defaultTvAccounts(): List<TvAccountEntry> = listOf(
    TvAccountEntry(
        platformId = "aliyun_drive",
        platformName = "阿里云盘",
        category = "网盘",
        accountName = "iris_tv_01",
        status = TvAccountStatus.Valid,
        lastChecked = "刚刚",
    ),
    TvAccountEntry(
        platformId = "quark_drive",
        platformName = "夸克网盘",
        category = "网盘",
        accountName = "quark_livingroom",
        status = TvAccountStatus.Unverified,
        lastChecked = "10 分钟前",
    ),
    TvAccountEntry(
        platformId = "bilibili_vod",
        platformName = "哔哩哔哩影视",
        category = "影视平台",
        accountName = "bili_tv_user",
        status = TvAccountStatus.Expired,
        lastChecked = "2 小时前",
    ),
    TvAccountEntry(
        platformId = "drive_115",
        platformName = "115 网盘",
        category = "网盘",
        accountName = "未绑定",
        status = TvAccountStatus.LoggedOut,
        lastChecked = "未检查",
    ),
)

@Composable
private fun TvAccountStatus.badgeColor(): Color {
    val palette = IrisTheme.palette
    return when (this) {
        TvAccountStatus.Valid -> palette.ok
        TvAccountStatus.Checking -> palette.info
        TvAccountStatus.Unverified -> palette.warn
        TvAccountStatus.Expired -> palette.err
        TvAccountStatus.LoggedOut -> palette.tx3
    }
}

private fun TvAccountStatus.guidanceText(): String = when (this) {
    TvAccountStatus.Valid ->
        "凭据已安全保存至本机加密存储，可直接使用遥控器播放对应内容。"
    TvAccountStatus.Checking ->
        "正在联网校验当前会话状态，请稍候…"
    TvAccountStatus.Unverified ->
        "因断网、超时或接口限流暂无法确认，本地凭据已保留，无需重新扫码，可按「立即检查」重试。"
    TvAccountStatus.Expired ->
        "授权令牌已失效，请使用遥控器选择「重新登录」并手机扫码重新授权。"
    TvAccountStatus.LoggedOut ->
        "尚未绑定账号，按需选择「扫码登录」通过手机扫码授权。"
}

@Composable
fun TvAccountSettingsSection(modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var accounts by remember { mutableStateOf(defaultTvAccounts()) }
    var qrTarget by remember { mutableStateOf<TvAccountEntry?>(null) }

    IrisStatusCard(
        title = "账号与授权",
        modifier = modifier,
    ) {
        Text(
            text = "管理大屏网盘与影视平台会话；断网或限流状态显示为「待确认」，无需重新扫码。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TvAccountStatus.entries.forEach { status ->
                Text(
                    text = "● ${status.label}",
                    style = MaterialTheme.typography.labelMedium,
                    color = status.badgeColor(),
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        accounts.forEach { entry ->
            TvAccountRowCard(
                entry = entry,
                onCheckNow = {
                    if (entry.status == TvAccountStatus.LoggedOut ||
                        entry.status == TvAccountStatus.Checking
                    ) {
                        return@TvAccountRowCard
                    }
                    val previousStatus = entry.status
                    accounts = accounts.map { item ->
                        if (item.platformId == entry.platformId) {
                            item.copy(status = TvAccountStatus.Checking)
                        } else {
                            item
                        }
                    }
                    scope.launch {
                        delay(500L)
                        val resolved = if (previousStatus == TvAccountStatus.Expired) {
                            TvAccountStatus.Expired
                        } else {
                            TvAccountStatus.Valid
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
                                status = TvAccountStatus.LoggedOut,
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
        TvQrLoginDialog(
            platformName = target.platformName,
            onDismiss = { qrTarget = null },
            onCompleteMockScan = {
                accounts = accounts.map { item ->
                    if (item.platformId == target.platformId) {
                        val resolvedName = if (item.accountName == "未绑定") {
                            "iris_tv_user"
                        } else {
                            item.accountName
                        }
                        item.copy(
                            accountName = resolvedName,
                            status = TvAccountStatus.Valid,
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
private fun TvAccountRowCard(
    entry: TvAccountEntry,
    onCheckNow: () -> Unit,
    onRelogin: () -> Unit,
    onSignOut: () -> Unit,
) {
    val palette = IrisTheme.palette
    val badgeColor = entry.status.badgeColor()
    val borderColor = if (entry.status == TvAccountStatus.Expired) palette.err else palette.line2

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = palette.bgElev2,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${entry.platformName} · ${entry.category}",
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.tx,
                    )
                    Text(
                        text = "账号：${entry.accountName}  |  上次检查：${entry.lastChecked}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.tx2,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = badgeColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, badgeColor),
                ) {
                    Text(
                        text = entry.status.label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = badgeColor,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }

            Text(
                text = entry.status.guidanceText(),
                style = MaterialTheme.typography.bodyMedium,
                color = when (entry.status) {
                    TvAccountStatus.Unverified -> palette.warn
                    TvAccountStatus.Expired -> palette.err
                    else -> palette.tx2
                },
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onCheckNow,
                    enabled = entry.status != TvAccountStatus.LoggedOut &&
                        entry.status != TvAccountStatus.Checking,
                ) {
                    Text(if (entry.status == TvAccountStatus.Checking) "检查中…" else "立即检查")
                }
                Button(onClick = onRelogin) {
                    Text(if (entry.status == TvAccountStatus.LoggedOut) "扫码登录" else "重新登录")
                }
                TextButton(
                    onClick = onSignOut,
                    enabled = entry.status != TvAccountStatus.LoggedOut,
                ) {
                    Text("退出")
                }
            }
        }
    }
}

@Composable
private fun TvQrLoginDialog(
    platformName: String,
    onDismiss: () -> Unit,
    onCompleteMockScan: () -> Unit,
) {
    val palette = IrisTheme.palette
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$platformName · TV 扫码授权") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = "请使用手机打开「$platformName」扫描大屏二维码完成按需授权，凭据仅写入本机加密存储。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.tx2,
                )
                Box(
                    modifier = Modifier
                        .size(200.dp)
                        .background(palette.bgElev2, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "QR",
                            style = MaterialTheme.typography.headlineLarge,
                            color = palette.accent,
                        )
                        Text(
                            text = "TV 扫码弹窗骨架",
                            style = MaterialTheme.typography.labelMedium,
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
