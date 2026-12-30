package com.nuvio.app.features.media

import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.foldable.motion.movingItems
import com.nuvio.app.foldable.motion.movingItem
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import com.nuvio.app.core.ui.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioBottomSheetActionRow
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.nuvio
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_player_panel_sources
import androidx.compose.material.icons.rounded.CloudQueue
import nuvio.composeapp.generated.resources.action_back
import nuvio.composeapp.generated.resources.media_download
import nuvio.composeapp.generated.resources.media_download_remove
import nuvio.composeapp.generated.resources.media_more_by
import nuvio.composeapp.generated.resources.media_more_by_none
import nuvio.composeapp.generated.resources.media_play_next
import nuvio.composeapp.generated.resources.media_playlist_add
import nuvio.composeapp.generated.resources.media_playlist_create
import nuvio.composeapp.generated.resources.media_playlist_name
import nuvio.composeapp.generated.resources.media_playlist_remove_song
import nuvio.composeapp.generated.resources.media_queue_add
import nuvio.composeapp.generated.resources.media_save_song
import nuvio.composeapp.generated.resources.media_unsave_song
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** All that can be done with [song]. With [onOpen] its artist's page is one of them, and with [onRemove] it can leave the playlist it is shown in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SongSheet(song: AudioTrack, onDismiss: () -> Unit, onOpen: ((AudioCollection) -> Unit)? = null, onRemove: (() -> Unit)? = null) {
    val library by MediaRepository.library.collectAsStateWithLifecycle()
    var listing by rememberSaveable { mutableStateOf(false) }
    var sources by remember(song.url) { mutableStateOf(false) }
    if (sources) return MusicSourceSheet(song, onDismiss)
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        if (listing) PlaylistChoices(library, song, onBack = { listing = false }, onDone = onDismiss)
        else SongActions(library, song, onPlaylists = { listing = true }, onDismiss, onOpen, onRemove, { sources = true })
    }
}

@Composable
private fun SongActions(
    library: MediaLibrary,
    song: AudioTrack,
    onPlaylists: () -> Unit,
    onDone: () -> Unit,
    onOpen: ((AudioCollection) -> Unit)?,
    onRemove: (() -> Unit)?,
    onSources: () -> Unit,
) {
    val player by AudioPlayer.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var looking by remember { mutableStateOf(false) }
    val action = @Composable { icon: ImageVector, text: String, act: () -> Unit ->
        NuvioBottomSheetActionRow(text, onClick = {
            act()
            onDone()
        }, icon = icon)
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
        movingItem(key = "song") {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Artwork(song.artworkUrl, AudioKind.Music, Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)))
                Column {
                    SectionTitle(song.title)
                    if (song.artist.isNotEmpty()) SourceNote(song.artist)
                }
            }
        }
        if (!song.isStation && !song.isEpisode) movingItem(key = "sources") {
            NuvioBottomSheetActionRow(stringResource(Res.string.compose_player_panel_sources), onSources, icon = Icons.Rounded.CloudQueue)
        }
        if (player?.isSpoken == false && player?.track?.id != song.id && song.isSound) {
            movingItem(key = "next") { action(Icons.AutoMirrored.Rounded.PlaylistPlay, stringResource(Res.string.media_play_next)) { AudioPlayer.enqueue(song, last = false) } }
            movingItem(key = "last") { action(Icons.AutoMirrored.Rounded.QueueMusic, stringResource(Res.string.media_queue_add)) { AudioPlayer.enqueue(song, last = true) } }
        }
        movingItem(key = "save") {
            val saved = library.hasSong(song.id)
            action(if (saved) Icons.Rounded.Star else Icons.Rounded.StarBorder, stringResource(if (saved) Res.string.media_unsave_song else Res.string.media_save_song)) { MediaRepository.toggle(song) }
        }
        movingItem(key = "playlist") { NuvioBottomSheetActionRow(stringResource(Res.string.media_playlist_add), onPlaylists, icon = Icons.AutoMirrored.Rounded.PlaylistAdd) }
        val kept = library.download(song.id) != null
        if (kept || AudioDownloads.canKeep(song)) movingItem(key = "download") {
            action(if (kept) Icons.Rounded.Delete else Icons.Rounded.Download, stringResource(if (kept) Res.string.media_download_remove else Res.string.media_download)) {
                if (kept) AudioDownloads.remove(listOf(song)) else AudioDownloads.add(listOf(song))
            }
        }
        if (onOpen != null && song.artist.isNotEmpty()) movingItem(key = "artist") {
            NuvioBottomSheetActionRow(stringResource(Res.string.media_more_by, song.artist), icon = Icons.Rounded.Person, onClick = {
                if (!looking) scope.launch {
                    looking = true
                    val artist = MediaCatalog.artist(song.artist)
                    looking = false
                    if (artist == null) return@launch NuvioToastController.show(getString(Res.string.media_more_by_none, song.artist))
                    onDone()
                    onOpen(artist)
                }
            })
        }
        onRemove?.let { movingItem(key = "remove") { action(Icons.Rounded.Close, stringResource(Res.string.media_playlist_remove_song), it) } }
    }
}

/** The playlists [song] can go to, or a new one for it. */
@Composable
private fun PlaylistChoices(library: MediaLibrary, song: AudioTrack, onBack: () -> Unit, onDone: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val create = {
        if (name.isNotBlank()) {
            MediaRepository.createPlaylist(name, song)
            onDone()
        }
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
        movingItem(key = "title") {
            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(Res.string.action_back), tint = MaterialTheme.nuvio.colors.textPrimary) }
                SectionTitle(stringResource(Res.string.media_playlist_add))
            }
        }
        movingItems(library.playlists, key = { it.id }) { playlist ->
            NuvioBottomSheetActionRow(playlist.name, icon = Icons.AutoMirrored.Rounded.QueueMusic, onClick = {
                MediaRepository.addToPlaylist(playlist.id, song)
                onDone()
            })
        }
        movingItem(key = "name") {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) { NuvioInputField(name, { name = it }, stringResource(Res.string.media_playlist_name), onSearch = create) }
        }
        if (name.isNotBlank()) movingItem(key = "create") { NuvioBottomSheetActionRow(stringResource(Res.string.media_playlist_create, name.trim()), create, icon = Icons.AutoMirrored.Rounded.PlaylistAdd) }
    }
}
