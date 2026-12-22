package app.irisoptic.uimobile.detail

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.components.feedback.LiquidSkeletonBox
import app.irisoptic.designsystem.liquid.components.feedback.ProvideLiquidSkeletonPhase
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import java.util.Locale

private const val ReviewCollapseCharLimit: Int = 180
private const val ReviewCollapsedLines: Int = 4

@Composable
internal fun DetailReviewsSection(
    ui: DetailUiModel,
    modifier: Modifier = Modifier,
) {
    if (ui.isAnime) return
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics

    if (ui.reviews.isEmpty()) {
        if (ui.loadingCore || ui.loadingReviews) {
            ProvideLiquidSkeletonPhase { DetailReviewsSkeleton(modifier = modifier) }
            return
        }
        EmptyReviews(modifier)
        return
    }

    var showAll by rememberSaveable(ui.id) { mutableStateOf(false) }
    val visibleReviews = remember(showAll, ui.reviews) { if (showAll) ui.reviews else ui.reviews.take(3) }

    val sidebarInset = LocalSidebarContentInsetDp.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin)
            .animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "观众评价",
                color = colors.fg,
                fontSize = metrics.sectionTitleSize,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
            )
            Text(
                text = "${ui.reviews.size} 条",
                color = colors.muted,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
        }

        DetailGrid(visibleReviews, reviewColumns(metrics.viewportWidthDp.value.toInt()), 12.dp) { review ->
            ReviewCard(review)
        }

        if (ui.reviews.size > 3) {
            Text(
                text = if (showAll) "收起评价" else "查看全部 ${ui.reviews.size} 条评价",
                color = colors.accent,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .padding(vertical = 4.dp)
                    .clickable { showAll = !showAll },
            )
        }
    }
}

@Composable
private fun ReviewCard(review: DetailReviewItem) {
    val colors = IrisLiquidTheme.colors
    var expanded by rememberSaveable(review.id) { mutableStateOf(false) }
    val isLong = remember(review.content) {
        review.content.length > ReviewCollapseCharLimit || review.content.count { it == '\n' } >= ReviewCollapsedLines
    }

    DetailGroup(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 15.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ReviewHeader(review)

            Text(
                text = review.content,
                color = colors.fg.copy(alpha = 0.88f),
                fontSize = 13.5.sp,
                lineHeight = 20.sp,
                maxLines = if (isLong && !expanded) ReviewCollapsedLines else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
            )

            if (isLong) {
                Text(
                    text = if (expanded) "收起" else "展开全文",
                    color = colors.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable { expanded = !expanded },
                )
            }
        }
    }
}

@Composable
private fun DetailReviewsSkeleton(modifier: Modifier = Modifier) {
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
            text = "观众评价",
            color = colors.fg,
            fontSize = metrics.sectionTitleSize,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.4).sp,
        )
        DetailGroup(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 15.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LiquidSkeletonBox(Modifier.fillMaxWidth(0.35f).height(14.dp), RoundedCornerShape(4.dp))
                LiquidSkeletonBox(Modifier.fillMaxWidth().height(13.dp), RoundedCornerShape(4.dp))
                LiquidSkeletonBox(Modifier.fillMaxWidth(0.82f).height(13.dp), RoundedCornerShape(4.dp))
            }
        }
    }
}

@Composable
private fun EmptyReviews(modifier: Modifier) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.grouped.copy(alpha = 0.56f))
            .border(0.75.dp, colors.hairline, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "观众评价",
            color = colors.fg,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "暂无 TMDB 观众评价",
            color = colors.muted,
            fontSize = 13.sp,
        )
    }
}

@Composable
private fun ReviewHeader(review: DetailReviewItem) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PersonAvatarCircle(
            name = review.author,
            avatarUrl = review.avatarUrl,
            size = 38.dp,
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            ReviewAuthor(review)
            if (review.dateLabel.isNotBlank()) {
                Text(
                    text = review.dateLabel,
                    color = colors.muted,
                    fontSize = 11.5.sp,
                )
            }
        }
        if (review.rating != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(colors.accentSoft)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(
                    imageVector = LiquidIcons.Star,
                    contentDescription = null,
                    tint = Color(0xFFFFD60A),
                    modifier = Modifier.size(12.dp),
                )
                Text(
                    text = String.format(Locale.US, "%.1f", review.rating),
                    color = colors.fg,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun ReviewAuthor(review: DetailReviewItem) {
    val colors = IrisLiquidTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = review.author,
            color = colors.fg,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!review.username.isNullOrBlank()) {
            Text(
                text = "@${review.username}",
                color = colors.muted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
