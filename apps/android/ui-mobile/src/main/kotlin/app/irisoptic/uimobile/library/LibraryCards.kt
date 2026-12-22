package app.irisoptic.uimobile.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import android.content.Context
import android.net.Uri
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.buildIrisImageRequest
import app.irisoptic.designsystem.liquid.components.controls.LiquidProgressBar
import app.irisoptic.designsystem.liquid.components.media.PosterArtFallback
import app.irisoptic.designsystem.liquid.components.media.PosterCard
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.DarkFrostedHudSurface
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.HISTORY_THUMBNAIL_DIRECTORY
import coil.compose.AsyncImage
import kotlin.math.roundToInt

/**
 * 16:9 watch history artwork with artwork fallback, play badge, progress bar,
 * site/line metadata, progress caption, and single-item remove button.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LibraryHistoryCard(
    item: LibraryHistoryItem,
    onResume: () -> Unit,
    onRemove: (() -> Unit)?,
    modifier: Modifier = Modifier,
    imageWidthDp: Int = 0,
    onReSearch: () -> Unit = {},
    onOpenPackSettings: () -> Unit = {},
) {
    val colors = IrisLiquidTheme.colors
    val siteLine = remember(item.siteName, item.lineName) {
        listOf(item.siteName, item.lineName).filter(String::isNotBlank).joinToString(" · ")
    }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (item.broken && onRemove != null) Modifier
                    else Modifier.tactilePress(scale = TactilePressScale.Card, role = Role.Button, onClick = onResume),
                ),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                HistoryThumbnailBox(item, imageWidthDp, Modifier.fillMaxSize())
                if (onRemove != null) DarkFrostedHudSurface(
                    shape = CircleShape,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(34.dp)
                        .tactilePress(scale = TactilePressScale.Icon, role = Role.Button, onClick = onRemove),
                ) {
                    Icon(LibraryTrashIcon, "移除历史记录", tint = Color.White, modifier = Modifier.align(Alignment.Center).size(16.dp))
                }
            }
            Text(
                text = item.title,
                color = colors.fg,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = item.episodeName.ifBlank { "上次观看" },
                color = colors.muted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (siteLine.isNotBlank() || item.statusText.isNotBlank()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    if (siteLine.isNotBlank()) {
                        Text(
                            text = siteLine,
                            color = colors.muted,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(colors.grouped)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    if (item.statusText.isNotBlank()) {
                        Text(
                            text = item.statusText,
                            color = colors.muted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (item.broken && onRemove != null) {
            Text("原片源已失效，观看记录已保留", color = colors.muted, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                InlineActionChip(label = "按片名重新搜源", emphasized = true, onClick = onReSearch)
                InlineActionChip(label = "片源设置", emphasized = false, onClick = onOpenPackSettings)
            }
        }
    }
}

internal fun LibraryHistoryItem.resolveHistoryArtwork(context: Context): String? {
    val file = thumbnailRef?.takeIf { it.isNotBlank() && '/' !in it && '\\' !in it }?.let { context.filesDir.resolve(HISTORY_THUMBNAIL_DIRECTORY).resolve(it) }
    return file?.takeIf { it.isFile }?.let { Uri.fromFile(it).toString() } ?: posterUrl
}

@Composable
private fun HistoryThumbnailBox(
    item: LibraryHistoryItem,
    imageWidthDp: Int,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(16.dp)
    val artwork = remember(item.thumbnailRef, item.posterUrl, context) {
        item.resolveHistoryArtwork(context)
    }
    val imageWidth = if (imageWidthDp > 0) imageWidthDp.dp else historyImageWidth()
    val widthPx = with(LocalDensity.current) { imageWidth.roundToPx() }
    val heightPx = (widthPx * 9f / 16f).roundToInt()
    var imageModel by remember(artwork, item.posterUrl) { mutableStateOf(artwork) }

    Box(
        modifier = modifier
            .clip(shape)
            .background(colors.grouped)
            .border(1.dp, colors.hairline, shape),
    ) {
        PosterArtFallback(
            seed = "${item.id}:${item.title}",
            title = item.title,
            showTitle = imageModel == null,
            modifier = Modifier.fillMaxSize(),
        )
        imageModel?.let { image ->
            val request = remember(image, context, widthPx, heightPx) {
                buildIrisImageRequest(context, image, IrisImageUsage.LandscapeCard, widthPx, targetHeightPx = heightPx)
            }
            AsyncImage(
                model = request,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                onError = { imageModel = item.posterUrl?.takeUnless { it == image } },
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.45f)
                .align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB8000000)))),
        )
        DarkFrostedHudSurface(
            shape = CircleShape,
            modifier = Modifier
                .align(Alignment.Center)
                .size(44.dp),
        ) {
            Icon(
                imageVector = LiquidIcons.Play,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(20.dp),
            )
        }
        if (item.progress > 0f) {
            LiquidProgressBar(
                progress = item.progress,
                activeColor = Color.White,
                trackColor = Color(0x4DFFFFFF),
                height = 4.dp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(),
            )
        }
    }
}

/**
 * Favorite work poster card reusing `:designsystem/liquid` [PosterCard] with top-right
 * cancel-favorite orb.
 */
@Composable
internal fun LibraryWorkCard(
    item: LibraryWorkItem,
    onOpen: () -> Unit,
    onRemoveFavorite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cardModel = remember(item) { item.toPosterCardModel() }
    Box(modifier = modifier) {
        PosterCard(
            item = cardModel,
            onClick = onOpen,
            modifier = Modifier.fillMaxWidth(),
        )
        DarkFrostedHudSurface(
            shape = CircleShape,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .size(30.dp)
                .tactilePress(scale = TactilePressScale.Icon, role = Role.Button, onClick = onRemoveFavorite),
        ) {
            Icon(
                imageVector = LiquidIcons.Check,
                contentDescription = "取消作品收藏",
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(15.dp),
            )
        }
    }
}

/**
 * Liquid row for a saved source version with cover, site/remarks, broken-source recovery actions,
 * and cancel-favorite button.
 */
@Composable
internal fun LibrarySourceRow(
    item: LibrarySourceItem,
    onOpenVersion: () -> Unit,
    onReSearch: () -> Unit,
    onOpenPackSettings: () -> Unit,
    onRemoveFavorite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val rowShape = RoundedCornerShape(20.dp)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(colors.grouped, rowShape)
            .border(1.dp, colors.hairline, rowShape)
            .then(
                if (item.broken) Modifier
                else Modifier.tactilePress(scale = TactilePressScale.Card, role = Role.Button, onClick = onOpenVersion),
            )
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            SourceArtwork(item)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = item.title,
                    color = colors.fg,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOf(item.siteName, item.remarks.ifBlank { item.packName })
                    .filter(String::isNotBlank)
                    .joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        color = colors.muted,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (item.broken) {
                    Text(
                        text = "原版本暂不可用",
                        color = Color(0xFFFF9F0A),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            if (!item.broken) {
                Icon(LiquidIcons.ChevronRight, null, tint = colors.muted, modifier = Modifier.size(16.dp))
            }
            RemoveCollectionButton("取消片源收藏", onRemoveFavorite)
        }
        if (item.broken) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                InlineActionChip(label = "重新搜源", emphasized = true, onClick = onReSearch)
                InlineActionChip(label = "片源设置", emphasized = false, onClick = onOpenPackSettings)
            }
        }
    }
}

@Composable
private fun InlineActionChip(
    label: String,
    emphasized: Boolean,
    onClick: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(percent = 50)
    val bg = if (emphasized) colors.accentSoft else colors.ctrlBg
    val fg = if (emphasized) colors.accent else colors.fg
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bg, shape)
            .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun SourceArtwork(item: LibrarySourceItem) {
    val colors = IrisLiquidTheme.colors
    val context = LocalContext.current
    val density = LocalDensity.current
    val widthPx = with(density) { 52.dp.roundToPx() }
    val heightPx = with(density) { 72.dp.roundToPx() }
    var imageFailed by remember(item.posterUrl) { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(width = 52.dp, height = 72.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.grouped)
            .border(1.dp, colors.hairline, RoundedCornerShape(8.dp)),
    ) {
        PosterArtFallback(
            seed = "${item.id}:${item.title}",
            title = item.title,
            showTitle = item.posterUrl.isNullOrBlank() || imageFailed,
            modifier = Modifier.fillMaxSize(),
        )
        if (!item.posterUrl.isNullOrBlank() && !imageFailed) {
            val request = remember(item.posterUrl, context, widthPx, heightPx) {
                buildIrisImageRequest(
                    context = context,
                    url = item.posterUrl,
                    usage = IrisImageUsage.SmallThumb,
                    targetWidthPx = widthPx,
                    targetHeightPx = heightPx,
                )
            }
            AsyncImage(
                model = request,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                onError = { imageFailed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
internal fun RemoveCollectionButton(contentDescription: String, onClick: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(colors.ctrlBg, CircleShape)
            .border(1.dp, colors.ctrlBorder, CircleShape)
            .tactilePress(scale = TactilePressScale.Icon, role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(LiquidIcons.Close, contentDescription = null, tint = colors.muted, modifier = Modifier.size(14.dp))
    }
}
