package com.nuvio.app.features.media

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.foldable.motion.movingItems
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.collections_editor_add_source
import nuvio.composeapp.generated.resources.media_addon_cloud_off
import nuvio.composeapp.generated.resources.media_addons
import nuvio.composeapp.generated.resources.media_albums
import nuvio.composeapp.generated.resources.media_cloud
import nuvio.composeapp.generated.resources.media_playlists
import nuvio.composeapp.generated.resources.media_recent
import org.jetbrains.compose.resources.stringResource

/** Keep discovery lazy. A large catalog starts a request only as its shelf enters the viewport. */
internal fun LazyListScope.musicHome(
    library: MediaLibrary,
    shelf: CloudShelf,
    connected: Boolean,
    onOpen: (AudioCollection) -> Unit,
    onCloud: () -> Unit,
    onAdd: () -> Unit,
    onManage: () -> Unit,
) {
    val recent = library.recent.filter { !library.losslessOnly || it.lossless }
    val lists = library.playlists.map { it.collection }
    val cloud = (shelf as? CloudShelf.Ready)?.collections.orEmpty().filter { !library.losslessOnly || it.lossless }
    val albums = library.collections.filter { it.kind == AudioKind.Music && (!library.losslessOnly || it.lossless) }
    val spotlight = (albums + cloud).firstOrNull { !it.artworkUrl.isNullOrBlank() }
    item("music-shortcuts") {
        ChipRow(spacing = 8.dp) {
            item { Chip(stringResource(Res.string.collections_editor_add_source), false, onClick = onAdd) }
            item { Chip(if (connected) stringResource(Res.string.media_cloud) else stringResource(Res.string.media_addon_cloud_off), false, onClick = onCloud) }
            if (library.addons.isNotEmpty()) item { Chip(stringResource(Res.string.media_addons), false, onClick = onManage) }
        }
    }
    if (recent.isNotEmpty()) item("music-quick-picks") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionTitle(stringResource(Res.string.media_recent))
            ChipRow(spacing = 10.dp) {
                val rows = if (recent.size > 3) 2 else 1
                val columns = recent.take(12).chunked(rows)
                movingItems(columns.size, key = { columns[it].first().id }) { column ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        columns[column].forEachIndexed { index, track ->
                            QuickPick(track) { playSongs(AudioQueue(recent), column * rows + index) }
                        }
                    }
                }
            }
        }
    }
    if (spotlight != null) item("music-featured") { FeaturedAlbum(spotlight) { onOpen(spotlight) } }
    coverRow("music-lists", Res.string.media_playlists, lists, library, onOpen)
    for (addon in library.addons.filterNot { it.books }) {
        for (catalog in addon.shelves.distinctBy { it.id }) {
            item("catalog:${addon.id.length}:${addon.id}:${catalog.id}") {
                CatalogRow(addon, catalog, library, onOpen)
            }
        }
    }
    coverRow("music-cloud", Res.string.media_cloud, cloud.take(24), library, onOpen)
    coverRow("music-saved", Res.string.media_albums, albums.take(24), library, onOpen)
}

@Composable
private fun QuickPick(track: AudioTrack, onClick: () -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    Row(Modifier.width(214.dp).clip(RoundedCornerShape(14.dp)).background(colors.surfaceCard)
        .clickable(onClick = onClick).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(track.artworkUrl, AudioKind.Music, Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)))
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(track.title, color = colors.textPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (track.artist.isNotBlank()) Text(track.artist, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun FeaturedAlbum(album: AudioCollection, onClick: () -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    val gradient = remember(colors) { Brush.horizontalGradient(listOf(colors.surfaceCard, colors.textPrimary.copy(alpha = 0.08f))) }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(gradient).clickable(onClick = onClick)
        .padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Artwork(album.artworkUrl, AudioKind.Music, Modifier.fillMaxWidth(.35f).widthIn(max = 180.dp).aspectRatio(1f).clip(RoundedCornerShape(14.dp)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (album.lossless) LosslessSign()
            Text(album.title, color = colors.textPrimary, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(album.creator, color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun CatalogRow(addon: MusicAddon, shelf: AddonShelf, library: MediaLibrary, onOpen: (AudioCollection) -> Unit) {
    val load = rememberLoad(addon to shelf) { MediaCatalog.shelf(addon, shelf) }
    val results = (load as? Load.Ready)?.items?.firstOrNull()
    val tracks = remember(results, library.losslessOnly) { results?.songs.orEmpty().filter { !library.losslessOnly || it.lossless } }
    val albums = remember(results, library.losslessOnly) { results?.collections.orEmpty().filter { !library.losslessOnly || it.lossless } }
    if (load is Load.Ready && tracks.isEmpty() && albums.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(shelf.name)
        if (shelf.name != addon.name) SourceNote(addon.name)
        when (load) {
            is Load.Failed -> MediaFailed(load.retry)
            Load.Loading -> Box(Modifier.fillMaxWidth().height(96.dp), Alignment.Center) { MediaLoading() }
            is Load.Ready -> ChipRow(spacing = 12.dp) {
                movingItems(albums, key = { "album=${it.id}" }) { album ->
                    CoverCard(album, library.hasCollection(album.id), { onOpen(album) }, Modifier.width(148.dp))
                }
                movingItems(tracks.size, key = { "song=${tracks[it].id}" }) { index ->
                    SongCard(tracks[index], onClick = { playSongs(AudioQueue(tracks), index) })
                }
            }
        }
    }
}
