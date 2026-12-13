package app.irisoptic.uitv

import android.view.KeyEvent as NativeKey
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*
import app.irisoptic.player.engine.PlaybackPhase
import kotlinx.coroutines.delay

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun TvCastTakeover(model: IrisAppViewModel, onExit: () -> Unit) {
    val cast by model.cast.state.collectAsStateWithLifecycle()
    val playback by model.playback.state.collectAsStateWithLifecycle()
    val engine = playback.engine
    val playing = engine.hasConfirmedFirstFrame && playback.error == null && engine.isPlaying
    val phaseLabel = if (playback.error != null) "播放失败" else when (engine.phase) {
        PlaybackPhase.FAILED -> "播放失败"
        PlaybackPhase.IDLE, PlaybackPhase.CONNECTING, PlaybackPhase.WAITING_FIRST_FRAME -> "正在连接并准备画面…"
        PlaybackPhase.BUFFERING -> "缓冲中"
        PlaybackPhase.PAUSED -> "已暂停"
        PlaybackPhase.PLAYING -> "播放中"
        PlaybackPhase.ENDED -> "播放已结束"
    }
    IrisTheme(darkTheme = true, realm = IrisTheme.realm, reducedMotion = IrisTheme.reducedMotion) {
        val focus = rememberTvFocusTrap("receiver", "cast-stop-recv")
        LaunchedEffect(playback.scene, playback.engine.phase, playback.engine.hasConfirmedFirstFrame) {
            if (playback.scene == PlaybackScene.RECEIVER) model.cast.publishReceiverFeedback()
        }
        BackHandler(onBack = onExit)
        CompositionLocalProvider(LocalTvFocus provides focus, LocalContentColor provides Color.White) {
            Box(
                Modifier.fillMaxSize()
                    .background(if (playing) Color.Transparent else Color.Black.copy(alpha = 0.45f))
                    .focusProperties { exit = { FocusRequester.Cancel } }
                    .focusGroup()
                    .onPreviewKeyEvent { event ->
                        val native = event.nativeKeyEvent
                        if (native.action != NativeKey.ACTION_DOWN) return@onPreviewKeyEvent false
                        val exitKey = native.keyCode in setOf(
                            NativeKey.KEYCODE_BACK,
                            NativeKey.KEYCODE_ESCAPE,
                            NativeKey.KEYCODE_DPAD_CENTER,
                            NativeKey.KEYCODE_ENTER,
                            NativeKey.KEYCODE_NUMPAD_ENTER,
                        )
                        if (exitKey) {
                            onExit()
                            true
                        } else false
                    },
                contentAlignment = if (playing) Alignment.BottomCenter else Alignment.Center,
            ) {
                Row(
                    Modifier.padding(24.dp).widthIn(max = 760.dp).fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.68f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            playback.target.tvName().ifBlank { "局域网投屏媒体" },
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val sender = cast.senderName.ifBlank { "局域网设备" }
                        val elapsed = tvTime(engine.positionMs)
                        val progress = if (engine.durationMs > 0) "$elapsed / ${tvTime(engine.durationMs)}" else elapsed
                        Text("$sender · $phaseLabel · $progress", color = Color.White.copy(alpha = 0.82f), fontSize = 15.sp)
                    }
                    TvAction("停止接收", id = "cast-stop-recv", selected = true, onClick = onExit)
                }
            }
        }
    }
}

@Composable
internal fun TvLiveChatPanel(live: LiveState, playback: PlaybackState, modifier: Modifier) {
    LiquidGlassSurface(modifier, shape = RoundedCornerShape(26.dp), tier = LiquidGlassTier.SLAB, forceDark = true) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 18.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(Color(0xFFF04A36), CircleShape))
                    Text("实时互动弹幕", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    if (live.connecting) "连接中…" else "已连入 WebSocket",
                    color = Color.White.copy(alpha = 0.56f),
                    fontSize = 12.sp,
                )
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                reverseLayout = true,
            ) {
                itemsIndexed(
                    live.danmaku.asReversed(),
                    key = { index, item -> "${live.room?.roomKey()}:$index:${item.text("text")}" },
                ) { _, item ->
                    val badge = item.text("badge")
                    val user = item.text("sender", item.text("user", item.text("author")))
                    Row(
                        Modifier.fillMaxWidth().background(Color.White.copy(alpha = 0.05f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (badge.isNotBlank()) {
                            Text(
                                badge,
                                color = Color(0xFFFF9485),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.background(Color(0xFFF04A36).copy(alpha = 0.28f), RoundedCornerShape(5.dp))
                                    .padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                        if (user.isNotBlank()) {
                            Text("$user:", color = Color.White.copy(alpha = 0.68f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Text(item.text("text"), color = Color.White.copy(alpha = 0.88f), fontSize = 13.sp)
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
            Row(
                Modifier.fillMaxWidth().padding(top = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val blocked = playback.target.text("danmakuBlockKeywords").ifBlank { "无" }
                Text("屏蔽词：$blocked", color = Color.White.copy(alpha = 0.56f), fontSize = 12.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text("TV 纯净观看模式", color = Color.White.copy(alpha = 0.56f), fontSize = 12.sp)
            }
        }
    }
}

@Composable
internal fun TvSurfBanner(ui: TvPlayerUiState, iptv: IptvState, modifier: Modifier) {
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(ui.surf) {
        if (ui.surf > 0) {
            show = true
            delay(3400)
            show = false
        }
    }
    if (!show || ui.digits.isNotBlank()) return
    val channel = iptv.currentChannel()
    val rawNumber = channel?.value?.text("number").orEmpty()
    val paddedNumber = rawNumber.toIntOrNull()?.let { "%02d".format(it) } ?: rawNumber
    val title = listOfNotNull(paddedNumber.ifBlank { null }, channel?.value?.tvName() ?: "正在换台").joinToString(" · ")
    val sourceLine = listOfNotNull(
        iptv.selection?.text("sourceName")?.ifBlank { null },
        iptv.selection?.text("lineName")?.ifBlank { null },
    ).joinToString(" · ")
    val epgNow = iptv.epg.child("current").takeIf { it.isNotEmpty() }?.tvName()
    val epgNext = iptv.epg.child("next").takeIf { it.isNotEmpty() }?.tvName()

    LiquidGlassSurface(modifier, shape = RoundedCornerShape(22.dp), tier = LiquidGlassTier.SLAB, forceDark = true) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (sourceLine.isNotBlank()) Text(sourceLine, color = Color.White.copy(alpha = 0.72f), fontSize = 15.sp, maxLines = 1)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    epgNow?.let { "正在播出：$it" } ?: "暂无节目单",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
                if (epgNext != null) {
                    Text("下档：$epgNext", color = Color.White.copy(alpha = 0.78f), fontSize = 14.sp, maxLines = 1)
                }
                Text("▲▼ 换台 · 0-9 直选 · 确认 指南", color = Color.White.copy(alpha = 0.68f), fontSize = 13.sp)
            }
        }
    }
}

@Composable
internal fun TvGlobalToast(model: IrisAppViewModel, modifier: Modifier) {
    val toast by model.container.toast.collectAsStateWithLifecycle()
    toast?.let { item ->
        val tokens = IrisTheme.tokens
        val status = IrisStatusTone.entries.firstOrNull { it.name.equals(item.tone, ignoreCase = true) } ?: IrisStatusTone.Info
        val (ink, tint) = when (status) {
            IrisStatusTone.Error -> tokens.error to tokens.errorBg
            IrisStatusTone.Warning -> tokens.warning to tokens.warningBg
            IrisStatusTone.Success -> tokens.success to tokens.successBg
            IrisStatusTone.Info -> tokens.info to tokens.infoBg
        }
        LiquidGlassSurface(modifier, CircleShape, LiquidGlassTier.FROSTED_NAV, accentTint = tint) {
            Row(
                Modifier.padding(start = 18.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(item.message, color = ink, style = MaterialTheme.typography.bodyMedium)
                val action = item.onAction
                val label = item.actionLabel
                if (label != null && action != null) {
                    TvAction("$label (U)", id = "toast-undo") {
                        model.container.dismissToast()
                        action()
                    }
                }
            }
        }
    }
}
