package app.irisoptic.uimobile.detail

import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import app.irisoptic.designsystem.liquid.components.media.PosterArtFallback
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import coil.compose.AsyncImage

@Composable
internal fun DetailEpisodeCard(
    episode: DetailEpisodeItem,
    fallbackTitle: String,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onSearchEpisode: () -> Unit,
    modifier: Modifier = Modifier,
    tmdbDetail: DetailTmdbEpisodeDetail? = null,
    onOpenPerson: (DetailPersonItem) -> Unit = {},
    compact: Boolean = false,
) {
    val colors = IrisLiquidTheme.colors
    val cardShape = RoundedCornerShape(16.dp)
    val effectiveStill = tmdbDetail?.stillUrl ?: episode.stillUrl
    val effectiveDuration = tmdbDetail?.runtimeLabel ?: episode.durationLabel
    val effectiveAirDate = tmdbDetail?.airDate?.ifBlank { null } ?: episode.airDate
    val effectiveOverview = tmdbDetail?.overview?.ifBlank { null } ?: episode.overview
    val effectiveFacts = tmdbDetail?.facts?.ifBlank { null } ?: episode.facts

    val hasStill = !effectiveStill.isNullOrBlank()
    val metaRight = listOfNotNull(
        effectiveAirDate.takeIf(String::isNotBlank),
        effectiveDuration?.takeIf { !hasStill && it.isNotBlank() },
    ).joinToString(" · ")

    Column(
        modifier = modifier
            .clip(cardShape)
            .background(colors.grouped.copy(alpha = 0.72f))
            .border(0.75.dp, colors.hairline, cardShape)
            .clickable(onClick = onToggleExpand)
            .animateContentSize(),
    ) {
        val frame = episode.copy(stillUrl = effectiveStill, durationLabel = effectiveDuration)
        val body: @Composable () -> Unit = {
            EpisodeSummary(episode, expanded, metaRight, effectiveOverview, effectiveFacts, hasStill)
        }
        if (compact && hasStill) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(0.68f)) { EpisodeStillFrame(frame, fallbackTitle) }
                Box(Modifier.weight(1f)) { body() }
            }
        } else {
            if (hasStill) EpisodeStillFrame(frame, fallbackTitle)
            body()
        }
        if (expanded) EpisodeExtras(tmdbDetail, onOpenPerson, onSearchEpisode)
    }
}

@Composable
private fun EpisodeSummary(
    episode: DetailEpisodeItem,
    expanded: Boolean,
    metaRight: String,
    effectiveOverview: String,
    effectiveFacts: String,
    hasStill: Boolean,
) {
    val colors = IrisLiquidTheme.colors
    Column(
        modifier = Modifier.padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = episode.label,
                color = colors.accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
            if (metaRight.isNotBlank()) {
                Text(
                    text = metaRight,
                    color = colors.muted,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (episode.name.isNotBlank()) {
            Text(
                text = episode.name,
                color = colors.fg,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = if (expanded) 3 else 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (effectiveOverview.isNotBlank()) {
            Text(
                text = effectiveOverview,
                color = colors.muted,
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                maxLines = if (expanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (effectiveFacts.isNotBlank()) {
            Text(
                text = effectiveFacts,
                color = colors.muted.copy(alpha = 0.85f),
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (!hasStill) EpisodeProgress(episode.progress)
    }
}

@Composable
private fun EpisodeProgress(progress: Float?) {
    val colors = IrisLiquidTheme.colors
    if (progress != null && progress > 0f) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(percent = 50))
                .background(colors.hairline),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(progress.coerceIn(0.02f, 1f))
                    .background(colors.accent),
            )
        }
    }
}

@Composable
private fun EpisodeExtras(
    tmdbDetail: DetailTmdbEpisodeDetail?,
    onOpenPerson: (DetailPersonItem) -> Unit,
    onSearchEpisode: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (tmdbDetail != null) {
            EpisodeCreditsGroup(
                title = "客串演员",
                people = tmdbDetail.guestStars,
                onOpenPerson = onOpenPerson,
            )
            EpisodeCreditsGroup(
                title = "本集主创",
                people = tmdbDetail.crew,
                onOpenPerson = onOpenPerson,
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        LiquidGlassPill(
            modifier = Modifier
                .defaultMinSize(minHeight = 36.dp)
                .tactilePress(
                    scale = TactilePressScale.Pill,
                    role = Role.Button,
                    onClick = onSearchEpisode,
                ),
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = LiquidIcons.Search,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "搜本集片源",
                    color = colors.fg,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun EpisodeStillFrame(
    episode: DetailEpisodeItem,
    fallbackTitle: String,
) {
    val colors = IrisLiquidTheme.colors
    val context = LocalContext.current
    var stillFailed by remember(episode.stillUrl) { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .background(Color(0xFF101114)),
    ) {
        if (episode.stillUrl.isNullOrBlank() || stillFailed) {
            PosterArtFallback(
                seed = episode.id,
                title = episode.label,
                showTitle = true,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            val request = remember(context, episode.stillUrl) {
                buildIrisImageRequest(
                    context = context,
                    url = episode.stillUrl,
                    usage = IrisImageUsage.StillCard,
                )
            }
            AsyncImage(
                model = request,
                contentDescription = episode.name.ifBlank { fallbackTitle },
                contentScale = ContentScale.Crop,
                onError = { stillFailed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (!episode.durationLabel.isNullOrBlank()) {
            Text(
                text = episode.durationLabel,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .clip(CircleShape)
                    .background(Color(0xB80A0A0E))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }

        val progress = episode.progress
        if (progress != null && progress > 0f) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color.White.copy(alpha = 0.24f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progress.coerceIn(0.02f, 1f))
                        .background(colors.accent),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EpisodeCreditsGroup(
    title: String,
    people: List<DetailPersonItem>,
    onOpenPerson: (DetailPersonItem) -> Unit,
) {
    if (people.isEmpty()) return
    val colors = IrisLiquidTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            color = colors.muted,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            people.take(6).forEach { person ->
                val label = if (person.role.isNotBlank()) "${person.name} · ${person.role}" else person.name
                Text(
                    text = label,
                    color = colors.fg,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .background(colors.bg.copy(alpha = 0.52f))
                        .border(0.75.dp, colors.hairline, RoundedCornerShape(percent = 50))
                        .clickable { onOpenPerson(person) }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                )
            }
        }
    }
}
