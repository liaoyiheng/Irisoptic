package app.irisoptic.uimobile.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.DarkFrostedHudSurface
import app.irisoptic.designsystem.liquid.optics.LiquidGlassSurface
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import coil.compose.AsyncImage
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable
internal fun StillLightboxDialog(
    stills: List<DetailStillItem>,
    initialIndex: Int,
    workTitle: String,
    onDismiss: () -> Unit,
    onSearchMain: () -> Unit,
) {
    if (stills.isEmpty()) return
    val pagerState = rememberPagerState(initialPage = initialIndex.coerceIn(0, stills.lastIndex), pageCount = { stills.size })
    val scope = rememberCoroutineScope()
    val dismissThresholdPx = with(LocalDensity.current) { 65.dp.toPx() }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val urls = remember(stills) { stills.map { it.imageUrl } }
    LightboxPrefetchEffect(urls, pagerState.currentPage, radius = 2)
    fun moveBy(delta: Int) {
        scope.launch { pagerState.animateScrollToPage((pagerState.currentPage + delta + stills.size) % stills.size) }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val current = stills[pagerState.currentPage.coerceIn(0, stills.lastIndex)]
        LiquidGlassSurface(
            adaptiveDarkOnLight = true,
            shape = RoundedCornerShape(23.dp),
            modifier = Modifier.widthIn(max = 860.dp).width(IrisLiquidTheme.metrics.viewportWidthDp * 0.9f)
                .fillMaxHeight(0.82f).clip(RoundedCornerShape(23.dp))
                .background(Color.Black.copy(alpha = 0.78f))
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = {
                            if (dragOffsetY > dismissThresholdPx) onDismiss()
                            dragOffsetY = 0f
                        },
                        onDragCancel = { dragOffsetY = 0f },
                        onVerticalDrag = { _, dragAmount -> dragOffsetY = (dragOffsetY + dragAmount).coerceAtLeast(0f) },
                    )
                },
        ) {
            Box(Modifier.fillMaxSize()) {
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 1,
                    key = { stills[it].id },
                    modifier = Modifier.fillMaxSize().offset { IntOffset(0, dragOffsetY.roundToInt()) },
                ) { page ->
                    StillPage(stills[page], workTitle)
                }
                StillHeader(workTitle = workTitle, onDismiss = onDismiss)
                StillFooter(
                    item = current,
                    page = pagerState.currentPage + 1,
                    count = stills.size,
                    move = ::moveBy,
                    search = {
                        onDismiss()
                        onSearchMain()
                    },
                )
            }
        }
    }
}

@Composable
private fun StillPage(item: DetailStillItem, workTitle: String) {
    val request = rememberLightboxRequest(item.imageUrl, IrisImageUsage.StillCard, 780)
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AsyncImage(
            model = request,
            contentDescription = item.caption.ifBlank { workTitle },
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun BoxScope.StillHeader(workTitle: String, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = workTitle.ifBlank { "剧照预览" },
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        DarkFrostedHudSurface(
            shape = CircleShape,
            modifier = Modifier
                .size(40.dp)
                .tactilePress(scale = TactilePressScale.Icon, role = Role.Button, onClick = onDismiss),
        ) {
            Icon(LiquidIcons.Close, "关闭预览", tint = Color.White, modifier = Modifier.align(Alignment.Center).size(18.dp))
        }
    }
}

@Composable
private fun BoxScope.StillFooter(
    item: DetailStillItem,
    page: Int,
    count: Int,
    move: (Int) -> Unit,
    search: () -> Unit,
) {
    val canMove = count > 1
    Column(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (item.isTrailer) TrailerSource(item.externalUrl)
        if (item.caption.isNotBlank()) {
            Text(item.caption, color = Color.White, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.align(Alignment.Center),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                LightboxArrowCircle(LiquidIcons.Back, "上一张", canMove) { move(-1) }
                Text(
                    text = "$page / $count",
                    color = Color.White.copy(alpha = 0.84f),
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                LightboxArrowCircle(LiquidIcons.ChevronRight, "下一张", canMove) { move(1) }
            }
            LightboxStepPill("搜正片", true, search, Modifier.align(Alignment.CenterEnd))
        }
    }
}

@Composable
private fun LightboxArrowCircle(icon: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .alpha(if (enabled) 1f else 0.34f)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.14f), CircleShape)
            .border(1.dp, Color.White.copy(alpha = 0.20f), CircleShape)
            .tactilePress(scale = TactilePressScale.Icon, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = Color.White, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun LightboxStepPill(label: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    DarkFrostedHudSurface(
        modifier = modifier
            .defaultMinSize(minHeight = 36.dp)
            .tactilePress(scale = TactilePressScale.Pill, enabled = enabled, role = Role.Button, onClick = onClick),
    ) {
        Text(
            text = label,
            color = if (enabled) Color.White else Color.White.copy(alpha = 0.42f),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}
