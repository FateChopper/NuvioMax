package com.nuvio.app.features.livetv

import com.nuvio.app.foldable.motion.TurnsInto
import com.nuvio.app.foldable.motion.movingItems
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.collection.CollectionFolder
import com.nuvio.app.features.collection.FolderStage
import com.nuvio.app.features.collection.builtin.pictureUrl
import com.nuvio.app.features.collection.rememberFolderStageState
import com.nuvio.app.features.collection.titleLine
import com.nuvio.app.features.player.PageLoading
import com.nuvio.app.foldable.foldGridColumns
import com.nuvio.app.foldable.glass.FoldPageArt
import com.nuvio.app.foldable.glass.foldScreenBackground
import com.nuvio.app.foldable.rememberFoldGridCells
import com.nuvio.app.navigation.LocalUseNativeNavigation
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_no_channels
import nuvio.composeapp.generated.resources.live_tv_no_favourites
import org.jetbrains.compose.resources.stringResource

/** How often the channels that began something of the topic move to the front, while the page is open. */
private const val SortEveryMs = 5 * 60_000L

/** The channels about [topic], under the picture of its [folder]. */
@Composable
internal fun LiveTopicScreen(folder: CollectionFolder, topic: LiveTopic, onBack: () -> Unit) {
    val stations by LiveTvCollections.stations.collectAsStateWithLifecycle()
    val topics by LiveTvCollections.topics.collectAsStateWithLifecycle()
    var shown by remember(topic) { mutableStateOf<List<LiveStation>?>(null) }
    var sport by remember(topic) { mutableStateOf<LiveSport?>(null) }
    // The sport whose games are open.
    var kind by rememberSaveable(folder.id) { mutableStateOf<LiveSportKind?>(null) }
    val now = rememberLiveTvNow()
    LaunchedEffect(Unit) { LiveTvCollections.open() }
    if (topic == LiveTopic.Sport) {
        LaunchedEffect(stations, now) { sport = LiveTvCollections.sport(stations ?: return@LaunchedEffect, now) }
        // Its last game can end while it is open.
        LaunchedEffect(sport) { if (sport?.let { all -> (all.live + all.later).none { it.kind == kind } } == true) kind = null }
        PlatformBackHandler(enabled = kind != null) { kind = null }
    }
    LaunchedEffect(topic, stations) {
        val known = stations ?: return@LaunchedEffect
        while (true) {
            shown = LiveTvCollections.about(topic, known)
            delay(SortEveryMs)
        }
    }
    val useNativeNavigation = LocalUseNativeNavigation.current
    val stage = rememberFolderStageState(folder.id, hasBar = !useNativeNavigation)
    val games = sport?.let { all -> kind?.let { open -> all.live.filter { it.kind == open } } ?: all.live }.orEmpty()
    val line = remember(shown, games) { titleLine(games.map { it.title }.ifEmpty { shown.orEmpty().map { it.name } }.take(12)) }
    val titled = kind?.let { folder.copy(title = stringResource(it.title), coverImageUrl = LiveSportPictures.getValue(it).url) } ?: folder

    FoldPageArt { titled.pictureUrl() }
    Column(Modifier.fillMaxSize().foldScreenBackground(MaterialTheme.colorScheme.background)) {
        FolderStage(titled, line, stage, { if (kind != null) kind = null else onBack() }.takeUnless { useNativeNavigation })
        val channels = shown
        Box(Modifier.weight(1f).nestedScroll(stage)) {
            when {
                // Without a playlist or an add-on with channels there is nothing to wait for.
                channels == null && topics != null -> Box(Modifier.fillMaxSize(), Alignment.Center) { PageLoading() }
                channels.isNullOrEmpty() -> Text(
                    stringResource(if (topic == LiveTopic.Mine) Res.string.live_tv_no_favourites else Res.string.live_tv_no_channels),
                    Modifier.align(Alignment.Center).padding(32.dp),
                    color = MaterialTheme.nuvio.colors.textSecondary,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
                topic == LiveTopic.Sport -> {
                    val known = sport ?: return@Box
                    val start = rememberLazyGridState()
                    TurnsInto(kind, Modifier.fillMaxSize()) { open ->
                        if (open == null) SportsGrid(known, channels, now, start, onOpen = { kind = it }) else GamesGrid(known, open, now)
                    }
                }
                else -> StationGrid { movingItems(channels, key = { it.id }) { StationCard(it, now) } }
            }
        }
    }
}

@Composable
private fun StationCard(station: LiveStation, nowMs: Long) {
    val watch = rememberWatch()
    LiveStationCard(station, nowMs, onClick = { watch(station) })
}

@Composable
internal fun StationGrid(state: LazyGridState = rememberLazyGridState(), content: LazyGridScope.() -> Unit) {
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerDpSize.width
    var width by remember(density) { mutableStateOf(window) }
    val cells = rememberFoldGridCells(foldGridColumns(width, targetItemWidth = 200.dp, minColumns = 2, maxColumns = 6), padding = 16.dp)
    LazyVerticalGrid(
        columns = cells,
        state = state,
        modifier = Modifier.fillMaxSize().onSizeChanged { width = with(density) { it.width.toDp() } }.then(cells.modifier),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = nuvioSafeBottomPadding(18.dp)),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content,
    )
}
