package app.irisoptic.uitv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.*

@Composable
internal fun TvImageLightbox(
    images: List<String>,
    initial: Int,
    label: String,
    dismiss: () -> Unit,
    trailers: Set<Int> = emptySet(),
    onFindSource: (() -> Unit)? = null,
) {
    if (images.isEmpty()) return
    var index by remember(images, initial) { mutableIntStateOf(initial.coerceIn(images.indices)) }
    val defaultFocus = when {
        images.size > 1 -> "lightbox-next"
        onFindSource != null -> "lightbox-search"
        else -> "lightbox-close"
    }
    val scope = rememberTvFocusTrap("lightbox", defaultFocus)
    val engine = LocalTvFocusEngine.current

    TvOverlayLayer(visible = true, overPlayer = false, onDismiss = dismiss) {
        val direction = if (engine == null) Modifier else tvDirectionalInput(scope, engine)
        val tokens = IrisTheme.tokens
        val accent = tokens.accentFor(IrisTheme.realm)
        val isTrailer = index in trailers

        CompositionLocalProvider(LocalTvFocus provides scope) {
            val closeHandle = rememberTvFocusHandle("lightbox-close")
            val prevHandle = rememberTvFocusHandle("lightbox-previous")
            val nextHandle = rememberTvFocusHandle("lightbox-next")
            val searchHandle = rememberTvFocusHandle("lightbox-search")
            Box(Modifier.fillMaxSize().then(direction), contentAlignment = Alignment.Center) {
                LiquidGlassSurface(
                    Modifier.widthIn(max = 920.dp).fillMaxWidth(0.88f),
                    RoundedCornerShape(28.dp),
                    LiquidGlassTier.SLAB,
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(end = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    "${if (isTrailer) "▶ 官方先导预告片预览" else "官方高清剧照"} · ${index + 1} / ${images.size}",
                                    color = accent.fg,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 1.sp,
                                )
                                Text(
                                    label,
                                    color = tokens.textPrimary,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            LiquidGlassButton("返回", dismiss, closeHandle.modifier, compact = true)
                        }

                        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                            IrisMediaPoster(
                                model = irisUpgradeTmdbImageUrl(images[index]),
                                contentDescription = if (images.size > 1) "$label ${index + 1}" else label,
                                modifier = Modifier.matchParentSize(),
                                aspectRatio = 16f / 9f,
                                cornerRadius = 18.dp,
                                fallbackTitle = label,
                                highRes = true,
                            )
                            if (isTrailer) {
                                Box(
                                    Modifier.align(Alignment.TopStart).padding(12.dp)
                                        .clip(CircleShape).background(accent.solid)
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        "▶ 先导预告帧",
                                        color = tokens.accentInverseInk,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }

                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (images.size > 1) {
                                    LiquidGlassButton(
                                        "上一张",
                                        { index = (index + images.size - 1) % images.size },
                                        prevHandle.modifier,
                                        leadingIcon = { Icon(IrisIcons.Prev, null, Modifier.size(15.dp)) },
                                        compact = true,
                                    )
                                    LiquidGlassButton(
                                        "下一张",
                                        { index = (index + 1) % images.size },
                                        nextHandle.modifier,
                                        leadingIcon = { Icon(IrisIcons.Next, null, Modifier.size(15.dp)) },
                                        compact = true,
                                    )
                                }
                            }
                            if (onFindSource != null) {
                                LiquidGlassButton(
                                    "全站搜索正片片源",
                                    { dismiss(); onFindSource() },
                                    searchHandle.modifier,
                                    style = LiquidGlassButtonStyle.Primary,
                                    leadingIcon = { Icon(IrisIcons.Search, null, Modifier.size(15.dp)) },
                                    compact = true,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
