package com.nuvio.app.features.media

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SmartDisplay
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.nuvio
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.media_next
import nuvio.composeapp.generated.resources.media_playlist_add
import nuvio.composeapp.generated.resources.media_previous
import nuvio.composeapp.generated.resources.media_save
import nuvio.composeapp.generated.resources.media_site_close
import nuvio.composeapp.generated.resources.media_unsave
import nuvio.composeapp.generated.resources.media_up_next
import nuvio.composeapp.generated.resources.media_youtube_song_open
import nuvio.composeapp.generated.resources.media_youtube_song_refused
import org.jetbrains.compose.resources.stringResource

/** YouTube's own player with our title, buttons and list around it. Nothing is laid over the video. */
@Composable
internal fun SongVideoScreen(startUrl: String, onClose: () -> Unit) {
    val library by MediaRepository.library.collectAsStateWithLifecycle()
    val songs = remember(startUrl) {
        val id = startUrl.removePrefix("$YouTubeSongScheme://")
        // Android may have ended the app since. The song itself is still known then.
        YouTubeQueue.songs.takeIf { all -> all.any { it.youTubeId == id } } ?: listOf(library.songs.firstOrNull { it.youTubeId == id } ?: youTubeSong(id, "YouTube"))
    }
    var current by rememberSaveable(startUrl) { mutableStateOf(startUrl) }
    val index = songs.indexOfFirst { it.url == current }.coerceAtLeast(0)
    val song = songs[index]
    var refused by remember(song.id) { mutableStateOf(false) }
    // The site's own page, for a song whose owner lets it play only there.
    var onSite by rememberSaveable(song.id) { mutableStateOf(false) }
    if (onSite) return SitePage("${YouTube.Home}watch?v=${song.youTubeId}", onClose = { onSite = false })
    var adding by remember { mutableStateOf<AudioTrack?>(null) }
    adding?.let { AddToPlaylistSheet(it, onDismiss = { adding = null }) }
    val open = { to: Int -> songs.getOrNull(to)?.let { current = it.url } }
    val tokens = MaterialTheme.nuvio
    val video = @Composable { modifier: Modifier ->
        Box(modifier.background(Color.Black)) {
            if (refused) {
                Column(Modifier.align(Alignment.Center).padding(12.dp), Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(Res.string.media_youtube_song_refused), color = Color.White, style = MaterialTheme.typography.bodyMedium)
                    MediaActionRow(Icons.Rounded.SmartDisplay, stringResource(Res.string.media_youtube_song_open)) { onSite = true }
                }
            } else {
                SongVideo(song.youTubeId.orEmpty(), library.blockAds, onEnded = { open(index + 1) }, onRefused = { refused = true }, Modifier.fillMaxSize())
            }
        }
    }
    val list = @Composable { modifier: Modifier ->
        LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item(key = "song") {
                Text(song.title, color = tokens.colors.textPrimary, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (song.artist.isNotEmpty()) SourceNote(song.artist)
            }
            item(key = "buttons") {
                val saved = library.hasSong(song.id)
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                    SongButton(Icons.Rounded.SkipPrevious, stringResource(Res.string.media_previous), index > 0) { open(index - 1) }
                    SongButton(if (saved) Icons.Rounded.Star else Icons.Rounded.StarBorder, stringResource(if (saved) Res.string.media_unsave else Res.string.media_save, song.title)) {
                        MediaRepository.toggle(song)
                    }
                    SongButton(Icons.AutoMirrored.Rounded.PlaylistAdd, stringResource(Res.string.media_playlist_add)) { adding = song }
                    SongButton(Icons.Rounded.SkipNext, stringResource(Res.string.media_next), index < songs.lastIndex) { open(index + 1) }
                }
            }
            if (songs.size > 1) {
                item(key = "up-next") { SectionTitle(stringResource(Res.string.media_up_next)) }
                itemsIndexed(songs, key = { _, it -> it.id }) { place, it -> TrackRow(it, playing = place == index, onClick = { open(place) }) }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(tokens.colors.background).windowInsetsPadding(WindowInsets.safeDrawing)) {
        val wide = maxWidth >= 600.dp && maxWidth > maxHeight * 0.9f
        Column(Modifier.fillMaxSize()) {
            IconButton(onClose) { Icon(Icons.Rounded.Close, stringResource(Res.string.media_site_close, "YouTube"), tint = tokens.colors.textPrimary) }
            if (wide) {
                // Halves, so that a fold in the middle runs between them.
                Row(Modifier.weight(1f)) {
                    Box(Modifier.weight(1f).padding(16.dp)) { video(Modifier.fillMaxWidth().aspectRatio(16f / 9)) }
                    list(Modifier.weight(1f))
                }
            } else {
                video(Modifier.fillMaxWidth().aspectRatio(16f / 9))
                list(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SongButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    IconButton(onClick, enabled = enabled) { Icon(icon, label, tint = if (enabled) colors.textPrimary else colors.textMuted) }
}

/** YouTube's player for [videoId]. It stops while the app is not in front, as YouTube asks of apps. */
@Composable
internal expect fun SongVideo(videoId: String, blockAds: Boolean, onEnded: () -> Unit, onRefused: () -> Unit, modifier: Modifier)
