package com.nuvio.app.features.media

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
    val options = rememberLoad(profile to song.url) { MusicSources.choices(song) }
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(contentPadding = SheetPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { SectionTitle(stringResource(Res.string.compose_player_panel_sources)) }
            item { SourceNote(listOf(song.title, song.artist).filter(String::isNotBlank).joinToString(" · ")) }
            when (options) {
                is Load.Failed -> item { MediaFailed(options.retry) }
                Load.Loading -> item { MediaLoading() }
                is Load.Ready -> {
                    if (options.items.isEmpty()) item { MediaNote(stringResource(Res.string.media_song_nowhere, song.title)) }
                    items(options.items) { source ->
                        val track = source.track
                        val name = when {
                            source.offline -> stringResource(Res.string.media_downloads)
                            source.provider != null -> source.provider
                            track.url.startsWith("content:") || track.url.startsWith("file:") -> stringResource(Res.string.media_on_phone)
                            else -> stringResource(Res.string.media_songs)
                        }
                        val quality = track.qualityLabel().ifBlank { if (track.lossless) stringResource(Res.string.media_lossless) else "" }
                        MediaActionRow(Icons.Rounded.PlayArrow, listOf(name, quality).filter(String::isNotBlank).joinToString(" · ")) {
                            if (profile == MediaRepository.profile) AudioPlayer.chooseSource(song, track)
                            onDismiss()
                        }
                    }
                }
            }
        }
    }
}
