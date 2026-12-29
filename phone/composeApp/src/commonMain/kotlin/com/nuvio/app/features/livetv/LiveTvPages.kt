package com.nuvio.app.features.livetv

import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.foldable.motion.movingItems
import com.nuvio.app.foldable.motion.movingItem
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.home.personal.countryName
import com.nuvio.app.features.player.PageLoading
import com.nuvio.app.foldable.FoldGridState
import com.nuvio.app.foldable.glass.foldPanel
import com.nuvio.app.foldable.motion.sinks
import com.nuvio.app.foldable.rememberFoldGridState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** A page above the first one, with its name and the way back. In tabletop the half above the hinge has those. */
@Composable
internal fun PageAbove(
    place: LiveTvPlaceOnPage,
    list: LazyListState,
    tabletop: Boolean,
    back: () -> Unit,
    menu: @Composable () -> Unit,
    content: LazyListScope.() -> Unit,
) = NuvioScreen(Modifier.fillMaxSize(), topPadding = 16.dp.takeIf { tabletop }, listState = list) {
    if (!tabletop) stickyHeader(key = HeaderKey) { NuvioScreenHeader(titleOf(place), onBack = back) { menu() } }
    content()
}

internal const val HeaderKey = "header"

@Composable
private fun twoColumnGrid(wide: Boolean): FoldGridState? {
    val grid = rememberFoldGridState(0.dp, fallbackColumns = 2)
    return grid.takeIf { wide }
}

private fun LazyListScope.loading() = item(key = "loading") { Box(Modifier.fillMaxWidth().padding(48.dp), Alignment.Center) { PageLoading() } }

/** The games and races that are on, each with the channels that show it, then those to come and every sport channel. */
@Composable
internal fun SportPage(page: LiveTvPage?, actions: LiveTvActions, list: LazyListState, wide: Boolean, tabletop: Boolean, back: () -> Unit, menu: @Composable () -> Unit) {
    val grid = twoColumnGrid(wide)
    val channels = page?.sportChannels
    PageAbove(LiveTvPlaceOnPage.Sport, list, tabletop, back, menu) {
        val sport = page?.sport
        if (sport == null || channels == null) return@PageAbove loading()
        val live = sport.live
        val perRow = if (grid != null) 2 else 1
        movingItems((live.size + perRow - 1) / perRow, key = { "live_$it" }, contentType = { "event" }) { row ->
            if (grid == null) EventCard(live[row], actions, Modifier.fillMaxWidth())
            else TwoColumns(grid) { for (index in row * 2 until minOf(row * 2 + 2, live.size)) EventCard(live[index], actions, Modifier.fillMaxSize()) }
        }
        val later = sport.soon
        if (later.isNotEmpty()) {
            movingItem(key = "later_title") { LiveTvHeading(stringResource(Res.string.live_tv_later_today), Modifier.padding(top = 10.dp)) }
            movingItems((later.size + perRow - 1) / perRow, key = { "later_$it" }, contentType = { "later" }) { row ->
                if (grid == null) LaterLine(later[row], actions)
                else TwoColumns(grid) { for (index in row * 2 until minOf(row * 2 + 2, later.size)) LaterLine(later[index], actions) }
            }
        }
        if (channels.isNotEmpty()) {
            movingItem(key = "all_title") { LiveTvHeading(stringResource(Res.string.live_tv_channels), Modifier.padding(top = 10.dp)) }
            lines(channels, grid) { ChannelLine(it, actions) }
        }
    }
}

/** Something that starts later. It isn't on yet, so a tap shows what can be done until then: a reminder. */
@Composable
private fun LaterLine(event: LiveEvent, actions: LiveTvActions) {
    val channel = event.stations.first().channel
    ChannelLine(channel, actions, title = event.title, detail = "${actions.clock(event.startMs)} · ${channel.name}", onClick = { actions.more(channel) })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EventCard(event: LiveEvent, actions: LiveTvActions, modifier: Modifier) {
    val colors = MaterialTheme.nuvio.colors
    val corner = liveTvCorner(20.dp)
    Column(modifier.foldPanel(corner).clip(RoundedCornerShape(corner)).padding(16.dp), Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            OnAirBadge(event.isLive)
            Text("${actions.clock(event.startMs)} – ${actions.clock(event.endMs)}", color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
        }
        Text(event.title, color = colors.textPrimary, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        event.caption?.let { Text(it, color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        FlowRow(Modifier.padding(top = 4.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp)) {
            event.stations.take(ChannelsInCard).forEach { EventChannel(it, actions) }
        }
    }
}

/** "Live" only when the guide says so. All that is known of the rest is that it is on. */
@Composable
internal fun OnAirBadge(isLive: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.nuvio.colors
    Text(
        stringResource(if (isLive) Res.string.live_tv_live else Res.string.live_tv_on_now).uppercase(),
        modifier.background(if (isLive) LiveTvRed else colors.textPrimary.copy(alpha = 0.16f), RoundedCornerShape(5.dp)).padding(horizontal = 7.dp, vertical = 2.dp),
        color = if (isLive) Color.White else colors.textPrimary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1,
    )
}

/** A channel that shows the game. Its name is below the logo, because two of a family often have the same one. */
@Composable
private fun EventChannel(station: LiveStation, actions: LiveTvActions) {
    val source = rememberLogoSource(station.channel, liveTvCorner(13.dp))
    Column(
        // The name under the logo starts at the very edge, where a round corner would cut it.
        Modifier.width(104.dp).sinks().clickable(role = Role.Button, onClick = openingFrom(source) { actions.watch(station.channel) }),
        Arrangement.spacedBy(4.dp),
    ) {
        ChannelTile(station, station.on(actions.nowMs), Modifier.fillMaxWidth().heightIn(min = 58.dp, max = 58.dp), source)
        Text(station.name, color = MaterialTheme.nuvio.colors.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The channels about [topic], those that show something of it now first. */
@Composable
internal fun TopicPage(
    topic: LiveTopic,
    state: LiveTvUiState,
    page: LiveTvPage?,
    actions: LiveTvActions,
    list: LazyListState,
    wide: Boolean,
    tabletop: Boolean,
    back: () -> Unit,
    menu: @Composable () -> Unit,
) {
    val grid = twoColumnGrid(wide)
    // The order stays while the page is open.
    val channels by produceState<List<LiveTvChannel>?>(null, topic, page?.stations) {
        val stations = page?.stations ?: return@produceState
        value = withContext(Dispatchers.Default) { stations.about(topic, state.viewer(actions.nowMs)).map { it.channel } }
    }
    PageAbove(LiveTvPlaceOnPage.Topic(topic), list, tabletop, back, menu) {
        val shown = channels ?: return@PageAbove loading()
        lines(shown, grid) { ChannelLine(it, actions) }
    }
}

/** Every channel by name, with the letters at the edge. */
@Composable
internal fun AllChannelsPage(
    state: LiveTvUiState,
    actions: LiveTvActions,
    list: LazyListState,
    wide: Boolean,
    tabletop: Boolean,
    back: () -> Unit,
    openGroups: () -> Unit,
    menu: @Composable () -> Unit,
) {
    val grid = twoColumnGrid(wide)
    val alphabet = rememberLiveTvAlphabet(state.channels)
    val before = (if (tabletop) 0 else 1) + if (state.groups.size > 1) 1 else 0
    Box(Modifier.fillMaxSize()) {
        PageAbove(LiveTvPlaceOnPage.All, list, tabletop, back, menu) {
            if (state.groups.size > 1) movingItem(key = "groups") {
                GroupLine(stringResource(Res.string.live_tv_every_group), state.groups.size, Modifier.padding(end = LetterRoom), openGroups)
            }
            val shown = alphabet?.channels ?: return@PageAbove loading()
            lines(shown, grid) { ChannelLine(it, actions, Modifier.padding(end = LetterRoom), showNumber = true) }
        }
        if (alphabet != null && alphabet.letters.size > 1) {
            Letters(alphabet, list, before, perRow = if (wide) 2 else 1, topRoom = if (tabletop) 8.dp else 112.dp, Modifier.align(Alignment.CenterEnd))
        }
    }
}

/** Brings the row [index] to the top, below the header that stays there. */
internal suspend fun LazyListState.scrollBelowHeader(index: Int) {
    val header = layoutInfo.visibleItemsInfo.firstOrNull { it.key == HeaderKey }
    scrollToItem(index, if (header == null) 0 else -(header.size + layoutInfo.mainAxisItemSpacing))
}

/** A finger on a letter, or along them, brings its channels to the top. */
@Composable
private fun Letters(alphabet: LiveTvAlphabet, list: LazyListState, before: Int, perRow: Int, topRoom: Dp, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.nuvio.colors
    val bottom = nuvioSafeBottomPadding(12.dp)
    BoxWithConstraints(modifier.fillMaxHeight().padding(top = topRoom, bottom = bottom).width(30.dp), contentAlignment = Alignment.Center) {
        // Several alphabets together can be more than fit: then every second or third one shows.
        val fit = (maxHeight / 17.dp).toInt().coerceAtLeast(2)
        val step = (alphabet.letters.size + fit - 1) / fit
        val shown = alphabet.letters.filterIndexed { index, _ -> index % step == 0 }
        Column(
            Modifier
                .clearAndSetSemantics {} // a screen reader finds a channel with the search
                .pointerInput(shown) {
                    awaitEachGesture {
                        var at = -1
                        fun go(y: Float) {
                            val index = (y / size.height * shown.size).toInt().coerceIn(shown.indices)
                            if (index == at) return
                            at = index
                            scope.launch { list.scrollBelowHeader(before + shown[index].second / perRow) }
                        }
                        go(awaitFirstDown().also { it.consume() }.position.y)
                        do {
                            val event = awaitPointerEvent()
                            event.changes.forEach {
                                go(it.position.y)
                                it.consume()
                            }
                        } while (event.changes.any { it.pressed })
                    }
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            shown.forEach { (letter, _) ->
                Box(Modifier.width(30.dp).heightIn(min = 17.dp, max = 17.dp), Alignment.Center) {
                    Text(letter, color = colors.textSecondary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

/** The groups as the playlists have them, with a field to find one. */
@Composable
internal fun GroupsPage(
    state: LiveTvUiState,
    list: LazyListState,
    wide: Boolean,
    tabletop: Boolean,
    back: () -> Unit,
    openGroup: (String) -> Unit,
    menu: @Composable () -> Unit,
) {
    val grid = twoColumnGrid(wide)
    var query by rememberSaveable { mutableStateOf("") }
    val groups by produceState<List<ChannelGroup>?>(null, state.channels, state.groups) {
        value = withContext(Dispatchers.Default) {
            val counts = state.channels.groupingBy { it.group }.eachCount()
            state.groups.map { ChannelGroup(it, it.plainWords(), counts[it] ?: 0) }
        }
    }
    val found = remember(groups, query) {
        val words = query.plainWords().split(' ').filter(String::isNotEmpty)
        groups?.filter { group -> words.all { it in group.plain } }
    }
    PageAbove(LiveTvPlaceOnPage.Groups, list, tabletop, back, menu) {
        movingItem(key = "find") { SearchField(query, { query = it }, stringResource(Res.string.live_tv_find_group)) }
        val shown = found ?: return@PageAbove loading()
        val perRow = if (grid != null) 2 else 1
        movingItems((shown.size + perRow - 1) / perRow, key = { "group:${shown[it * perRow].name}" }) { row ->
            if (grid == null) GroupLine(shown[row].name, shown[row].count) { openGroup(shown[row].name) }
            else TwoColumns(grid) { for (index in row * 2 until minOf(row * 2 + 2, shown.size)) GroupLine(shown[index].name, shown[index].count) { openGroup(shown[index].name) } }
        }
    }
}

private class ChannelGroup(val name: String, val plain: String, val count: Int)

@Composable
private fun GroupLine(name: String, count: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    val corner = liveTvCorner(16.dp)
    Row(
        modifier.fillMaxWidth().sinks().foldPanel(corner).clip(RoundedCornerShape(corner)).clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Folder, contentDescription = null, Modifier.size(22.dp), tint = colors.textSecondary)
        Text(name, Modifier.weight(1f), color = colors.textPrimary, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(count.toString(), color = colors.textSecondary, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = colors.textSecondary)
    }
}

@Composable
internal fun GroupPage(
    name: String,
    state: LiveTvUiState,
    actions: LiveTvActions,
    list: LazyListState,
    wide: Boolean,
    tabletop: Boolean,
    back: () -> Unit,
    menu: @Composable () -> Unit,
) {
    val grid = twoColumnGrid(wide)
    val channels = remember(state.channels, name) { state.channels.filter { it.group == name } }
    // The list in the player shows the same channels.
    LaunchedEffect(name) { LiveTvRepository.show(LiveTvFilter.Group(name)) }
    PageAbove(LiveTvPlaceOnPage.Group(name), list, tabletop, back, menu) { lines(channels, grid) { ChannelLine(it, actions, showNumber = true) } }
}

@Composable
internal fun RemindersPage(state: LiveTvUiState, actions: LiveTvActions, list: LazyListState, tabletop: Boolean, back: () -> Unit, menu: @Composable () -> Unit) {
    val coming = state.library.reminders.filter { it.startMs > actions.nowMs }
    PageAbove(LiveTvPlaceOnPage.Reminders, list, tabletop, back, menu) {
        if (coming.isEmpty()) item(key = "none") { PageText(Res.string.live_tv_no_reminders) }
        items(coming, key = { it.key }) { ReminderLine(it, actions.clock, reminded = true, Modifier.animateItem(), detail = it.channelName) }
    }
}

/** Whose channels come first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CountrySheet(onDismiss: () -> Unit) {
    val chosen = rememberLiveTvCountry()
    val countries = remember { LiveTvPlace.countries() }
    val colors = MaterialTheme.nuvio.colors
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        LiveTvHeading(stringResource(Res.string.live_tv_country), Modifier.padding(horizontal = MaterialTheme.nuvio.spacing.sheetPadding, vertical = 8.dp), chosen?.let(::countryName))
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            movingItems(countries, key = { it.first }) { (code, name) ->
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.RadioButton) {
                        LiveTvPlace.choose(code)
                        onDismiss()
                    }.semantics { selected = code == chosen }.heightIn(min = 52.dp).padding(horizontal = MaterialTheme.nuvio.spacing.sheetPadding),
                    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                ) {
                    Text(name, Modifier.weight(1f), color = colors.textPrimary, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (code == chosen) Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.accent)
                }
            }
        }
    }
}

private val LetterRoom = 18.dp
private const val ChannelsInCard = 8
internal val LiveTvRed = Color(0xFFE5304A)
