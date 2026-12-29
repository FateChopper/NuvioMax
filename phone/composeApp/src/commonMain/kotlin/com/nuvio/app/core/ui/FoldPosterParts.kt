package com.nuvio.app.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.request.crossfade

internal val LocalFoldFeed = androidx.compose.runtime.staticCompositionLocalOf<LazyListState?> { null }
internal val LocalFoldShelf = androidx.compose.runtime.staticCompositionLocalOf<LazyListState?> { null }

@Composable
internal fun foldShelfImage(url: String, fallback: String? = null): Any {
    val context = coil3.compose.LocalPlatformContext.current
    val feed = LocalFoldFeed.current
    val row = LocalFoldShelf.current
    return remember(url, fallback, context) {
        // Sample once per image. Scroll transitions must never invalidate
        // existing cards or restart an in-flight download or decode.
        val moving = feed != null && androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {
            feed.isScrollInProgress || row?.isScrollInProgress == true
        }
        val backup = fallback?.takeIf { it.isNotBlank() && it != url }
        if (!moving && backup == null) return@remember url
        val request = coil3.request.ImageRequest.Builder(context).data(url)
        if (moving) request.crossfade(false)
        if (backup != null) {
            request.memoryCacheKeyExtras(
                mapOf(com.nuvio.app.core.poster.CustomPosterFallbackInterceptor.FALLBACK_URL_KEY to backup)
            )
        }
        request.build()
    }
}

// As high as with two lines of title, so a longer one that scrolls into view never moves
// what is below. The release line follows the title. Respect scaled system fonts.
@Composable
internal fun FoldPosterCaption(title: String, detail: String?) {
    val type = MaterialTheme.typography
    val high = with(LocalDensity.current) {
        val titleLines = type.titleSmall.lineHeight.toDp() * 2
        if (detail.isNullOrBlank()) titleLines else titleLines + 2.dp + type.bodySmall.lineHeight.toDp()
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp).heightIn(min = high),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!detail.isNullOrBlank()) {
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun FoldMissingArtwork(title: String) {
    val colors = MaterialTheme.colorScheme
    // Keep the fallback recognisable when a title moves between shelves.
    val accent = when (title.hashCode().and(3)) {
        0 -> colors.secondary
        1 -> colors.tertiary
        else -> colors.primary
    }
    Box(
        // Speak the title once, as the artwork would (screen readers and tests find a poster by its title).
        modifier = Modifier.fillMaxSize().clearAndSetSemantics { contentDescription = title }.drawWithCache {
            val wash = Brush.linearGradient(
                listOf(accent.copy(alpha = 0.28f), colors.surfaceContainerHigh, colors.surface),
            )
            onDrawBehind { drawRect(wash) }
        }.padding(10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = colors.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
