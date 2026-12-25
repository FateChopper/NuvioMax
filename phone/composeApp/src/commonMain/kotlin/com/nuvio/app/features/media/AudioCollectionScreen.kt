package com.nuvio.app.features.media

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioStatusModal
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.livetv.TwoColumns
import com.nuvio.app.foldable.rememberFoldGridState
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.action_delete
import nuvio.composeapp.generated.resources.media_chapter_of
import nuvio.composeapp.generated.resources.media_empty_tracks
import nuvio.composeapp.generated.resources.media_play
import nuvio.composeapp.generated.resources.media_playlist_delete
import nuvio.composeapp.generated.resources.media_playlist_delete_message
import nuvio.composeapp.generated.resources.media_resume
import nuvio.composeapp.generated.resources.media_save
import nuvio.composeapp.generated.resources.media_unsave
import org.jetbrains.compose.resources.stringResource

/** The songs of a concert, or the chapters of a book with the place it was left. */
@Composable
internal fun AudioCollectionScreen(collection: AudioCollection, onVideoSite: (url: String) -> Unit, onBack: () -> Unit) {
    val library by MediaRepository.library.collectAsStateWithLifecycle()
    val playing = playingId()
    val phone = rememberPhoneAudio()
    val onPhone = collection.id.startsWith(PhoneBookPrefix)
    val playlist = library.playlist(collection.id)
    var adding by remember { mutableStateOf<AudioTrack?>(null) }
    var deleting by remember { mutableStateOf(false) }
    NuvioStatusModal(
        title = stringResource(Res.string.media_playlist_delete, collection.title),
        message = stringResource(Res.string.media_playlist_delete_message),
        isVisible = deleting,
        destructive = true,
        confirmText = stringResource(Res.string.action_delete),
        dismissText = stringResource(Res.string.action_cancel),
        onConfirm = {
            deleting = false
            playlist?.let { MediaRepository.deletePlaylist(it.id) }
            onBack()
        },
        onDismiss = { deleting = false },
    )
    adding?.let { AddToPlaylistSheet(it, onDismiss = { adding = null }) }
    val tracks = if (collection.id.startsWith(Playlist.IdPrefix)) Load.Ready(playlist?.tracks.orEmpty()) else rememberLoad(collection.id to phone.takeIf { onPhone }) {
        if (onPhone) {
            phone.load().filter { it.isBook && PhoneBookPrefix + it.albumId == collection.id }.map(PhoneTrack::track)
        } else {
            MediaCatalog.tracks(collection)
        }
    }
    val progress = library.progressOf(collection.id)
    val saved = library.hasCollection(collection.id)
    val tokens = MaterialTheme.nuvio
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val twoColumns = maxWidth >= 600.dp
        val grid = rememberFoldGridState(maxWidth, fallbackColumns = 2)
        val perRow = if (twoColumns) 2 else 1
        NuvioScreen(Modifier.fillMaxSize()) {
            stickyHeader(key = "header") {
                NuvioScreenHeader(title = collection.title, onBack = onBack) {
                    if (playlist != null) {
                        IconButton(onClick = { deleting = true }) {
                            Icon(Icons.Rounded.Delete, stringResource(Res.string.media_playlist_delete, playlist.name), tint = tokens.colors.textPrimary)
                        }
                    } else IconButton(onClick = { MediaRepository.toggle(collection) }) {
                        Icon(
                            if (saved) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            stringResource(if (saved) Res.string.media_unsave else Res.string.media_save, collection.title),
                            tint = if (saved) tokens.colors.accent else tokens.colors.textPrimary,
                        )
                    }
                }
            }
            item(key = "about") {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                    Artwork(collection.artworkUrl, collection.kind, Modifier.size(120.dp).clip(RoundedCornerShape(16.dp)))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (collection.creator.isNotEmpty()) {
                            Text(collection.creator, color = tokens.colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                        }
                        if (collection.durationMs > 0) SourceNote(mediaTime(collection.durationMs))
                        if (progress != null) {
                            SourceNote(stringResource(Res.string.media_chapter_of, progress.chapter + 1, progress.chapters) + " · " + mediaTime(progress.positionMs))
                        }
                    }
                }
            }
            when (tracks) {
                Load.Loading -> item(key = "loading") { MediaLoading() }
                is Load.Failed -> item(key = "failed") { MediaFailed(tracks.retry) }
                is Load.Ready -> {
                    val items = tracks.items
                    if (items.isEmpty()) {
                        item(key = "empty") { MediaNote(stringResource(Res.string.media_empty_tracks)) }
                        return@NuvioScreen
                    }
                    item(key = "play") {
                        NuvioPrimaryButton(
                            text = stringResource(if (progress == null) Res.string.media_play else Res.string.media_resume),
                            onClick = {
                                CloudCopies.onPlay(collection)
                                if (collection.kind == AudioKind.Book) AudioPlayer.resume(collection, items) else playSongs(AudioQueue(items, collection), 0, onVideoSite)
                            },
                        )
                    }
                    if (collection.isFromArchive) item(key = "cloud") { CloudCopyRow(collection) }
                    items((items.size + perRow - 1) / perRow, key = { items[it * perRow].id }) { row ->
                        val cells = @Composable {
                            for (index in row * perRow until minOf((row + 1) * perRow, items.size)) {
                                TrackRow(
                                    track = items[index],
                                    playing = items[index].id == playing,
                                    number = index + 1,
                                    onRemove = playlist?.let { { MediaRepository.removeFromPlaylist(it.id, items[index].id) } },
                                    onAddToPlaylist = if (collection.kind == AudioKind.Book) null else ({ adding = items[index] }),
                                    onClick = {
                                        CloudCopies.onPlay(collection)
                                        playSongs(AudioQueue(items, collection), index, onVideoSite)
                                    },
                                )
                            }
                        }
                        if (twoColumns) TwoColumns(grid, cells) else cells()
                    }
                }
            }
        }
    }
}
