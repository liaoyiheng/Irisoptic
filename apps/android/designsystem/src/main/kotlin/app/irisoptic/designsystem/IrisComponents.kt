package app.irisoptic.designsystem

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision

enum class IrisStatusTone { Info, Error, Warning, Success }

internal fun IrisThemeTokens.statusColors(tone: IrisStatusTone): Pair<Color, Color> = when (tone) {
    IrisStatusTone.Info -> info to infoBg
    IrisStatusTone.Error -> error to errorBg
    IrisStatusTone.Warning -> warning to warningBg
    IrisStatusTone.Success -> success to successBg
}

@Composable
fun IrisStatusBanner(message: String, modifier: Modifier = Modifier, tone: IrisStatusTone = IrisStatusTone.Info) {
    val tokens = IrisTheme.tokens
    val (ink, tint) = tokens.statusColors(tone)
    LiquidGlassSurface(modifier.fillMaxWidth(), accentTint = tint) {
        Text(message, Modifier.padding(tokens.spacing.medium), color = ink)
    }
}

@Composable
fun IrisEmptyState(title: String, modifier: Modifier = Modifier, description: String? = null) {
    LiquidGlassSurface(modifier.fillMaxWidth(), tier = LiquidGlassTier.SLAB) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(IrisSpacing.large),
            verticalArrangement = Arrangement.spacedBy(IrisSpacing.small),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            description?.let { Text(it, color = IrisTheme.tokens.textSecondary, style = MaterialTheme.typography.bodyLarge) }
        }
    }
}

@Composable
fun IrisErrorRetryCard(message: String, retryLabel: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val tokens = IrisTheme.tokens
    LiquidGlassSurface(modifier.fillMaxWidth(), accentTint = tokens.errorBg) {
        Column(
            modifier = Modifier.padding(IrisSpacing.medium),
            verticalArrangement = Arrangement.spacedBy(IrisSpacing.small),
        ) {
            Text(message, color = tokens.error)
            LiquidGlassButton(retryLabel, onRetry, style = LiquidGlassButtonStyle.Danger)
        }
    }
}

@Composable
fun IrisLoadingState(modifier: Modifier = Modifier, label: String? = null) {
    LiquidGlassSurface(modifier.fillMaxWidth(), tier = LiquidGlassTier.SLAB) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(IrisSpacing.large),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(IrisSpacing.small),
        ) {
            CircularProgressIndicator(color = IrisTheme.accent.solid)
            label?.let { Text(it, color = IrisTheme.tokens.textSecondary) }
        }
    }
}

fun irisUpgradeTmdbImageUrl(url: String?): String? =
    if (url.isNullOrBlank()) url else upgradeTmdbUrlToOriginal(url)

private fun posterRequest(context: Context, model: Any, highRes: Boolean, aspectRatio: Float): ImageRequest {
    if (model is ImageRequest) return model.newBuilder(context).transitionFactory(imageTransition).build()
    if (model !is String) {
        return ImageRequest.Builder(context).data(model)
            .allowRgb565(!highRes)
            .precision(if (highRes) Precision.AUTOMATIC else Precision.INEXACT)
            .transitionFactory(imageTransition)
            .build()
    }
    val usage = when {
        highRes -> IrisImageUsage.Lightbox
        aspectRatio == 1f -> IrisImageUsage.Avatar
        aspectRatio <= 0f || aspectRatio > 1f -> IrisImageUsage.LandscapeCard
        else -> IrisImageUsage.PosterCard
    }
    val display = context.resources.displayMetrics
    return buildIrisImageRequest(
        context, model, usage,
        targetWidthPx = if (highRes) display.widthPixels else 1080,
        targetHeightPx = if (highRes) display.heightPixels else 0,
    )
}

@Composable
fun IrisMediaPoster(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    aspectRatio: Float = 2f / 3f,
    cornerRadius: Dp = IrisRadius.md,
    fallbackTitle: String? = null,
    highRes: Boolean = false,
) {
    val tokens = IrisTheme.tokens
    val accent = IrisTheme.accent
    val shape = RoundedCornerShape(cornerRadius)
    val sized = if (aspectRatio > 0f) modifier.aspectRatio(aspectRatio) else modifier
    val strokeColor = if (tokens.isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)
    val fallbackBg = remember(tokens.isDark, accent.solid) {
        Brush.linearGradient(
            if (tokens.isDark) {
                listOf(accent.solid.copy(alpha = 0.16f), Color(0xFF181A22))
            } else {
                listOf(accent.solid.copy(alpha = 0.12f), Color(0xFFE5E3DE))
            }
        )
    }
    var showFallback by remember(model) { mutableStateOf(model == null || model.toString().isBlank()) }
    Box(
        sized
            .clip(shape)
            .background(fallbackBg)
            .border(1.dp, strokeColor, shape),
    ) {
        if (model != null && model.toString().isNotBlank()) {
            val context = LocalContext.current
            val request = remember(context, model, highRes, aspectRatio) {
                posterRequest(context, model, highRes, aspectRatio)
            }
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
                onSuccess = { showFallback = false },
                onError = { showFallback = true },
            )
        }
        if (showFallback) PosterFallback(Modifier.matchParentSize(), fallbackTitle)
    }
}

@Composable
private fun PosterFallback(modifier: Modifier, fallbackTitle: String?) {
    val tokens = IrisTheme.tokens
    Column(
        modifier.padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painter = painterResource(if (tokens.isDark) R.drawable.iris_brand_mark_dark else R.drawable.iris_brand_mark_light),
            contentDescription = null,
            modifier = Modifier.size(32.dp),
            alpha = 0.72f,
        )
        if (!fallbackTitle.isNullOrBlank()) {
            Text(
                text = fallbackTitle,
                color = tokens.textSecondary,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}
