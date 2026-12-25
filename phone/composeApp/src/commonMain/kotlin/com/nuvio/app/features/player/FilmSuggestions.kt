package com.nuvio.app.features.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.player.skip.creditsStartSeconds
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.foldable.motion.pressScale
import com.nuvio.app.foldable.player.foldGlassOverVideo
import com.nuvio.app.foldable.player.foldPlayerGlass
import com.nuvio.app.foldable.player.foldPromptEnter
import com.nuvio.app.foldable.player.foldPromptExit
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

// Films to watch next, offered while the credits roll. The idea is from Nuvio Enhanced (GPL-3.0).

internal enum class FilmEnding { NotYet, Credits, LastMoments, Over }

/** Where a film is in its ending: from the credits when they are known, else for the last four minutes. */
internal fun filmEnding(positionMs: Long, durationMs: Long, isEnded: Boolean, creditsStartMs: Long?): FilmEnding {
    if (isEnded) return FilmEnding.Over
    if (durationMs < MinFilmMs) return FilmEnding.NotYet
    val startMs = creditsStartMs?.takeIf { it in durationMs / 2 until durationMs } ?: (durationMs - FourMinutesMs)
    return when {
        durationMs - positionMs <= LastMomentsMs -> FilmEnding.LastMoments
        positionMs >= startMs -> FilmEnding.Credits
        else -> FilmEnding.NotYet
    }
}

/** What to offer after [currentId]: nothing that was watched, nothing twice. */
internal fun filmSuggestions(related: List<MetaPreview>, currentId: String, watchedKeys: Set<String>): List<MetaPreview> =
    related
        .filter { it.id != currentId && (it.poster ?: it.banner) != null && !WatchingState.isPosterWatched(watchedKeys, it) }
        .distinctBy(MetaPreview::stableKey)
        .take(MaxSuggestions)

/** Slides in for a while when the credits start, again for the last moments, and stays once the film is over. */
@Composable
internal fun PlayerScreenRuntime.FilmSuggestionCard(controlsVisible: Boolean, modifier: Modifier = Modifier) {
    val isFilm = (contentType ?: parentMetaType).equals("movie", ignoreCase = true)
    if (!isFilm || isLiveTv || playerControlsLocked || !PlayerExtrasRepository.value.collect().suggestFilms) return
    val creditsStartMs by remember(activePlaybackKey) {
        derivedStateOf { contentEndMarkerIntervals().creditsStartSeconds()?.let { (it * 1_000).toLong() } }
    }
    val ending by remember(activePlaybackKey) {
        derivedStateOf {
            filmEnding(
                positionMs = playbackSnapshot.positionMs,
                durationMs = playbackSnapshot.durationMs,
                isEnded = playbackSnapshot.isEnded,
                creditsStartMs = creditsStartMs,
            )
        }
    }
    if (ending == FilmEnding.NotYet) return
    var related by remember(parentMetaId) { mutableStateOf(emptyList<MetaPreview>()) }
    val meta = playerMeta?.takeIf { it.id == parentMetaId }
    LaunchedEffect(meta) {
        if (meta != null) related = MetaDetailsRepository.relatedTitles(meta)
    }
    val films = remember(related, watchedUiState.watchedKeys) {
        filmSuggestions(related, parentMetaId, watchedUiState.watchedKeys)
    }
    var dismissedAt by remember(parentMetaId) { mutableStateOf(FilmEnding.NotYet) }
    var rested by remember(ending, films.isEmpty()) { mutableStateOf(false) }
    val over = ending == FilmEnding.Over
    LaunchedEffect(ending, films.isEmpty()) {
        delay(ShownForMs)
        rested = true
    }
    AnimatedVisibility(
        visible = films.isNotEmpty() && ending > dismissedAt && (over || controlsVisible || !rested),
        enter = foldPromptEnter,
        exit = foldPromptExit,
        modifier = modifier,
    ) {
        FilmSuggestionRow(
            films = films,
            onOpen = { film ->
                flushWatchProgress()
                args.onOpenTitle(film)
            },
            onDismiss = { dismissedAt = ending },
        )
    }
}

@Composable
private fun FilmSuggestionRow(films: List<MetaPreview>, onOpen: (MetaPreview) -> Unit, onDismiss: () -> Unit) {
    Column(Modifier.widthIn(max = 348.dp).foldPlayerGlass(foldGlassOverVideo(), corner = 26.dp).padding(bottom = 14.dp)) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(Res.string.player_films_next),
                Modifier.weight(1f, fill = false),
                color = Color.White,
                style = MaterialTheme.nuvioTypeScale.bodyMd.copy(fontWeight = FontWeight.SemiBold),
            )
            IconButton(onDismiss, Modifier.size(48.dp)) {
                Icon(Icons.Rounded.Close, stringResource(Res.string.action_close), Modifier.size(NuvioTokens.Icon.md), Color.White)
            }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(films, key = MetaPreview::stableKey) { film -> FilmPoster(film) { onOpen(film) } }
        }
    }
}

@Composable
private fun FilmPoster(film: MetaPreview, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Column(
        Modifier
            .pressScale(press)
            .clip(RoundedCornerShape(14.dp))
            .clickable(press, LocalIndication.current, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AsyncImage(
            model = film.poster ?: film.banner,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(width = 72.dp, height = 108.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.08f)),
        )
        Text(
            film.name,
            Modifier.widthIn(max = 72.dp),
            color = Color.White,
            style = MaterialTheme.nuvioTypeScale.labelSm,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private const val FourMinutesMs = 4 * 60_000L
private const val LastMomentsMs = 30_000L
private const val MinFilmMs = 30 * 60_000L
private const val ShownForMs = 12_000L
private const val MaxSuggestions = 10
