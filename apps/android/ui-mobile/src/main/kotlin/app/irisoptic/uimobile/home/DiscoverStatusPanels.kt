package app.irisoptic.uimobile.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.components.feedback.LiquidEmptyState
import app.irisoptic.designsystem.liquid.components.feedback.LiquidErrorState
import app.irisoptic.designsystem.liquid.components.feedback.LiquidHeroSkeleton
import app.irisoptic.designsystem.liquid.components.feedback.LiquidShelfSkeleton
import app.irisoptic.designsystem.liquid.components.feedback.ProvideLiquidSkeletonPhase
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

@Composable
internal fun DiscoverLoadingSkeleton(contentPadding: PaddingValues) = ProvideLiquidSkeletonPhase {
    val sidebarInset = LocalSidebarContentInsetDp.current
    LazyColumn(
        userScrollEnabled = false,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = 0.dp,
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
    ) {
        item(key = "skeleton-hero", contentType = "skeleton-hero") { LiquidHeroSkeleton() }
        item(key = "skeleton-gap-1", contentType = "skeleton-gap") { Spacer(modifier = Modifier.height(20.dp)) }
        item(key = "skeleton-landscape", contentType = "skeleton-landscape") {
            LiquidShelfSkeleton(
                aspect = PosterAspect.LandscapeStill,
                itemCount = 3,
                modifier = Modifier.padding(start = sidebarInset),
            )
        }
        item(key = "skeleton-gap-2", contentType = "skeleton-gap") { Spacer(modifier = Modifier.height(24.dp)) }
        item(key = "skeleton-portrait", contentType = "skeleton-portrait") {
            LiquidShelfSkeleton(
                aspect = PosterAspect.Portrait,
                itemCount = 5,
                modifier = Modifier.padding(start = sidebarInset),
            )
        }
    }
}

@Composable
internal fun DiscoverErrorPanel(
    isAnime: Boolean,
    errorMessage: String?,
    onRetry: () -> Unit,
    onOpenSettings: (String?) -> Unit,
) {
    val safeModifier = Modifier
        .fillMaxSize()
        .statusBarsPadding()
        .padding(start = LocalSidebarContentInsetDp.current, top = 68.dp)
    if (!isAnime) {
        LiquidErrorState(
            title = "加载发现页失败",
            description = errorMessage?.takeIf { it.isNotBlank() } ?: "请检查网络连接或资料源配置后重试",
            onRetry = onRetry,
            modifier = safeModifier,
        )
        return
    }
    DiscoverAnimeErrorBlock(
        title = "动画片单加载失败",
        description = errorMessage?.takeIf { it.isNotBlank() }
            ?: "连接 Bangumi 超时或网络异常，请重试或配置 Bangumi 加速服务。",
        onRetry = onRetry,
        onOpenMetadataSettings = { onOpenSettings("metadata") },
        modifier = safeModifier,
    )
}

@Composable
internal fun DiscoverEmptyPanel(
    isAnime: Boolean,
    tmdbKeyMissing: Boolean,
    onOpenSettings: (String?) -> Unit,
    onReload: () -> Unit,
) {
    val safeModifier = Modifier
        .fillMaxSize()
        .statusBarsPadding()
        .padding(start = LocalSidebarContentInsetDp.current, top = 68.dp)
    when {
        tmdbKeyMissing -> LiquidEmptyState(
            title = "尚未配置 TMDB 资料源",
            description = "配置 TMDB API Key 后即可浏览电影与剧集发现页，仍可随时切换至动画、直播或片源搜索。",
            icon = LiquidIcons.Settings,
            actionLabel = "前往设置",
            onAction = { onOpenSettings("metadata") },
            modifier = safeModifier,
        )
        isAnime -> DiscoverAnimeErrorBlock(
            title = "未能获取动画片单",
            description = "Bangumi 响应超时或暂时不可达，请重试或配置加速服务。",
            onRetry = onReload,
            onOpenMetadataSettings = { onOpenSettings("metadata") },
            modifier = safeModifier,
        )
        else -> LiquidEmptyState(
            title = "暂无推荐内容",
            description = "下拉或点击下方按钮重新拉取最新片单。",
            icon = LiquidIcons.Sparkles,
            actionLabel = "重新加载",
            onAction = onReload,
            modifier = safeModifier,
        )
    }
}

@Composable
private fun DiscoverAnimeErrorBlock(
    title: String,
    description: String,
    onRetry: () -> Unit,
    onOpenMetadataSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        LiquidErrorState(title = title, description = description, retryLabel = "重试", onRetry = onRetry)
        LiquidGlassPill(
            modifier = Modifier
                .defaultMinSize(minHeight = 44.dp)
                .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onOpenMetadataSettings),
        ) {
            Row(
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(LiquidIcons.Settings, null, tint = colors.accent, modifier = Modifier.size(16.dp))
                Text("配置 Bangumi 加速", color = colors.fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
