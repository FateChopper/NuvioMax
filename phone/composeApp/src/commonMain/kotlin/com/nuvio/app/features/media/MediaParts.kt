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
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.MusicNote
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.nuvio
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.media_chapter_of
import nuvio.composeapp.generated.resources.media_failed
import nuvio.composeapp.generated.resources.media_phone_allow
import nuvio.composeapp.generated.resources.media_phone_question
import nuvio.composeapp.generated.resources.media_playlist_add
import nuvio.composeapp.generated.resources.media_playlist_remove
import nuvio.composeapp.generated.resources.media_save
import nuvio.composeapp.generated.resources.media_saved
import nuvio.composeapp.generated.resources.media_try_again
import nuvio.composeapp.generated.resources.media_unsave
import org.jetbrains.compose.resources.stringResource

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
    NuvioLoadingIndicator(color = MaterialTheme.nuvio.colors.accent)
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
        Modifier.fillMaxWidth().clip(RowShape).background(tokens.colors.surfaceCard).clickable(onClick = onClick).padding(16.dp),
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

/** The picture of a song or book, over a sign that shows until it has loaded, or for good when there is none. */
@Composable
internal fun Artwork(url: String?, kind: AudioKind, modifier: Modifier = Modifier) =
    Artwork(url, if (kind == AudioKind.Book) Icons.AutoMirrored.Rounded.MenuBook else Icons.Rounded.MusicNote, modifier)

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
private fun SaveButton(name: String, saved: Boolean, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    IconButton(onClick) {
        Icon(
            if (saved) Icons.Rounded.Star else Icons.Rounded.StarBorder,
            stringResource(if (saved) Res.string.media_unsave else Res.string.media_save, name),
            tint = if (saved) tokens.colors.accent else tokens.colors.textSecondary,
        )
    }
}

/** A song, or with a [number] a part of the concert or book that is open. */
@Composable
internal fun TrackRow(
    track: AudioTrack,
    playing: Boolean,
    onClick: () -> Unit,
    number: Int? = null,
    saved: Boolean = false,
    onSave: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RowShape)
            .background(tokens.colors.surfaceCard)
            .then(if (playing) Modifier.border(2.dp, tokens.colors.accent, RowShape) else Modifier)
            .combinedClickable(
                onLongClickLabel = onAddToPlaylist?.let { stringResource(Res.string.media_playlist_add) },
                onLongClick = onAddToPlaylist,
                onClick = onClick,
            )
            .semantics { selected = playing }
            .padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = if (onSave == null && onRemove == null) 16.dp else 4.dp),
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
            if (number == null && track.artist.isNotEmpty()) SecondLine(track.artist)
        }
        if (track.durationMs > 0) {
            Text(mediaTime(track.durationMs), color = tokens.colors.textMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
        onSave?.let { SaveButton(track.title, saved, it) }
        onRemove?.let {
            IconButton(it) { Icon(Icons.Rounded.Close, stringResource(Res.string.media_playlist_remove, track.title), tint = tokens.colors.textSecondary) }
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

/** A concert or book in a grid. */
@Composable
internal fun CoverCard(item: AudioCollection, saved: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val tokens = MaterialTheme.nuvio
    Column(modifier.clip(CoverShape).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box {
            Artwork(item.artworkUrl, item.kind, Modifier.fillMaxWidth().aspectRatio(1f).clip(CoverShape))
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

/** A book to go on with. */
@Composable
internal fun ContinueCard(progress: BookProgress, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Row(
        Modifier.width(280.dp).clip(RowShape).background(tokens.colors.surfaceCard).clickable(onClick = onClick).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(progress.book.artworkUrl, AudioKind.Book, Modifier.size(64.dp).clip(ArtShape))
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = progress.book.title,
                color = tokens.colors.textPrimary,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            SecondLine(stringResource(Res.string.media_chapter_of, progress.chapter + 1, progress.chapters) + " · " + mediaTime(progress.positionMs))
        }
    }
}

@Composable
internal fun PageRow(page: SavedPage, onOpen: () -> Unit, onRemove: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Row(
        Modifier.fillMaxWidth().clip(RowShape).background(tokens.colors.surfaceCard).clickable(onClick = onOpen)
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
