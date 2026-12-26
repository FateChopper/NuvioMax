package com.nuvio.app.features.media

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.media_download
import nuvio.composeapp.generated.resources.media_download_remove
import nuvio.composeapp.generated.resources.media_play_next
import nuvio.composeapp.generated.resources.media_playlist_add
import nuvio.composeapp.generated.resources.media_playlist_create
import nuvio.composeapp.generated.resources.media_playlist_name
import nuvio.composeapp.generated.resources.media_queue_add
import org.jetbrains.compose.resources.stringResource

/** All that can be done with [song]: in the queue, on the phone, and in a playlist or a new one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddToPlaylistSheet(song: AudioTrack, onDismiss: () -> Unit) {
    val library by MediaRepository.library.collectAsStateWithLifecycle()
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        SongChoices(library, song, onDismiss)
    }
}

@Composable
private fun SongChoices(library: MediaLibrary, song: AudioTrack, onDone: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val create = {
        if (name.isNotBlank()) {
            MediaRepository.createPlaylist(name, song)
            onDone()
        }
    }
    val player by AudioPlayer.state.collectAsStateWithLifecycle()
    val kept = library.download(song.id) != null
    LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "song") {
            SectionTitle(song.title)
            if (song.artist.isNotEmpty()) SourceNote(song.artist)
        }
        if (player?.isSpoken == false && player?.track?.id != song.id && song.isSound) {
            item(key = "next") {
                MediaActionRow(Icons.AutoMirrored.Rounded.PlaylistPlay, stringResource(Res.string.media_play_next)) {
                    AudioPlayer.enqueue(song, last = false)
                    onDone()
                }
            }
            item(key = "last") {
                MediaActionRow(Icons.AutoMirrored.Rounded.QueueMusic, stringResource(Res.string.media_queue_add)) {
                    AudioPlayer.enqueue(song, last = true)
                    onDone()
                }
            }
        }
        if (kept || AudioDownloads.canKeep(song)) item(key = "download") {
            MediaActionRow(if (kept) Icons.Rounded.Delete else Icons.Rounded.Download, stringResource(if (kept) Res.string.media_download_remove else Res.string.media_download)) {
                if (kept) AudioDownloads.remove(listOf(song)) else AudioDownloads.add(listOf(song))
                onDone()
            }
        }
        item(key = "title") { SectionTitle(stringResource(Res.string.media_playlist_add)) }
        item(key = "name") { NuvioInputField(name, { name = it }, stringResource(Res.string.media_playlist_name), onSearch = create) }
        if (name.isNotBlank()) item(key = "create") {
            MediaActionRow(Icons.AutoMirrored.Rounded.PlaylistAdd, stringResource(Res.string.media_playlist_create, name.trim()), create)
        }
        items(library.playlists, key = { it.id }) { playlist ->
            MediaActionRow(Icons.AutoMirrored.Rounded.QueueMusic, playlist.name) {
                MediaRepository.addToPlaylist(playlist.id, song)
                onDone()
            }
        }
    }
}
