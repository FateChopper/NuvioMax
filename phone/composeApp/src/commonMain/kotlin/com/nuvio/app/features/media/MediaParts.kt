package com.nuvio.app.features.media

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import com.nuvio.app.core.ui.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.NuvioStatusModal
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.features.cloud.CloudLibraryRepository
import com.nuvio.app.features.player.PageLoading
import com.nuvio.app.features.settings.SettingsSwitchRow
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.nuvio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.action_remove
import nuvio.composeapp.generated.resources.media_chapter_of
import nuvio.composeapp.generated.resources.media_download_coming
import nuvio.composeapp.generated.resources.media_download_done
import nuvio.composeapp.generated.resources.media_download_failed
import nuvio.composeapp.generated.resources.media_download_one
import nuvio.composeapp.generated.resources.media_download_remove_about
import nuvio.composeapp.generated.resources.media_download_remove_ask
import nuvio.composeapp.generated.resources.media_download_remove_one
import nuvio.composeapp.generated.resources.media_failed
import nuvio.composeapp.generated.resources.media_phone_allow
import nuvio.composeapp.generated.resources.media_phone_question
import nuvio.composeapp.generated.resources.media_song_more
import nuvio.composeapp.generated.resources.media_lossless
import nuvio.composeapp.generated.resources.media_more_of
import nuvio.composeapp.generated.resources.media_queue_remove
import nuvio.composeapp.generated.resources.media_save
import nuvio.composeapp.generated.resources.media_saved
import nuvio.composeapp.generated.resources.media_try_again
import nuvio.composeapp.generated.resources.media_unsave
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.foldable.motion.sinks

internal val RowShape = RoundedCornerShape(16.dp)
private val ArtShape = RoundedCornerShape(10.dp)
private val CoverShape = RoundedCornerShape(16.dp)

@Composable
internal fun SectionTitle(text: String, modifier: Modifier = Modifier) = Text(
    text = text,
    modifier = modifier.semantics { heading() },
    color = MaterialTheme.nuvio.colors.textPrimary,
    style = MaterialTheme.typography.titleMedium,
    fontWeight = FontWeight.SemiBold,
)

/** Where a list comes from. */
@Composable
internal fun SourceNote(text: String) = Text(text, color = MaterialTheme.nuvio.colors.textMuted, style = MaterialTheme.typography.bodySmall)

/** Why there is nothing to list. */
@Composable
internal fun MediaNote(text: String) = Text(
    text = text,
    modifier = Modifier.padding(vertical = 16.dp),
    color = MaterialTheme.nuvio.colors.textSecondary,
    style = MaterialTheme.typography.bodyLarge,
)

@Composable
internal fun MediaLoading() = Box(Modifier.fillMaxWidth().padding(48.dp), Alignment.Center) {
    PageLoading()
}

@Composable
internal fun MediaFailed(onRetry: () -> Unit) = Column {
    MediaNote(stringResource(Res.string.media_failed))
    NuvioPrimaryButton(text = stringResource(Res.string.media_try_again), onClick = onRetry)
}

@Composable
internal fun PhoneQuestion(onAllow: () -> Unit) = Column {
    MediaNote(stringResource(Res.string.media_phone_question))
    NuvioPrimaryButton(text = stringResource(Res.string.media_phone_allow), onClick = onAllow)
}

@Composable
internal fun MediaActionRow(icon: ImageVector, text: String, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Row(
        Modifier.fillMaxWidth().sinks().clip(RowShape).background(tokens.colors.surfaceCard).clickable(onClick = onClick).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = tokens.colors.accent)
        Text(
            text = text,
            color = tokens.colors.textPrimary,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun MediaSwitch(title: String, about: String, checked: Boolean, onChange: (Boolean) -> Unit) =
    Box(Modifier.fillMaxWidth().clip(RowShape).background(MaterialTheme.nuvio.colors.surfaceCard)) {
        SettingsSwitchRow(title = title, description = about, checked = checked, isTablet = false, onCheckedChange = onChange)
    }

/** The picture of a song or book, over a sign that shows until it has loaded, or for good when there is none. */
@Composable
internal fun Artwork(url: String?, kind: AudioKind, modifier: Modifier = Modifier, large: Boolean = false) =
    Artwork(
        if (large) url else url?.let(::smallPicture),
        when (kind) {
            AudioKind.Music -> Icons.Rounded.MusicNote
            AudioKind.Book -> Icons.AutoMirrored.Rounded.MenuBook
            AudioKind.Podcast -> Icons.Rounded.Podcasts
        },
        modifier,
    )

/** Apple makes a picture in any size its address asks for, and a list has no use for the pixels of the player. */
internal fun smallPicture(url: String): String = if ("mzstatic.com/" in url) url.replace("/600x600bb.", "/300x300bb.") else url

/** The word for what a list of this kind holds. */
internal fun AudioKind.word(music: StringResource, book: StringResource, podcast: StringResource): StringResource = when (this) {
    AudioKind.Music -> music
    AudioKind.Book -> book
    AudioKind.Podcast -> podcast
}

@Composable
private fun Artwork(url: String?, sign: ImageVector, modifier: Modifier) {
    val tokens = MaterialTheme.nuvio
    var loaded by remember(url) { mutableStateOf(false) }
    Box(modifier.background(tokens.colors.surfaceElevated), Alignment.Center) {
        if (!loaded) Icon(sign, contentDescription = null, tint = tokens.colors.textMuted)
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                onSuccess = { loaded = true },
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
internal fun SaveButton(name: String, saved: Boolean, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    IconButton(onClick) {
        Icon(
            if (saved) Icons.Rounded.Star else Icons.Rounded.StarBorder,
            stringResource(if (saved) Res.string.media_unsave else Res.string.media_save, name),
            tint = if (saved) tokens.colors.accent else tokens.colors.textSecondary,
        )
    }
}

/** A song, or with a [number] a part of the concert or book that is open. With [onMore], all else there is to do is in its menu. */
@Composable
internal fun TrackRow(
    track: AudioTrack,
    playing: Boolean,
    onClick: () -> Unit,
    number: Int? = null,
    saved: Boolean = false,
    onSave: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
    onMore: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null,
) {
    val tokens = MaterialTheme.nuvio
    val download = rememberDownload(track.id)
    val missing by remember(track.id) { SongStart.missing.map { track.id in it }.distinctUntilChanged() }.collectAsStateWithLifecycle(track.id in SongStart.missing.value)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (missing) 0.5f else 1f)
            .clip(RowShape)
            .background(tokens.colors.surfaceCard)
            .then(if (playing) Modifier.border(2.dp, tokens.colors.accent, RowShape) else Modifier)
            .combinedClickable(
                onLongClickLabel = onMore?.let { stringResource(Res.string.media_song_more) },
                onLongClick = onMore,
                onClick = onClick,
            )
            .semantics { selected = playing }
            .padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = if (onSave == null && onRemove == null && onDownload == null && onMore == null) 16.dp else 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (number == null) {
            Artwork(track.artworkUrl, AudioKind.Music, Modifier.size(52.dp).clip(ArtShape))
        } else {
            Box(Modifier.width(36.dp).padding(vertical = 10.dp), Alignment.Center) {
                Text(number.toString(), color = tokens.colors.textMuted, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = track.title,
                color = if (playing) tokens.colors.accent else tokens.colors.textPrimary,
                style = MaterialTheme.typography.titleSmall,
                maxLines = if (number == null) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            val time = track.durationMs.takeIf { it > 0 }?.let(::mediaTime)
            val second = listOfNotNull(track.artist.takeIf { number == null && it.isNotEmpty() }, time).joinToString(" · ")
            val lossless = track.isLossless
            if (second.isNotEmpty() || lossless) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (lossless) LosslessSign()
                if (second.isNotEmpty()) SecondLine(second)
            }
        }
        if (onMore != null && saved) Icon(Icons.Rounded.Star, stringResource(Res.string.media_saved), Modifier.size(18.dp), tint = tokens.colors.accent)
        if (onDownload == null && download != null) DownloadSign(download)
        onDownload?.let { DownloadButton(track, it) }
        if (onMore == null) onSave?.let { SaveButton(track.title, saved, it) }
        onRemove?.let {
            IconButton(it) { Icon(Icons.Rounded.Close, stringResource(Res.string.media_queue_remove, track.title), tint = tokens.colors.textSecondary) }
        }
        onMore?.let {
            IconButton(it) { Icon(Icons.Rounded.MoreVert, stringResource(Res.string.media_more_of, track.title), tint = tokens.colors.textSecondary) }
        }
    }
}

@Composable
private fun SecondLine(text: String) = Text(
    text = text,
    color = MaterialTheme.nuvio.colors.textSecondary,
    style = MaterialTheme.typography.bodySmall,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
)

/** Says that nothing was left out of the sound to save room. */
@Composable
internal fun LosslessSign(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.nuvio.colors
    Text(
        stringResource(Res.string.media_lossless),
        modifier.clip(RoundedCornerShape(6.dp)).background(colors.accent.copy(alpha = 0.18f)).padding(horizontal = 6.dp, vertical = 1.dp),
        color = colors.accent,
        style = MaterialTheme.typography.labelSmall,
        maxLines = 1,
    )
}

/** What a tap on the download sign of [track] does; null when it is not to be kept, or nobody knows yet where it is. */
@Composable
internal fun rememberDownloadToggle(track: AudioTrack, source: AudioCollection? = null): (() -> Unit)? {
    // Whether a song of the catalogue can be kept changes with what is in the cloud.
    val cloud = if (track.isCatalogSong) CloudLibraryRepository.uiState.collectAsStateWithLifecycle().value else null
    val able = remember(track, cloud) { AudioDownloads.canKeep(track) }
    if (!able && rememberDownload(track.id) == null) return null
    val remove = rememberDownloadRemoval(listOf(track), track.title)
    return {
        val state = MediaRepository.library.value.downloadState(track.id, AudioDownloads.progress.value)
        if (state == null || state == DownloadState.Failed) AudioDownloads.add(listOf(track), source) else remove()
    }
}

/** Takes [tracks] off the phone. Asks first when one of them is there already, as it may be hard to get again. */
@Composable
internal fun rememberDownloadRemoval(tracks: List<AudioTrack>, name: String): () -> Unit {
    var asking by remember(name) { mutableStateOf(false) }
    NuvioStatusModal(
        title = stringResource(Res.string.media_download_remove_ask),
        message = stringResource(Res.string.media_download_remove_about, name),
        isVisible = asking,
        destructive = true,
        confirmText = stringResource(Res.string.action_remove),
        dismissText = stringResource(Res.string.action_cancel),
        onConfirm = {
            asking = false
            AudioDownloads.remove(tracks)
        },
        onDismiss = { asking = false },
    )
    return {
        val library = MediaRepository.library.value
        if (tracks.any { library.download(it.id)?.done == true }) asking = true else AudioDownloads.remove(tracks)
    }
}

@Composable
internal fun DownloadButton(track: AudioTrack, onClick: () -> Unit) {
    val download = rememberDownload(track.id)
    IconButton(onClick) {
        if (download == null) Icon(Icons.Rounded.Download, stringResource(Res.string.media_download_one, track.title), tint = MaterialTheme.nuvio.colors.textSecondary)
        else DownloadSign(download, stringResource(Res.string.media_download_remove_one, track.title).takeIf { download == DownloadState.Done })
    }
}

/** How far a track is on its way to the phone. */
internal sealed interface DownloadState {
    data object Done : DownloadState
    data object Failed : DownloadState
    data class Coming(val part: Float?) : DownloadState
}

/** Null when it is not to be on the phone. A row only draws anew when something changes for its own track. */
@Composable
internal fun rememberDownload(trackId: String): DownloadState? {
    val state by remember(trackId) { derivedStateOf { DownloadStates.all.value[trackId] } }
    return state
}

/** The downloads of all tracks, worked out once for every row that shows. */
private object DownloadStates {
    val all = mutableStateOf(now(MediaRepository.library.value, AudioDownloads.progress.value))

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch { combine(MediaRepository.library, AudioDownloads.progress, ::now).collect { all.value = it } }
    }

    private fun now(library: MediaLibrary, progress: Map<String, DownloadProgress>): Map<String, DownloadState> =
        library.downloads.associate { it.track.id to it.state(progress) }
}

internal fun MediaLibrary.downloadState(trackId: String, progress: Map<String, DownloadProgress>): DownloadState? {
    return download(trackId)?.state(progress)
}

private fun AudioDownload.state(progress: Map<String, DownloadProgress>): DownloadState {
    val now = progress[track.id]
    return if (done) DownloadState.Done else if (now?.failed == true) DownloadState.Failed else DownloadState.Coming(now?.part)
}

@Composable
private fun DownloadSign(state: DownloadState, doneLabel: String? = null) {
    val colors = MaterialTheme.nuvio.colors
    val size = Modifier.size(20.dp)
    when (state) {
        DownloadState.Done -> Icon(Icons.Rounded.DownloadDone, doneLabel ?: stringResource(Res.string.media_download_done), size, tint = colors.accent)
        DownloadState.Failed -> Icon(Icons.Rounded.ErrorOutline, stringResource(Res.string.media_download_failed), size, tint = colors.textSecondary)
        is DownloadState.Coming -> {
            val label = stringResource(Res.string.media_download_coming)
            CircularProgressIndicator(progress = { state.part ?: 0.05f }, modifier = size.semantics { contentDescription = label }, color = colors.accent, trackColor = colors.surfaceElevated, strokeWidth = 2.dp)
        }
    }
}

/** A concert or book in a grid. */
@Composable
internal fun CoverCard(item: AudioCollection, saved: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val tokens = MaterialTheme.nuvio
    Column(modifier.sinks().clip(CoverShape).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box {
            Artwork(item.artworkUrl, item.kind, Modifier.fillMaxWidth().aspectRatio(1f).clip(CoverShape))
            if (item.lossless) Box(Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(6.dp)).background(tokens.colors.surfaceCard)) { LosslessSign() }
            if (saved) {
                Icon(
                    Icons.Rounded.Star,
                    contentDescription = stringResource(Res.string.media_saved),
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).clip(ArtShape)
                        .background(tokens.colors.surfaceCard).padding(4.dp).size(16.dp),
                    tint = tokens.colors.accent,
                )
            }
        }
        Text(
            text = item.title,
            modifier = Modifier.padding(horizontal = 4.dp),
            color = tokens.colors.textPrimary,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Box(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp)) {
            SecondLine(listOfNotNull(item.creator.ifEmpty { null }, item.durationMs.takeIf { it > 0 }?.let(::mediaTime)).joinToString(" · "))
        }
    }
}

/** "Chapter 2 of 5 · 12:34", or the name of an episode in place of the chapter. */
@Composable
internal fun BookProgress.place(): String = (track?.title ?: stringResource(Res.string.media_chapter_of, chapter + 1, chapters)) + " · " + mediaTime(positionMs)

/** A song in a row of covers. */
@Composable
internal fun SongCard(song: AudioTrack, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.width(124.dp).sinks().clip(CoverShape).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Artwork(song.artworkUrl, AudioKind.Music, Modifier.fillMaxWidth().aspectRatio(1f).clip(CoverShape))
        Column(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp)) {
            Text(song.title, color = MaterialTheme.nuvio.colors.textPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            SecondLine(song.artist)
        }
    }
}

/** A book or podcast to go on with. */
@Composable
internal fun ContinueCard(progress: BookProgress, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Row(
        Modifier.width(280.dp).sinks().clip(RowShape).background(tokens.colors.surfaceCard).clickable(onClick = onClick).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(progress.book.artworkUrl, progress.book.kind, Modifier.size(64.dp).clip(ArtShape))
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = progress.book.title,
                color = tokens.colors.textPrimary,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            SecondLine(progress.place())
        }
    }
}

@Composable
internal fun PageRow(page: SavedPage, onOpen: () -> Unit, onRemove: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Row(
        Modifier.fillMaxWidth().sinks().clip(RowShape).background(tokens.colors.surfaceCard).clickable(onClick = onOpen)
            .padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(YouTube.thumbnail(page.url), if (VideoSite.of(page.url) == VideoSite.YouTube) Icons.Rounded.SmartDisplay else Icons.Rounded.LiveTv, Modifier.width(ThumbnailHeight * 16 / 9).height(ThumbnailHeight).clip(ArtShape))
        Text(
            text = page.title,
            modifier = Modifier.weight(1f),
            color = tokens.colors.textPrimary,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        SaveButton(page.title, saved = true, onRemove)
    }
}

private val ThumbnailHeight: Dp = 54.dp
