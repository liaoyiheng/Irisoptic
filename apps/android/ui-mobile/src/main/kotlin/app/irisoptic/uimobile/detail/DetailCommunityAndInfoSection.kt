package app.irisoptic.uimobile.detail

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.buildIrisImageRequest
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassSurface
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import coil.compose.AsyncImage

private const val CollapsedInfoFactCount: Int = 6

@Composable
internal fun DetailCommunityAndInfoSection(
    ui: DetailUiModel,
    onOpenCollection: (DetailCollectionBanner) -> Unit,
    modifier: Modifier = Modifier,
) {
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    val hasCommunity = ui.isAnime && (ui.ratingBars.isNotEmpty() || ui.communityStats.isNotEmpty() || ui.rank != null)
    val hasTags = ui.communityTags.isNotEmpty()
    val collection = ui.collection.takeIf { !ui.isAnime }
    val hasFacts = ui.infoFacts.isNotEmpty()
    if (!hasCommunity && !hasTags && collection == null && !hasFacts) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (collection != null) {
            CollectionBannerCard(
                collection = collection,
                onClick = { onOpenCollection(collection) },
            )
        }
        if (hasCommunity) {
            BangumiCommunityCard(ui = ui)
        }
        if (hasTags) {
            CommunityTagsCard(
                title = if (ui.isAnime) "社区标签" else "关键词与类型",
                tags = ui.communityTags,
            )
        }
        if (hasFacts) {
            WorkInfoFactsCard(
                title = if (ui.isAnime) "制作与放送" else "作品资料",
                facts = ui.infoFacts,
                isAnime = ui.isAnime,
            )
        }
    }
}

@Composable
private fun CollectionBannerCard(
    collection: DetailCollectionBanner,
    onClick: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp)
            .clip(shape)
            .background(colors.grouped)
            .border(0.75.dp, colors.hairline, shape)
            .tactilePress(scale = TactilePressScale.Card, role = Role.Button, onClick = onClick),
    ) {
        if (!collection.backdropUrl.isNullOrBlank()) {
            val context = LocalContext.current
            val request = remember(context, collection.backdropUrl) {
                buildIrisImageRequest(
                    context = context,
                    url = collection.backdropUrl,
                    usage = IrisImageUsage.LandscapeCard,
                )
            }
            AsyncImage(
                model = request,
                contentDescription = collection.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0f to Color(0xD90E0F14),
                            0.65f to Color(0x990E0F14),
                            1f to Color(0x520E0F14),
                        ),
                    ),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = collection.countLabel?.let { "所属系列 · $it" } ?: "所属系列",
                    color = colors.accent,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = collection.title,
                    color = if (!collection.backdropUrl.isNullOrBlank()) Color.White else colors.fg,
                    fontSize = 16.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = LiquidIcons.ChevronRight,
                contentDescription = "查看系列",
                tint = if (!collection.backdropUrl.isNullOrBlank()) Color.White else colors.muted,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BangumiCommunityCard(ui: DetailUiModel) {
    val colors = IrisLiquidTheme.colors
    DetailGroup(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 15.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Bangumi 社区评分", color = colors.fg, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                if (ui.rank != null) {
                    Text("总榜 #${ui.rank}", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }

            RatingDistribution(ui.ratingBars)

            if (ui.communityStats.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ui.communityStats.forEach { stat ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(stat.color))
                            Text("${stat.label} ${stat.value}", color = colors.muted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CommunityTagsCard(
    title: String,
    tags: List<String>,
) {
    val colors = IrisLiquidTheme.colors
    val tagShape = RoundedCornerShape(percent = 50)
    DetailGroup(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 15.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, color = colors.fg, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                tags.forEach { tag ->
                    Text(
                        text = tag,
                        color = colors.fg.copy(alpha = 0.90f),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clip(tagShape)
                            .background(colors.ctrlBg)
                            .border(0.75.dp, colors.hairline, tagShape)
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkInfoFactsCard(
    title: String,
    facts: List<DetailInfoFact>,
    isAnime: Boolean,
) {
    val colors = IrisLiquidTheme.colors
    var expanded by rememberSaveable(title, facts.size) { mutableStateOf(false) }
    val canCollapse = facts.size > CollapsedInfoFactCount
    val visibleFacts = if (canCollapse && !expanded) facts.take(CollapsedInfoFactCount) else facts

    DetailGroup(
        modifier = Modifier.fillMaxWidth().animateContentSize(),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 15.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, color = colors.fg, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            FactGrid(visibleFacts, 155.dp, 16.dp) { fact ->
                Column {
                    Text(fact.label, color = colors.muted, fontSize = 13.sp)
                    Text(fact.value, color = colors.fg, fontSize = 13.5.sp, lineHeight = 19.sp)
                }
            }

            if (canCollapse) {
                Text(
                    text = if (expanded) "收起资料" else if (isAnime) "全部制作与放送资料" else "展开全部资料",
                    color = colors.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 2.dp).clickable { expanded = !expanded },
                )
            }
        }
    }
}

@Composable
private fun RatingDistribution(bars: List<DetailRatingBar>) {
    val colors = IrisLiquidTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        bars.sortedByDescending { it.score }.forEach { bar ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(bar.score.toString(), color = colors.muted, fontSize = 11.sp, modifier = Modifier.width(24.dp))
                RatingTrack(bar, Modifier.weight(1f))
                Text(formatCompactCount(bar.count), color = colors.muted, fontSize = 11.sp,
                    modifier = Modifier.padding(start = 10.dp))
            }
        }
    }
}

@Composable
private fun RatingTrack(bar: DetailRatingBar, modifier: Modifier) {
    val colors = IrisLiquidTheme.colors
    Box(modifier.height(7.dp).clip(CircleShape).background(colors.hairline)) {
        Box(Modifier.fillMaxWidth(bar.fraction.coerceIn(0f, 1f)).fillMaxHeight()
            .background(if (bar.score >= 8) colors.accent else colors.muted.copy(alpha = 0.55f)))
    }
}

@Composable
internal fun DetailGroup(modifier: Modifier, shape: RoundedCornerShape, content: @Composable () -> Unit) {
    if (IrisLiquidTheme.colors.darkTheme) {
        LiquidGlassSurface(modifier = modifier, shape = shape) { content() }
    } else {
        Box(modifier.clip(shape).background(Color(0xFFF2F2F7))) { content() }
    }
}
