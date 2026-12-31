package com.nuvio.app.features.media

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.foldable.motion.sinks
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_player_panel_sources
import nuvio.composeapp.generated.resources.media_downloads
import nuvio.composeapp.generated.resources.media_song_nowhere
import nuvio.composeapp.generated.resources.media_lossless
import nuvio.composeapp.generated.resources.media_on_phone
import nuvio.composeapp.generated.resources.media_songs
import org.jetbrains.compose.resources.stringResource

/** Open only on demand or after a failed retry. Never render a URL or any provider credentials. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicSourceSheet(song: AudioTrack, onDismiss: () -> Unit) {
    val profile = MediaRepository.profile
    val owner = MusicSources.session
    val known = remember(owner, song) { MusicSources.cached(song, manual = true).filterNot { it.offline } }
    val options = rememberLoad(owner to song) { MusicSources.choices(song, manual = true) }
    val sources = (options as? Load.Ready)?.items ?: known
    val playback by AudioPlayer.state.collectAsStateWithLifecycle()
    val current = playback?.takeUnless { it.failed }?.track
    val attempts by remember(owner) { MusicSources.attempts }.collectAsStateWithLifecycle()
    val playingCopy = current?.takeIf { it.isCatalogSong }?.let { attempts[it.url] }
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(contentPadding = SheetPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { SectionTitle(stringResource(Res.string.compose_player_panel_sources)) }
            item { SourceNote(listOf(song.title, song.artist).filter(String::isNotBlank).joinToString(" · ")) }
            if (DiscoveryCatalog.canCache(song)) item { DiscoveryStatus(song, allowSave = true) }
            items(sources) { source ->
                val track = source.track
                val name = when {
                    source.offline -> stringResource(Res.string.media_downloads)
                    source.provider != null -> source.provider
                    track.url.startsWith("content:") || track.url.startsWith("file:") -> stringResource(Res.string.media_on_phone)
                    else -> stringResource(Res.string.media_songs)
                }
                val quality = track.qualityLabel().ifBlank { if (track.lossless) stringResource(Res.string.media_lossless) else "" }
                SourceRow(name, quality, selected = current?.url == track.url || playingCopy?.trackId == track.id) {
                    if (owner === MusicSources.session && profile == MediaRepository.profile) AudioPlayer.chooseSource(song, track)
                    onDismiss()
                }
            }
            when (options) {
                is Load.Failed -> item { MediaFailed(options.retry) }
                Load.Loading -> item { MediaLoading() }
                is Load.Ready -> if (sources.isEmpty()) item { MediaNote(stringResource(Res.string.media_song_nowhere, song.title)) }
            }
        }
    }
}

@Composable
private fun SourceRow(name: String, quality: String, selected: Boolean, onPlay: () -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    Row(
        Modifier.fillMaxWidth().sinks().clip(RowShape)
            .background(if (selected) colors.accent.copy(alpha = 0.14f) else colors.surfaceCard)
            .clickable(role = Role.Button, onClick = onPlay).semantics { this.selected = selected }
            .heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (selected) Icons.Rounded.Check else Icons.Rounded.PlayArrow, null, Modifier.size(22.dp), tint = colors.accent)
        Column(Modifier.weight(1f)) {
            Text(name, color = colors.textPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (quality.isNotEmpty()) Text(quality, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
        }
    }
}
