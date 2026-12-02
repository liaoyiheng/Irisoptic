package app.irisoptic.uitv

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.designsystem.IrisCinemaButton
import app.irisoptic.designsystem.IrisCinemaButtonVariant
import app.irisoptic.designsystem.IrisDarkPalette
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.TabularNums
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.player.engine.PlayerProgress
import kotlinx.coroutines.flow.StateFlow

private const val TV_OUTRO_FALLBACK_WINDOW_MS = 15_000L

@Composable
internal fun TvSkipIntroPill(
    progressFlow: StateFlow<PlayerProgress>,
    skipIntroMs: Long,
    visible: Boolean,
    modifier: Modifier,
    onSkipIntro: () -> Unit,
) {
    if (skipIntroMs <= 0L) return
    val progress by progressFlow.collectAsStateWithLifecycle()
    val inIntroWindow = progress.durationMs > skipIntroMs && progress.positionMs in 0L until skipIntroMs
    val (enter, exit) = tvSideMotion(20.dp, spring = true)
    AnimatedVisibility(visible && inIntroWindow, modifier.padding(end = 40.dp, bottom = 142.dp), enter, exit) {
        Row(
            Modifier
                .tvPlayerButton(onClick = onSkipIntro)
                .tvHudGlass()
                .padding(horizontal = 16.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.FastForward, null, tint = Color.White, modifier = Modifier.size(18.dp))
            Text(
                text = "跳过片头 · ${formatTvTime(skipIntroMs)}",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                style = TabularNums,
            )
        }
    }
}

@Composable
internal fun TvNextEpisode(
    progressFlow: StateFlow<PlayerProgress>,
    playbackEnded: Boolean,
    skipOutroMs: Long,
    onShouldSkipOutro: (Long, Long) -> Boolean,
    visible: Boolean,
    name: String,
    modifier: Modifier,
    onSelect: () -> Unit,
) {
    val progress by progressFlow.collectAsStateWithLifecycle()
    val duration = progress.durationMs
    val position = progress.positionMs
    val remaining = (duration - position).coerceAtLeast(0L)
    val inOutroWindow = playbackEnded ||
        (duration > 0L && onShouldSkipOutro(position, duration)) ||
        (duration > 0L && skipOutroMs > 0L && remaining <= skipOutroMs) ||
        (duration > TV_OUTRO_FALLBACK_WINDOW_MS && remaining <= TV_OUTRO_FALLBACK_WINDOW_MS)
    val (enter, exit) = tvSideMotion(20.dp, spring = true)
    AnimatedVisibility(visible && inOutroWindow, modifier.padding(end = 40.dp, bottom = 142.dp), enter, exit) {
        Row(
            Modifier
                .tvPlayerButton(onClick = onSelect)
                .tvHudGlass()
                .padding(horizontal = 16.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("下一集 · $name", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Icon(Icons.Rounded.SkipNext, null, tint = Color.White, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun TvPlayerBufferingIndicator(visible: Boolean, modifier: Modifier = Modifier) {
    val palette = IrisTheme.palette
    AnimatedVisibility(visible = visible, modifier = modifier, enter = fadeIn(), exit = fadeOut()) {
        Row(
            modifier = Modifier
                .tvHudGlass()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = palette.cinemaAccent,
                strokeWidth = 2.dp,
            )
            Text("正在缓冲流媒体…", color = IrisDarkPalette.tx, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
internal fun TvPlayerSwitchNoticeBanner(message: String, modifier: Modifier = Modifier) {
    val palette = IrisTheme.palette
    Row(
        modifier = modifier
            .padding(top = 84.dp, start = 32.dp, end = 32.dp)
            .irisGlass(IrisGlassVariant.PlayerDock, CircleShape)
            .border(1.dp, palette.cinemaAccent.copy(alpha = 0.55f), CircleShape)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.SwapVert, null, tint = palette.cinemaAccent, modifier = Modifier.size(18.dp))
        Text(message, color = IrisDarkPalette.tx, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun TvPlayerNoticeBanner(message: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .padding(top = 84.dp, start = 32.dp, end = 32.dp)
            .irisGlass(IrisGlassVariant.PlayerDock, shape)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        Text(
            text = message,
            color = IrisDarkPalette.tx,
            fontSize = 14.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun TvPlayerErrorCard(
    errorDetail: String,
    hasLines: Boolean,
    primaryFocus: FocusRequester,
    onSwitchLine: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = modifier
            .padding(horizontal = 48.dp)
            .width(520.dp)
            .irisGlass(IrisGlassVariant.PlayerDock, shape)
            .border(1.dp, IrisDarkPalette.err.copy(alpha = 0.50f), shape)
            .padding(horizontal = 24.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = if (hasLines) "当前线路播放失败" else "播放加载失败",
            color = IrisDarkPalette.err,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = errorDetail,
            color = IrisDarkPalette.tx2,
            fontSize = 14.sp,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (hasLines) {
                IrisCinemaButton(
                    onClick = onSwitchLine,
                    variant = IrisCinemaButtonVariant.PrimaryWhite,
                    modifier = Modifier.focusRequester(primaryFocus),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                ) {
                    Icon(Icons.Rounded.SwapVert, null, modifier = Modifier.size(18.dp))
                    Text("切换线路", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            IrisCinemaButton(
                onClick = onRetry,
                variant = if (hasLines) IrisCinemaButtonVariant.CinemaGlass else IrisCinemaButtonVariant.PrimaryWhite,
                modifier = if (!hasLines) Modifier.focusRequester(primaryFocus) else Modifier,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
            ) {
                Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                Text("重试", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
internal fun TvPlayerEmptyGuideCard(
    primaryFocus: FocusRequester,
    onPickLocalFile: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = modifier
            .padding(horizontal = 48.dp)
            .width(520.dp)
            .irisGlass(IrisGlassVariant.PlayerDock, shape)
            .padding(horizontal = 24.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = "未指定播放流地址",
            color = IrisDarkPalette.tx,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "请从片库或直播频道选择有效流媒体，或选择本机存储中的音视频文件开始播放。",
            color = IrisDarkPalette.tx2,
            fontSize = 14.sp,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IrisCinemaButton(
                onClick = onPickLocalFile,
                variant = IrisCinemaButtonVariant.PrimaryWhite,
                modifier = Modifier.focusRequester(primaryFocus),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
            ) {
                Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(18.dp))
                Text("选择本地文件", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            IrisCinemaButton(
                onClick = onBack,
                variant = IrisCinemaButtonVariant.CinemaGlass,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, modifier = Modifier.size(18.dp))
                Text("返回", fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}
