package com.nuvio.app.features.media

import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.foldable.motion.movingItems
import com.nuvio.app.foldable.motion.movingItem
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import com.nuvio.app.core.ui.IconButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioStatusModal
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.cloud.CloudLibraryRepository
import com.nuvio.app.features.livetv.TwoColumns
import com.nuvio.app.features.p2p.P2pSettingsRepository
import com.nuvio.app.foldable.rememberFoldGridState
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.action_delete
import nuvio.composeapp.generated.resources.media_albums
import nuvio.composeapp.generated.resources.media_count_chapters
import nuvio.composeapp.generated.resources.media_count_episodes
import nuvio.composeapp.generated.resources.media_count_songs
import nuvio.composeapp.generated.resources.media_book_missing
import nuvio.composeapp.generated.resources.media_download_all
import nuvio.composeapp.generated.resources.media_download_remove
import nuvio.composeapp.generated.resources.media_empty_tracks
import nuvio.composeapp.generated.resources.media_p2p_loading
import nuvio.composeapp.generated.resources.media_play
import nuvio.composeapp.generated.resources.media_playlist_delete
import nuvio.composeapp.generated.resources.media_playlist_delete_message
import nuvio.composeapp.generated.resources.media_resume
import nuvio.composeapp.generated.resources.media_save
import nuvio.composeapp.generated.resources.media_shuffle
import nuvio.composeapp.generated.resources.media_unsave
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.foldable.motion.sinks

/** The songs of an album, artist or concert, or the chapters of a book or episodes of a podcast with the place it was left. */
@Composable
internal fun AudioCollectionScreen(collection: AudioCollection, onOpen: (AudioCollection) -> Unit, onBack: () -> Unit) {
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
    adding?.let { song ->
        SongSheet(song, onDismiss = { adding = null }, onOpen = onOpen.takeUnless { collection.id.startsWith(AppleCatalog.ArtistPrefix) }, onRemove = playlist?.let { { MediaRepository.removeFromPlaylist(it.id, song.id) } })
    }
    val isP2p = collection.id.startsWith(P2pAudio.IdPrefix)
    val p2p by P2pSettingsRepository.uiState.collectAsStateWithLifecycle()
    val answer = if (collection.id.startsWith(Playlist.IdPrefix)) Load.Ready(playlist?.tracks.orEmpty()) else if (isP2p && !p2p.p2pEnabled) null else rememberLoad(Triple(collection.id, phone.takeIf { onPhone }, library.losslessOnly)) {
        if (onPhone) {
            phone.load().filter { it.isBook && PhoneBookPrefix + it.albumId == collection.id }.map(PhoneTrack::track)
        } else {
            val fetched = MediaCatalog.tracks(collection)
            if (library.losslessOnly && collection.id.startsWith(DiscoveryCatalog.IdPrefix)) fetched.filter { it.lossless } else fetched
        }
    }
    val albums = if (collection.id.startsWith(AppleCatalog.ArtistPrefix)) rememberLoad("albums" to collection.id) { MediaCatalog.albums(collection) } else null
    val tracks = remember(answer, library.downloads, collection.id) {
        when {
            // Look for a local copy of the collection only if its catalogue was unavailable.
            answer == null || answer is Load.Failed -> {
                val kept = library.downloads.mapNotNull { if (it.source?.id == collection.id) it.track else null }
                if (kept.isEmpty()) answer else Load.Ready(kept)
            }
            // Keep the address of the downloaded file even when the catalogue link changes.
            answer is Load.Ready && library.downloads.isNotEmpty() -> Load.Ready(answer.items.map { song ->
                library.download(song.id)?.takeIf { it.done }?.track ?: song
            })
            else -> answer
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
            movingItem(key = "about") {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                    Artwork(collection.artworkUrl, collection.kind, Modifier.size(120.dp).clip(RoundedCornerShape(16.dp)))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (collection.creator.isNotEmpty()) {
                            Text(collection.creator, color = tokens.colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                        }
                        val known = (tracks as? Load.Ready)?.items.orEmpty()
                        val length = collection.durationMs.takeIf { it > 0 } ?: known.takeIf { all -> all.isNotEmpty() && all.all { it.durationMs > 0 } }?.sumOf { it.durationMs }
                        val count = known.size.takeIf { it > 1 }?.let { pluralStringResource(collection.kind.words, it, it) }
                        listOfNotNull(count, length?.let(::mediaTime)).takeIf { it.isNotEmpty() }?.let { SourceNote(it.joinToString(" · ")) }
                        // Of an album with one MP3 bonus song, the rest is still lossless, so each song says it for itself.
                        if (known.isNotEmpty() && known.all { it.isLossless }) LosslessSign()
                        if (progress != null) {
                            SourceNote(progress.place())
                        }
                    }
                }
            }
            if (isP2p) movingItem(key = "p2p") { P2pSwitch() }
            when (tracks) {
                null -> Unit
                Load.Loading -> {
                    movingItem(key = "loading") { MediaLoading() }
                    if (isP2p) movingItem(key = "p2p-loading") { SourceNote(stringResource(Res.string.media_p2p_loading)) }
                }
                is Load.Failed -> movingItem(key = "failed") { MediaFailed(tracks.retry) }
                is Load.Ready -> {
                    val items = tracks.items
                    if (items.isEmpty()) {
                        val missingBook = collection.id.startsWith(AppleCatalog.BookPrefix)
                        movingItem(key = "empty") { MediaNote(stringResource(if (missingBook) Res.string.media_book_missing else Res.string.media_empty_tracks)) }
                        return@NuvioScreen
                    }
                    movingItem(key = "play") {
                        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                            NuvioPrimaryButton(
                                text = stringResource(if (progress == null) Res.string.media_play else Res.string.media_resume),
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    CloudCopies.onPlay(collection)
                                    if (collection.kind.isSpoken) AudioPlayer.resume(collection, items) else playSongs(AudioQueue(items, collection), 0, shuffle = false, goOn = true)
                                },
                            )
                            if (!collection.kind.isSpoken && items.size > 1) SquareButton(Icons.Rounded.Shuffle, stringResource(Res.string.media_shuffle)) {
                                CloudCopies.onPlay(collection)
                                playSongs(AudioQueue(items, collection), items.indices.random(), shuffle = true, goOn = true)
                            }
                            // Hundreds of episodes are nobody's wish.
                            if (collection.kind != AudioKind.Podcast) DownloadAllButton(items, collection, library)
                        }
                    }
                    if (collection.isFromArchive) movingItem(key = "cloud") { CloudCopyRow(collection) }
                    movingItems((items.size + perRow - 1) / perRow, key = { items[it * perRow].id }, contentType = { "track" }) { row ->
                        val cells = @Composable {
                            for (index in row * perRow until minOf((row + 1) * perRow, items.size)) {
                                TrackRow(
                                    track = items[index],
                                    playing = items[index].id == playing,
                                    number = if (collection.kind == AudioKind.Podcast) null else index + 1,
                                    saved = library.hasSong(items[index].id),
                                    onMore = if (collection.kind.isSpoken) null else ({ adding = items[index] }),
                                    onDownload = rememberDownloadToggle(items[index], collection),
                                    onClick = {
                                        CloudCopies.onPlay(collection)
                                        // An episode goes on where it was left.
                                        if (progress?.track?.id == items[index].id) AudioPlayer.resume(collection, items)
                                        else playSongs(AudioQueue(items, collection), index)
                                    },
                                )
                            }
                        }
                        if (twoColumns) TwoColumns(grid, cells) else cells()
                    }
                    coverRow("albums", Res.string.media_albums, (albums as? Load.Ready)?.items.orEmpty(), library, onOpen)
                }
            }
        }
    }
}

/** Keeps on the phone what may be kept of a book or an album. Not shown when that is nothing. */
@Composable
private fun DownloadAllButton(tracks: List<AudioTrack>, source: AudioCollection, library: MediaLibrary) {
    val cloud by CloudLibraryRepository.uiState.collectAsStateWithLifecycle()
    val able = remember(tracks, cloud) { tracks.filter(AudioDownloads::canKeep) }
    val kept = remember(tracks, library.downloads) { tracks.filter { library.download(it.id) != null } }
    val remove = rememberDownloadRemoval(kept, source.title)
    when {
        able.isEmpty() && kept.isEmpty() -> Unit
        kept.isNotEmpty() && kept.size >= able.size -> SquareButton(Icons.Rounded.Delete, stringResource(Res.string.media_download_remove), remove)
        else -> SquareButton(Icons.Rounded.Download, stringResource(Res.string.media_download_all)) { AudioDownloads.add(able, source) }
    }
}

/** As high as the button next to it. */
@Composable
private fun SquareButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    Box(Modifier.size(52.dp).sinks().clip(RowShape).background(colors.surfaceCard).clickable(role = Role.Button, onClick = onClick), Alignment.Center) { Icon(icon, label, tint = colors.textPrimary) }
}

private val AudioKind.words: PluralStringResource
    get() = when (this) {
        AudioKind.Music -> Res.plurals.media_count_songs
        AudioKind.Book -> Res.plurals.media_count_chapters
        AudioKind.Podcast -> Res.plurals.media_count_episodes
    }
