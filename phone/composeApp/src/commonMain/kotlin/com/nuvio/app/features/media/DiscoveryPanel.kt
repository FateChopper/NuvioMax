package com.nuvio.app.features.media

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.TorBoxMusicCache
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.media_addon_cloud_off
import nuvio.composeapp.generated.resources.media_discover_albums
import nuvio.composeapp.generated.resources.media_discover_automatic
import nuvio.composeapp.generated.resources.media_discover_cache
import nuvio.composeapp.generated.resources.media_discover_empty
import nuvio.composeapp.generated.resources.media_discover_failed
import nuvio.composeapp.generated.resources.media_discover_manual
import nuvio.composeapp.generated.resources.media_discover_off
import nuvio.composeapp.generated.resources.media_discover_origin
import nuvio.composeapp.generated.resources.media_discover_picks
import nuvio.composeapp.generated.resources.media_discover_queued
import nuvio.composeapp.generated.resources.media_discover_ready
import nuvio.composeapp.generated.resources.media_discover_retry
import nuvio.composeapp.generated.resources.media_discover_saving
import nuvio.composeapp.generated.resources.media_songs
import org.jetbrains.compose.resources.stringResource

/** Keep account switches and loading details local to Discover, outside the rest of Media. */
@Composable
private fun torBoxAvailable(): Boolean {
    val settings by DebridSettingsRepository.uiState.collectAsStateWithLifecycle()
    return remember(settings) { TorBoxMusicCache.connected() }
}

@Composable
internal fun DiscoverControls(automatic: Boolean, connect: () -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    val gradient = remember(colors) {
        Brush.horizontalGradient(listOf(colors.accent.copy(alpha = .14f), colors.surfaceCard))
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(gradient).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(Res.string.media_discover_origin),
            style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary,
        )
        if (torBoxAvailable()) {
            MediaSwitch(
                stringResource(Res.string.media_discover_cache),
                stringResource(Res.string.media_discover_automatic),
                automatic, MediaRepository::cacheDiscover,
            )
        } else {
            SourceNote(stringResource(Res.string.media_discover_off))
            MediaActionRow(Icons.Rounded.CloudQueue, stringResource(Res.string.media_addon_cloud_off), connect)
        }
    }
}

/** Empty and error states appear only when neither half of the catalog has results. */
internal fun LazyListScope.discoverResults(
    albums: Load<AudioCollection>,
    tracks: Load<AudioTrack>,
    library: MediaLibrary,
    searching: Boolean,
    open: (AudioCollection) -> Unit,
    connect: () -> Unit,
    show: (String, List<AudioTrack>) -> Unit,
) {
    item("discover-controls") { DiscoverControls(library.cacheDiscover, connect) }
    val covers = (albums as? Load.Ready)?.items.orEmpty()
    val songs = (tracks as? Load.Ready)?.items.orEmpty()
    coverRow("discover-albums", Res.string.media_discover_albums, covers, library, open)
    if (songs.isNotEmpty()) {
        item("discover-tracks") {
            SectionTitle(stringResource(if (searching) Res.string.media_songs else Res.string.media_discover_picks))
        }
        show("discover", songs)
    } else if (albums is Load.Loading || tracks is Load.Loading) {
        item("discover-loading") { MediaLoading() }
    } else if (covers.isEmpty()) {
        val failures = listOf(albums, tracks).filterIsInstance<Load.Failed>()
        item("discover-empty") {
            if (failures.isEmpty()) MediaNote(stringResource(Res.string.media_discover_empty))
            else MediaFailed { failures.forEach { it.retry() } }
        }
    }
}

@Composable
internal fun DiscoveryStatus(track: AudioTrack, allowSave: Boolean = false) {
    if (!DiscoveryCatalog.canCache(track) || !torBoxAvailable()) return
    val transfers by DiscoveryPlayback.transfers.collectAsStateWithLifecycle()
    val current = transfers
    val status = if (current == null) null else {
        val value by remember(current, track.url) { current.observe(track.url) }
            .collectAsStateWithLifecycle(initialValue = current.state(track.url))
        value
    }
    if (allowSave && (status == null || status == DiscoveryState.Failed)) {
        val label = if (status == null) Res.string.media_discover_manual else Res.string.media_discover_retry
        MediaActionRow(Icons.Rounded.CloudDownload, stringResource(label)) {
            DiscoveryPlayback.play(track, manual = true)
        }
        return
    }
    val label = when (status) {
        DiscoveryState.Saving -> Res.string.media_discover_saving
        DiscoveryState.Queued -> Res.string.media_discover_queued
        DiscoveryState.Saved -> Res.string.media_discover_ready
        DiscoveryState.Failed -> Res.string.media_discover_failed
        null -> return
    }
    val colors = MaterialTheme.nuvio.colors
    Text(
        stringResource(label), color = if (status == DiscoveryState.Saved) colors.accent else colors.textSecondary,
        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(vertical = 3.dp),
    )
}
