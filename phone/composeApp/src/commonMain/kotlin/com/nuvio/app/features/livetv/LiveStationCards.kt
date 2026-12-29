package com.nuvio.app.features.livetv

import com.nuvio.app.foldable.motion.WordsTurn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioCardDepthSurface
import com.nuvio.app.core.ui.NuvioProgressBar
import com.nuvio.app.core.ui.NuvioShelfSection
import com.nuvio.app.core.ui.PosterLandscapeAspectRatio
import com.nuvio.app.core.ui.landscapePosterWidth
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioCardDepth
import com.nuvio.app.core.ui.posterCardClickable
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.features.collection.builtin.FolderPictures
import com.nuvio.app.features.collection.builtin.LocalCollectionLinks
import com.nuvio.app.features.collection.builtin.liveFolderId
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_on_now
import org.jetbrains.compose.resources.stringResource

/** A channel as a card between posters: its logo on a plate with how far its programme is, and below that what is on. */
@Composable
internal fun LiveStationCard(station: LiveStation, nowMs: Long, onClick: () -> Unit, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null) {
    val colors = MaterialTheme.nuvio.colors
    val corner = rememberPosterCardStyleUiState().cornerRadiusDp.dp
    val shape = RoundedCornerShape(corner)
    val name = remember(station) { station.name }
    val on = remember(station, nowMs) { station.on(nowMs) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(PosterLandscapeAspectRatio)
                .nuvioCardDepth(shape = shape, surface = NuvioCardDepthSurface.Posters)
                .clip(shape)
                .semantics { contentDescription = listOfNotNull(name, on?.title).joinToString() }
                .posterCardClickable(onClick, onLongClick, source = rememberLogoSource(station.channel, corner)),
        ) {
            ChannelLogo(
                station.channel,
                Modifier.fillMaxSize(),
                MaterialTheme.typography.headlineMedium,
                plate = remember(station, on) { plateOf(station, on) },
                margin = PaddingValues(horizontal = 26.dp, vertical = 20.dp),
            )
            if (on != null) {
                NuvioProgressBar(
                    progress = on.progress(nowMs),
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    height = 3.dp,
                    // On a logo, whatever its colour and the theme's.
                    fillColor = Color.White,
                )
            }
        }
        Text(
            name,
            Modifier.padding(top = 4.dp),
            color = colors.textPrimary,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        // Empty as well, so that the cards of a row are as tall as each other.
        WordsTurn(on?.title.orEmpty()) {
            Text(it, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The colours of what the channel shows, as its topic's tile has them. Null when that isn't known. */
internal fun plateOf(station: LiveStation, on: LiveTvProgramme?): Brush? {
    val about = on?.topics?.takeIf { it != 0 } ?: station.topics
    val topic = LiveTopic.entries.firstOrNull { it != LiveTopic.Country && about and it.bit != 0 } ?: return null
    val picture = FolderPictures[liveFolderId(topic)] ?: return null
    return Brush.linearGradient(listOf(lerp(picture.mid, picture.deep, 0.35f), picture.deep))
}

/** What is on now, on Home above the topics. [showTitle] is false where a theme has its own heading above both. */
@Composable
internal fun LiveTvOnNow(sectionPadding: Dp, showTitle: Boolean, modifier: Modifier = Modifier) {
    val onHome by LiveTvCollections.onHome.collectAsStateWithLifecycle()
    LiveStationRow(onHome.row, sectionPadding, if (showTitle) stringResource(Res.string.live_tv_on_now) else "", modifier)
}

@Composable
internal fun LiveStationRow(stations: List<LiveStation>, sectionPadding: Dp, title: String, modifier: Modifier = Modifier, onWatch: (LiveStation) -> Unit = rememberWatch()) {
    if (stations.isEmpty()) return
    val width = landscapePosterWidth(rememberPosterCardStyleUiState().widthDp)
    val now = rememberLiveTvNow()
    NuvioShelfSection(
        title = title,
        entries = stations,
        modifier = modifier,
        headerHorizontalPadding = sectionPadding,
        rowContentPadding = PaddingValues(horizontal = sectionPadding),
        key = { it.id },
    ) { station -> LiveStationCard(station, now, onClick = { onWatch(station) }, Modifier.width(width)) }
}

@Composable
internal fun rememberWatch(): (LiveStation) -> Unit {
    val links = LocalCollectionLinks.current
    return remember(links) { { station -> links?.watch?.invoke(station) } }
}
