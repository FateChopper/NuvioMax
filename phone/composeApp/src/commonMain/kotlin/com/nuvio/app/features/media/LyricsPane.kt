package com.nuvio.app.features.media

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.nuvio
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.media_lyrics_none
import nuvio.composeapp.generated.resources.media_lyrics_source
import org.jetbrains.compose.resources.stringResource

/** The words of the song that plays: those in its own file, unless they have no times and [LyricsCatalog] has some that do. */
internal class PlayerLyrics(val shown: Lyrics?, val credit: Boolean, val load: Load<Lyrics>?)

@Composable
internal fun rememberPlayerLyrics(song: AudioTrack): PlayerLyrics {
    val inFile by LyricsInFile.found.collectAsStateWithLifecycle()
    val own = inFile?.takeIf { it.first == song.id }?.second
    val load = if (own?.timed == true) null else rememberLoad(song.id) { MediaCatalog.lyrics(song) }
    val found = (load as? Load.Ready)?.items?.firstOrNull()
    val shown = if (own == null || !own.timed && found?.timed == true) found else own
    return PlayerLyrics(shown, shown !== own, load)
}

@Composable
internal fun LyricsPane(state: AudioState, modifier: Modifier = Modifier, data: PlayerLyrics = rememberPlayerLyrics(state.track)) {
    val song = state.track
    val shown = data.shown
    val load = data.load
    BoxWithConstraints(modifier.fillMaxWidth(), Alignment.Center) {
        when {
            shown != null -> LyricsList(song.id, shown, state.playing, credit = data.credit, PaddingValues(vertical = maxHeight * EdgePart))
            load is Load.Failed -> MediaFailed(load.retry)
            load == Load.Loading -> MediaLoading()
            else -> MediaNote(stringResource(Res.string.media_lyrics_none))
        }
    }
}

/** Keeps the line that is sung in the middle, unless the user has just looked elsewhere. A tap goes to a line. */
@Composable
private fun LyricsList(songId: String, lyrics: Lyrics, playing: Boolean, credit: Boolean, room: PaddingValues) {
    val list = remember(songId, lyrics) { LazyListState() }
    var sung by remember(songId, lyrics) { mutableIntStateOf(lyrics.lineAt(AudioPlayer.positionMs)) }
    var looksAround by remember(songId) { mutableStateOf(false) }
    val dragged by list.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(songId, lyrics, playing) {
        while (lyrics.timed) {
            sung = lyrics.lineAt(AudioPlayer.positionMs)
            delay(if (playing) 200 else 500)
        }
    }
    LaunchedEffect(dragged) {
        if (dragged) looksAround = true else if (looksAround) {
            delay(LookAroundMs)
            looksAround = false
        }
    }
    LaunchedEffect(sung, looksAround) { if (sung >= 0 && !looksAround) list.center(sung) }
    val colors = MaterialTheme.nuvio.colors
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = if (lyrics.timed) room else PaddingValues(vertical = 8.dp)) {
        itemsIndexed(lyrics.lines, contentType = { _, _ -> "line" }) { index, line ->
            val now = lyrics.timed && index == sung
            Text(
                line.text,
                Modifier
                    .fillMaxWidth()
                    .clip(RowShape)
                    .then(if (line.atMs == null) Modifier else Modifier.clickable { AudioPlayer.seekTo(line.atMs) }.semantics { selected = now })
                    .padding(horizontal = 12.dp, vertical = if (lyrics.timed) 10.dp else 4.dp),
                color = if (now || !lyrics.timed) colors.textPrimary else colors.textPrimary.copy(alpha = 0.5f),
                style = if (lyrics.timed) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge,
                fontWeight = if (lyrics.timed) FontWeight.SemiBold else null,
            )
        }
        if (credit) item(contentType = "credit") { Box(Modifier.padding(horizontal = 12.dp, vertical = 16.dp)) { SourceNote(stringResource(Res.string.media_lyrics_source)) } }
    }
}

private suspend fun LazyListState.center(index: Int) {
    val line = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    // The room around the list is as good as half of it, so its start is close to the middle.
    if (line == null) return animateScrollToItem(index)
    val middle = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2
    animateScrollBy((line.offset + line.size / 2 - middle).toFloat())
}

/** What is left free above the first line and below the last, so that they too can be in the middle. */
private const val EdgePart = 0.4f
private const val LookAroundMs = 4_000L
