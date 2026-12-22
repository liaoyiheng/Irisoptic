package app.irisoptic.uimobile.detail

import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.components.feedback.LiquidSkeletonBox
import app.irisoptic.designsystem.liquid.components.feedback.ProvideLiquidSkeletonPhase
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassCircle
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

private const val SynopsisCollapseThreshold: Int = 96

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DetailActionBar(
    ui: DetailUiModel,
    onOpenVersion: () -> Unit,
    onToggleFavorite: () -> Unit,
    onResumePlay: (DetailContinueRecord) -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val reducedMotion = IrisLiquidTheme.config.reducedMotion
    val favScale = remember(ui.id) { Animatable(1f) }
    var lastFav by remember(ui.id) { mutableStateOf(ui.isFavorite) }

    LaunchedEffect(ui.isFavorite) {
        if (ui.isFavorite && !lastFav && !reducedMotion) {
            favScale.animateTo(1.22f, tween(110))
            favScale.animateTo(0.94f, tween(90))
            favScale.animateTo(1f, tween(90))
        }
        lastFav = ui.isFavorite
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.padding(top = 4.dp),
    ) {
        val continueRec = ui.continueRecord
        PrimaryHeroPill(
            label = if (continueRec == null) "找片源" else "继续播放",
            icon = if (continueRec == null) LiquidIcons.Search else LiquidIcons.Play,
            darkTheme = colors.darkTheme,
            onClick = { if (continueRec == null) onOpenVersion() else onResumePlay(continueRec) },
        )

        if (continueRec != null) {
            Text(
                "找片源", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.background(Color(0xE6242426), RoundedCornerShape(50))
                    .tactilePress(role = Role.Button, onClick = onOpenVersion)
                    .padding(horizontal = 14.dp, vertical = 14.dp),
            )
        }
        FavoriteButton(ui.isFavorite, onToggleFavorite) { favScale.value }
    }
}

@Composable
private fun PrimaryHeroPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    darkTheme: Boolean,
    onClick: () -> Unit,
) {
    val pillShape = RoundedCornerShape(percent = 50)
    val ink = Color(0xFF101114)
    val borderColor = if (darkTheme) Color.White.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.10f)
    Row(
        modifier = Modifier
            .height(50.dp)
            .shadow(
                elevation = if (darkTheme) 6.dp else 8.dp,
                shape = pillShape,
                ambientColor = Color(0x38000000),
                spotColor = Color(0x45000000),
            )
            .clip(pillShape)
            .background(Color.White)
            .border(if (darkTheme) 0.75.dp else 1.dp, borderColor, pillShape)
            .tactilePress(
                scale = TactilePressScale.Pill,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 22.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = ink,
            modifier = Modifier.size(17.dp),
        )
        Text(
            text = label,
            color = ink,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
internal fun DetailSynopsisSection(
    ui: DetailUiModel,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    var expanded by rememberSaveable(ui.id, ui.kind) { mutableStateOf(false) }

    val overview = ui.overview.trim()
    val canCollapse = overview.length > SynopsisCollapseThreshold || overview.contains('\n')

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin)
            .animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!ui.tagline.isNullOrBlank()) {
            Text(
                text = "「${ui.tagline}」",
                color = colors.accent,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 20.sp,
            )
        }

        if (overview.isBlank() && ui.loadingCore) {
            SynopsisSkeleton()
            return
        }

        Text(
            text = overview.ifBlank { "暂无中文剧情简介，可直接点击上方「找片源」检索可播线路。" },
            color = colors.fg.copy(alpha = 0.88f),
            fontSize = 16.sp,
            lineHeight = 25.6.sp,
            maxLines = if (canCollapse && !expanded) 3 else Int.MAX_VALUE,
            overflow = TextOverflow.Ellipsis,
        )

        if (canCollapse) {
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = 36.dp)
                    .clip(RoundedCornerShape(percent = 50))
                    .tactilePress(
                        scale = TactilePressScale.Pill,
                        role = Role.Button,
                        onClick = { expanded = !expanded },
                    )
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (expanded) "收起简介" else "展开简介",
                    color = colors.accent,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
internal fun DetailQuickCastColumn(
    people: List<DetailPersonItem>,
    onOpenPerson: (DetailPersonItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "演职员速览",
            style = TextStyle(shadow = DetailHeroTextShadow),
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Top,
        ) {
            people.forEach { person ->
                QuickCastPill(person, onOpenPerson)
            }
        }
    }
}

@Composable
private fun FavoriteButton(favorite: Boolean, onToggleFavorite: () -> Unit, scale: () -> Float) {
    val colors = IrisLiquidTheme.colors
    LiquidGlassCircle(
        adaptiveDarkOnLight = true,
        modifier = Modifier
            .size(50.dp)
            .background(Color(0xDC242426), RoundedCornerShape(50))
            .tactilePress(
                scale = TactilePressScale.Icon,
                role = Role.Button,
                onClick = onToggleFavorite,
            )
            .semantics { contentDescription = if (favorite) "取消收藏" else "收藏作品" },
    ) {
        Icon(
            imageVector = if (favorite) LiquidIcons.Check else LiquidIcons.Plus,
            contentDescription = null,
            tint = if (favorite) colors.accent else Color.White,
            modifier = Modifier
                .align(Alignment.Center)
                .size(20.dp)
                .graphicsLayer {
                    scaleX = scale()
                    scaleY = scale()
                },
        )
    }
}

@Composable
private fun SynopsisSkeleton() {
    ProvideLiquidSkeletonPhase {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LiquidSkeletonBox(Modifier.fillMaxWidth().height(14.dp), RoundedCornerShape(4.dp))
            LiquidSkeletonBox(Modifier.fillMaxWidth(0.92f).height(14.dp), RoundedCornerShape(4.dp))
            LiquidSkeletonBox(Modifier.fillMaxWidth(0.68f).height(14.dp), RoundedCornerShape(4.dp))
        }
    }
}

@Composable
private fun QuickCastPill(person: DetailPersonItem, onOpenPerson: (DetailPersonItem) -> Unit) {
    Column(
        modifier = Modifier.width(66.dp).tactilePress(role = Role.Button, onClick = { onOpenPerson(person) }),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        PersonAvatarCircle(person.name, person.avatarUrl, 44.dp)
        Text(
            person.name, color = Color.White, fontSize = 11.5.sp,
            style = TextStyle(shadow = DetailHeroTextShadow), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}
