package com.nuvio.app.features.media

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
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
import nuvio.composeapp.generated.resources.media_playlist_add
import nuvio.composeapp.generated.resources.media_playlist_create
import nuvio.composeapp.generated.resources.media_playlist_name
import org.jetbrains.compose.resources.stringResource

/** Puts [song] in a playlist, or in a new one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddToPlaylistSheet(song: AudioTrack, onDismiss: () -> Unit) {
    val library by MediaRepository.library.collectAsStateWithLifecycle()
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        PlaylistChoice(library.playlists, song, onDismiss)
    }
}

@Composable
private fun PlaylistChoice(playlists: List<Playlist>, song: AudioTrack, onDone: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val create = {
        if (name.isNotBlank()) {
            MediaRepository.createPlaylist(name, song)
            onDone()
        }
    }
    LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "title") { SectionTitle(stringResource(Res.string.media_playlist_add)) }
        item(key = "song") { SourceNote(song.title) }
        item(key = "name") { NuvioInputField(name, { name = it }, stringResource(Res.string.media_playlist_name), onSearch = create) }
        if (name.isNotBlank()) item(key = "create") {
            MediaActionRow(Icons.AutoMirrored.Rounded.PlaylistAdd, stringResource(Res.string.media_playlist_create, name.trim()), create)
        }
        items(playlists, key = { it.id }) { playlist ->
            MediaActionRow(Icons.AutoMirrored.Rounded.QueueMusic, playlist.name) {
                MediaRepository.addToPlaylist(playlist.id, song)
                onDone()
            }
        }
    }
}
