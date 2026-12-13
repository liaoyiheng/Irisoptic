package app.irisoptic.uitv

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.*

private fun Modifier.skipSkeletonFocus() = focusProperties { canFocus = false }

@Composable
internal fun TvHeroSkeleton(height: Dp, top: Dp, bottom: Dp) {
    IrisSkeletonBox(Modifier.fillMaxWidth().height(height).padding(start = 56.dp, end = 56.dp, top = top, bottom = bottom), 28.dp)
}

@Composable
internal fun TvPosterRailSkeleton(width: Dp, horizontalPadding: Dp = 56.dp) {
    IrisSkeletonPosterRow(6, width, horizontalPadding = horizontalPadding, modifier = Modifier.skipSkeletonFocus())
}

@Composable
internal fun TvPosterGridSkeleton(columns: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
        repeat(2) { IrisSkeletonPosterGridRow(columns) }
    }
}

@Composable
internal fun TvWideGridSkeleton(columns: Int, rows: Int = 1, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        repeat(rows) { IrisSkeletonWideGridRow(columns) }
    }
}

@Composable
internal fun TvDetailAvatarSkeleton(title: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 56.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        IrisSectionHeader(title)
        IrisSkeletonAvatarRow(6, 76.dp, Modifier.skipSkeletonFocus())
    }
}

@Composable
internal fun TvDetailChaptersSkeleton() {
    Column(Modifier.fillMaxWidth().padding(horizontal = 56.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        IrisSectionHeader("章节目录")
        IrisSkeletonChipRow(8, Modifier.skipSkeletonFocus())
    }
}

@Composable
internal fun TvDetailPosterSkeleton(title: String, horizontalPadding: Dp = 56.dp) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        IrisSectionHeader(title, modifier = Modifier.padding(horizontal = horizontalPadding))
        TvPosterRailSkeleton(156.dp, horizontalPadding)
    }
}

@Composable
internal fun TvVodPickerSkeleton() {
    IrisSkeletonChipRow(4, Modifier.skipSkeletonFocus())
    Spacer(Modifier.height(8.dp))
    repeat(2) { IrisSkeletonChipRow(4, Modifier.skipSkeletonFocus()) }
}
