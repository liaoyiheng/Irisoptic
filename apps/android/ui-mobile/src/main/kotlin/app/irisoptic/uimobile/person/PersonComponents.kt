package app.irisoptic.uimobile.person

import app.irisoptic.uimobile.detail.DetailGroup
import app.irisoptic.uimobile.detail.FactGrid
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.buildIrisImageRequest
import app.irisoptic.designsystem.liquid.components.media.PosterArtFallback
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.irisSharedElement
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import coil.compose.AsyncImage

private const val BIO_COLLAPSE_CHAR_THRESHOLD = 96

@Composable
internal fun PersonHeroSection(
    detail: PersonDetailUi,
    sharedKey: String,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current

    val wide = personColumns(metrics.viewportWidthDp.value.toInt()) == 2
    val hero = modifier
        .fillMaxWidth()
        .drawBehind {
            val radius = maxOf(size.width, size.height).coerceAtLeast(1f)
            drawRect(
                Brush.radialGradient(
                    0f to colors.grouped,
                    0.74f to colors.bg,
                    center = Offset(size.width * 0.5f, 0f),
                    radius = radius,
                ),
            )
        }
        .padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin, top = 18.dp, bottom = 26.dp)
    if (wide) {
        Row(hero, horizontalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) {
            PersonAvatarBadge(detail.name, detail.avatarUrl, sharedKey)
            PersonIdentity(detail, false, Modifier.widthIn(max = 576.dp))
        }
    } else {
        Column(hero, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            PersonAvatarBadge(detail.name, detail.avatarUrl, sharedKey)
            PersonIdentity(detail, true, Modifier.fillMaxWidth())
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PersonIdentity(detail: PersonDetailUi, centered: Boolean, modifier: Modifier) {
    val colors = IrisLiquidTheme.colors
    val uriHandler = LocalUriHandler.current
    val align = if (centered) TextAlign.Center else TextAlign.Start
    val titleSize = (IrisLiquidTheme.metrics.viewportWidthDp.value * 0.06f).coerceIn(32f, 76f)
    Column(
        modifier = modifier,
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PersonChipBadge(text = detail.identityBadge, accent = true)
            PersonChipBadge(text = detail.sourceBadge, accent = false)
        }
        Text(
            text = detail.name,
            color = colors.fg,
            fontSize = titleSize.sp,
            textAlign = align,
            fontWeight = FontWeight.Bold,
            lineHeight = (titleSize * 1.06f).sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!detail.originalName.isNullOrBlank()) {
            Text(
                text = detail.originalName,
                color = colors.muted,
                fontSize = 13.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!detail.metaLine.isNullOrBlank()) {
            Text(
                text = detail.metaLine,
                textAlign = align,
                color = colors.muted,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (detail.externalLinks.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, if (centered) Alignment.CenterHorizontally else Alignment.Start),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                detail.externalLinks.forEach { link ->
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(CircleShape)
                            .background(colors.ctrlBg, CircleShape)
                            .border(1.dp, colors.ctrlBorder, CircleShape)
                            .tactilePress(scale = TactilePressScale.Pill, role = Role.Button) {
                                runCatching { uriHandler.openUri(link.url) }
                            }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(LiquidIcons.ExternalLink, contentDescription = null, modifier = Modifier.size(14.dp), tint = colors.accent)
                        Text(link.label, color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonAvatarBadge(
    name: String,
    avatarUrl: String?,
    sharedKey: String,
) {
    val colors = IrisLiquidTheme.colors
    val context = LocalContext.current
    val fallbackBg = remember(name) { personAvatarColor(name) }
    var imageFailed by remember(avatarUrl) { mutableStateOf(false) }
    val initial = remember(name) { name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?" }

    Box(
        modifier = Modifier
            .size(personAvatarDp(IrisLiquidTheme.metrics.viewportWidthDp.value).dp)
            .irisSharedElement(sharedKey)
            .clip(CircleShape)
            .background(fallbackBg)
            .border(1.5.dp, colors.hairline, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (!avatarUrl.isNullOrBlank() && !imageFailed) {
            val request = remember(avatarUrl, context) {
                buildIrisImageRequest(
                    context = context,
                    url = avatarUrl,
                    usage = IrisImageUsage.LargeAvatar,
                )
            }
            AsyncImage(
                model = request,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                onError = { imageFailed = true },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = initial,
                color = Color.White,
                fontSize = (personAvatarDp(IrisLiquidTheme.metrics.viewportWidthDp.value) * 0.37f).sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
internal fun PersonBiographySection(
    biography: String?,
    modifier: Modifier = Modifier,
) {
    if (biography.isNullOrBlank()) return
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    val needsCollapse = biography.length > BIO_COLLAPSE_CHAR_THRESHOLD || biography.contains('\n')
    var expanded by rememberSaveable(biography) { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin)
            .clip(RoundedCornerShape(22.dp))
            .background(colors.elevated, RoundedCornerShape(22.dp))
            .border(1.dp, colors.hairline, RoundedCornerShape(22.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = biography,
            color = colors.fg.copy(alpha = 0.88f),
            fontSize = 14.5.sp,
            lineHeight = 22.sp,
            maxLines = if (needsCollapse && !expanded) 4 else Int.MAX_VALUE,
            overflow = TextOverflow.Ellipsis,
        )
        if (needsCollapse) {
            Text(
                text = if (expanded) "收起简介" else "展开简介",
                color = colors.accent,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .tactilePress(role = Role.Button, onClick = { expanded = !expanded })
                    .padding(vertical = 2.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PersonProfileCard(
    rows: List<PersonInfoRow>,
    aliases: List<String> = emptyList(),
    modifier: Modifier = Modifier,
) {
    if (rows.isEmpty()) return
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "个人资料",
            color = colors.fg,
            fontSize = metrics.sectionTitleSize,
            fontWeight = FontWeight.Bold,
        )
        DetailGroup(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
        ) {
            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                FactGrid(rows, 165.dp, 18.dp) { row ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(row.label, color = colors.muted, fontSize = 12.5.sp)
                        if (row.label.contains("别名") && aliases.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                aliases.forEach { alias ->
                                    Text(
                                        text = alias,
                                        color = colors.fg,
                                        fontSize = 13.sp,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(colors.grouped, CircleShape)
                                            .border(1.dp, colors.hairline, CircleShape)
                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        } else {
                            Text(row.value, color = colors.fg, fontSize = 14.sp, lineHeight = 20.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PersonNotableWorksSection(
    works: List<PersonCreditUi>,
    onOpenCredit: (PersonCreditUi) -> Unit,
    onOpenSources: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (works.isEmpty()) return
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    val cardWidth = (metrics.viewportWidthDp * 0.31f).coerceIn(105.dp, 150.dp)

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("参与代表作", color = colors.fg, fontSize = metrics.sectionTitleSize, fontWeight = FontWeight.Bold)
            Text("（按本地与热度排序）", color = colors.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
        LazyRow(
            contentPadding = PaddingValues(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(works, key = { "notable-${it.kind}-${it.id.ifBlank { it.title }}" }) { work ->
                PersonNotableWorkCard(work, cardWidth, { onOpenCredit(work) }, { onOpenSources(work.title) })
            }
        }
    }
}

@Composable
private fun PersonNotableWorkCard(
    work: PersonCreditUi,
    cardWidth: androidx.compose.ui.unit.Dp,
    onOpenDetail: () -> Unit,
    onSearchSources: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val context = LocalContext.current
    val shape = RoundedCornerShape(14.dp)
    val clickMod = if (work.isInCatalog) Modifier.tactilePress(scale = TactilePressScale.Card, role = Role.Button, onClick = onOpenDetail) else Modifier
    Column(modifier = Modifier.width(cardWidth).then(clickMod), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .irisSharedElement(work.sharedKey)
                .clip(shape)
                .background(colors.grouped)
                .border(1.dp, colors.hairline, shape),
        ) {
            PosterArtFallback("notable:${work.id}:${work.title}", work.title, showTitle = work.posterUrl.isNullOrBlank(), modifier = Modifier.fillMaxSize())
            if (!work.posterUrl.isNullOrBlank()) {
                val request = remember(work.posterUrl, context) {
                    buildIrisImageRequest(context = context, url = work.posterUrl, usage = IrisImageUsage.PosterCard)
                }
                AsyncImage(model = request, contentDescription = work.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Text(
            text = work.title,
            color = colors.fg,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        if (!work.isInCatalog) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.ctrlBg, CircleShape)
                    .border(1.dp, colors.ctrlBorder, CircleShape)
                    .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onSearchSources)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text("找片源", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun PersonChipBadge(text: String, accent: Boolean) {
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(percent = 50)
    Text(
        text = text,
        color = if (accent) colors.accent else colors.muted,
        fontSize = 11.5.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier
            .clip(shape)
            .background(if (accent) colors.accentSoft else colors.ctrlBg, shape)
            .padding(horizontal = 9.dp, vertical = 3.dp),
    )
}

internal fun personColumns(width: Int) = if (width >= 760) 2 else 1

internal fun personAvatarDp(width: Float) = (width * 0.24f).coerceIn(142f, 244f)
