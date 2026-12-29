package com.nuvio.app.features.journal

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import com.nuvio.app.core.ui.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.home.HomeRepository
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.library.toMetaPreview
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watched.isEpisode
import com.nuvio.app.features.livetv.rememberLiveTvClock
import com.nuvio.app.features.watchprogress.WatchProgressClock
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.foldable.glass.FoldPageArt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.picker_another
import nuvio.composeapp.generated.resources.picker_any
import nuvio.composeapp.generated.resources.picker_clear
import nuvio.composeapp.generated.resources.picker_count
import nuvio.composeapp.generated.resources.picker_films
import nuvio.composeapp.generated.resources.picker_genre
import nuvio.composeapp.generated.resources.picker_library_only
import nuvio.composeapp.generated.resources.picker_none_message
import nuvio.composeapp.generated.resources.picker_none_title
import nuvio.composeapp.generated.resources.picker_series
import nuvio.composeapp.generated.resources.picker_ends_at
import nuvio.composeapp.generated.resources.picker_minutes
import nuvio.composeapp.generated.resources.picker_time
import nuvio.composeapp.generated.resources.picker_title
import nuvio.composeapp.generated.resources.picker_view
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.foldable.motion.sinks

/** Picks one title from the library and Home that fits the moment. Idea from Nuvio Arc Plus (GPL-3.0). */
@Composable
internal fun TitlePickerScreen(onBack: () -> Unit, onOpen: (MetaPreview) -> Unit) {
    val library by remember {
        LibraryRepository.ensureLoaded()
        LibraryRepository.uiState
    }.collectAsStateWithLifecycle()
    val home by HomeRepository.uiState.collectAsStateWithLifecycle()
    val pool by produceState<PickPool?>(null, library.items, home.sections) {
        value = withContext(Dispatchers.Default) {
            WatchedRepository.ensureLoaded()
            WatchProgressRepository.ensureLoaded()
            val finished = WatchedRepository.uiState.value.items.filterNot { it.isEpisode }.mapTo(HashSet()) { "${it.type}:${it.id}" }
            WatchProgressRepository.uiState.value.entries
                .filter { it.parentMetaType == "movie" && it.isEffectivelyCompleted }
                .mapTo(finished) { "movie:${it.parentMetaId}" }
            pickPool(library.items.map { it.toMetaPreview() }, home.sections.flatMap { it.items }, finished)
        }
    }
    pool?.let { TitlePickerContent(it, onBack, onOpen) }
}

@Composable
internal fun TitlePickerContent(pool: PickPool, onBack: () -> Unit, onOpen: (MetaPreview) -> Unit) {
    var filters by remember { mutableStateOf(PickFilters()) }
    val shown = remember { mutableStateListOf<String>() }
    var picked by remember { mutableStateOf<MetaPreview?>(null) }
    val candidates = remember(pool, filters) { pool.matching(filters) }
    val genres = remember(pool) { pool.genres() }
    fun pick() {
        picked = pickNext(candidates, shown)?.also { shown += it.stableKey() }
    }
    LaunchedEffect(candidates) {
        // A title that still fits stays, so a late Home row doesn't swap it under the finger.
        val current = picked
        if (current == null || candidates.none { it.stableKey() == current.stableKey() }) pick()
    }
    FoldPageArt { picked?.let { it.banner ?: it.poster } }
    val spacing = MaterialTheme.nuvio.spacing
    val padding = PaddingValues(
        start = spacing.screenHorizontal,
        end = spacing.screenHorizontal,
        top = 12.dp,
        bottom = nuvioSafeBottomPadding(spacing.screenBottom),
    )
    val card: @Composable () -> Unit = {
        PickedTitle(picked.takeIf { candidates.isNotEmpty() }, candidates.size, onOpen, ::pick) { filters = PickFilters() }
    }
    val chips: @Composable () -> Unit = { Filters(filters, genres) { filters = it } }
    JournalPage(
        title = stringResource(Res.string.picker_title),
        onBack = onBack,
        side = { modifier -> Column(modifier.verticalScroll(rememberScrollState()).padding(padding)) { card() } },
        main = { modifier -> Column(modifier.verticalScroll(rememberScrollState()).padding(padding)) { chips() } },
        single = { modifier ->
            Column(modifier.verticalScroll(rememberScrollState()).padding(padding), Arrangement.spacedBy(20.dp)) {
                card()
                chips()
            }
        },
    )
}

@Composable
private fun PickedTitle(title: MetaPreview?, count: Int, onOpen: (MetaPreview) -> Unit, onAnother: () -> Unit, onClear: () -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    if (title == null) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            HomeEmptyStateCard(
                title = stringResource(Res.string.picker_none_title),
                message = stringResource(Res.string.picker_none_message),
            )
            OutlinedButton(onClick = onClear, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.picker_clear)) }
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Crossfade(title, animationSpec = tween(260), label = "pickedTitle") { current ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .sinks()
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.surfaceCard)
                    .clickable { onOpen(current) },
            ) {
                AsyncImage(
                    model = current.banner ?: current.landscapePoster ?: current.poster,
                    contentDescription = null,
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(colors.surface),
                    contentScale = ContentScale.Crop,
                )
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = current.name,
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val clock = rememberLiveTvClock()
                    val now by produceState(WatchProgressClock.nowEpochMs()) {
                        while (true) {
                            delay(30_000)
                            value = WatchProgressClock.nowEpochMs()
                        }
                    }
                    val endsAt = remember(current, now, clock) { current.minutes()?.let { clock(now + it * 60_000L) } }
                    val facts = listOfNotNull(
                        current.releaseInfo,
                        current.runtime,
                        current.imdbRating?.takeIf(String::isNotBlank)?.let { "★ $it" },
                        current.genres.take(2).joinToString().ifBlank { null },
                    )
                    if (facts.isNotEmpty()) {
                        Text(facts.joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
                    }
                    if (endsAt != null) {
                        Text(stringResource(Res.string.picker_ends_at, endsAt), style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                    }
                    current.description?.takeIf(String::isNotBlank)?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        NuvioPrimaryButton(text = stringResource(Res.string.picker_view)) { onOpen(title) }
        OutlinedButton(onClick = onAnother, enabled = count > 1, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(Res.string.picker_another))
        }
        Text(
            stringResource(Res.string.picker_count, count),
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Filters(filters: PickFilters, genres: List<String>, onChange: (PickFilters) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                PickKind.Any to Res.string.picker_any,
                PickKind.Film to Res.string.picker_films,
                PickKind.Series to Res.string.picker_series,
            ).forEach { (kind, label) ->
                Chip(stringResource(label), selected = filters.kind == kind, onClick = { onChange(filters.copy(kind = kind)) })
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(stringResource(Res.string.picker_library_only), filters.libraryOnly, { onChange(filters.copy(libraryOnly = !filters.libraryOnly)) })
        }
        Text(
            stringResource(Res.string.picker_time),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.nuvio.colors.textSecondary,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PickMinutes.forEach { minutes ->
                val selected = filters.minutes == minutes
                Chip(stringResource(Res.string.picker_minutes, minutes), selected, { onChange(filters.copy(minutes = minutes.takeUnless { selected })) })
            }
        }
        if (genres.isNotEmpty()) {
            Text(
                stringResource(Res.string.picker_genre),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.nuvio.colors.textSecondary,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                genres.forEach { genre ->
                    val selected = filters.genre == genre
                    Chip(genre, selected, { onChange(filters.copy(genre = genre.takeUnless { selected })) })
                }
            }
        }
    }
}
