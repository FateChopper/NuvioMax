package com.nuvio.app.features.livetv

import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.foldable.motion.fadesIn
import com.nuvio.app.foldable.motion.movingItems
import com.nuvio.app.foldable.motion.movingItem
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SentimentSatisfied
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.IconButton
import com.nuvio.app.core.ui.LocalFold
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.Menu
import com.nuvio.app.core.ui.MenuItem
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioHorizontalScrollBleed
import com.nuvio.app.core.ui.pageTopPadding
import com.nuvio.app.features.home.personal.countryName
import com.nuvio.app.features.player.PageLoading
import com.nuvio.app.foldable.FoldGridState
import com.nuvio.app.foldable.HingeClearance
import com.nuvio.app.foldable.HingeSplit
import com.nuvio.app.foldable.glass.foldScreenBackground
import com.nuvio.app.foldable.HingeStack
import com.nuvio.app.foldable.end
import com.nuvio.app.foldable.glass.foldPanel
import com.nuvio.app.foldable.hinge.rememberMovable
import com.nuvio.app.foldable.motion.FoldMotion
import com.nuvio.app.foldable.rememberFoldGridState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** What can be open inside Live TV. The page before stays below it, and Back returns there. */
internal sealed class LiveTvPlaceOnPage(val key: String) {
    data object Start : LiveTvPlaceOnPage("start")
    data object Sport : LiveTvPlaceOnPage("sport")
    data class Topic(val topic: LiveTopic) : LiveTvPlaceOnPage("topic:${topic.name}")
    data object All : LiveTvPlaceOnPage("all")
    data object Groups : LiveTvPlaceOnPage("groups")
    data class Group(val name: String) : LiveTvPlaceOnPage("group:$name")
    data object Guide : LiveTvPlaceOnPage("guide")
    data object Reminders : LiveTvPlaceOnPage("reminders")

    companion object {
        fun of(key: String): LiveTvPlaceOnPage = when {
            key.startsWith("topic:") -> LiveTopic.entries.firstOrNull { it.name == key.removePrefix("topic:") }?.let(::Topic) ?: Start
            key.startsWith("group:") -> Group(key.removePrefix("group:"))
            else -> listOf(Sport, All, Groups, Guide, Reminders).firstOrNull { it.key == key } ?: Start
        }
    }
}

/** The six ways in, always in this order so that a person learns where each is. The last one is all channels. */
private val Ways: List<Triple<LiveTopic, ImageVector, StringResource>> = listOf(
    Triple(LiveTopic.Sport, Icons.Rounded.SportsSoccer, Res.string.builtin_live_sport),
    Triple(LiveTopic.News, Icons.Rounded.Newspaper, Res.string.builtin_live_news),
    Triple(LiveTopic.Films, Icons.Rounded.Movie, Res.string.builtin_live_films),
    Triple(LiveTopic.Kids, Icons.Rounded.SentimentSatisfied, Res.string.builtin_live_kids),
    Triple(LiveTopic.Music, Icons.Rounded.MusicNote, Res.string.builtin_live_music),
)

/**
 * The Live TV tab: a search, the viewer's channels, six ways in and what is on now. On the inner screen the viewer's
 * channels are left of the hinge and what is on now is right of it; half open, the channel watched last stands above it.
 */
@Composable
internal fun LiveTvScreen(
    onChannelClick: (LiveTvChannel) -> Unit,
    onPlaylistsClick: () -> Unit,
    onWallClick: () -> Unit,
    modifier: Modifier = Modifier,
    scrollToTopRequests: Flow<Unit> = emptyFlow(),
) {
    val state by LiveTvRepository.state.collectAsStateWithLifecycle()
    val now = rememberLiveTvNow()
    val clock = rememberLiveTvClock()
    val page = rememberLiveTvPage(state, now)
    var query by rememberSaveable { mutableStateOf("") }
    // One line for each page that is open above the first one.
    var opened by rememberSaveable { mutableStateOf(if (LiveTvPlace.opensGuide) listOf(LiveTvPlaceOnPage.Guide.key) else emptyList()) }
    val place = opened.lastOrNull()?.let(LiveTvPlaceOnPage::of) ?: LiveTvPlaceOnPage.Start
    LaunchedEffect(place) { LiveTvPlace.opensGuide = place == LiveTvPlaceOnPage.Guide }
    val open: (LiveTvPlaceOnPage) -> Unit = { if (it.key != opened.lastOrNull()) opened = opened + it.key }
    val back = { opened = opened.dropLast(1) }
    var openedId by rememberSaveable { mutableStateOf<String?>(null) }
    var moreOf by remember { mutableStateOf<LiveTvChannel?>(null) }
    var choosingCountry by remember { mutableStateOf(false) }

    val onChannel by rememberUpdatedState(onChannelClick)
    val actions = remember(now, clock, state.guide, page?.stations) {
        LiveTvActions(now, clock, state.guide, page?.stations, watch = { openedId = it.id; onChannel(it) }, more = { moreOf = it })
    }
    ScreenActivityEffect(state.profileId) { active -> if (active) LiveTvRepository.open() }
    val lists = remember { HashMap<String, LazyListState>() }
    ScreenActivityEffect(scrollToTopRequests) { active ->
        if (active) scrollToTopRequests.collect {
            val list = lists[opened.lastOrNull() ?: LiveTvPlaceOnPage.Start.key]
            if (list == null || list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0) opened = emptyList() else list.animateScrollToItem(0)
        }
    }
    val active = LocalScreenActive.current
    PlatformBackHandler(enabled = active && opened.isNotEmpty(), onBack = back)
    PlatformBackHandler(enabled = active && opened.isEmpty() && query.isNotEmpty()) { query = "" }

    val menu = @Composable {
        PageMenu(
            hasGuide = !state.guide.isEmpty,
            hasChannels = state.channels.isNotEmpty(),
            open = open,
            onWallClick = onWallClick,
            onPlaylistsClick = onPlaylistsClick,
            onCountryClick = { choosingCountry = true },
        )
    }
    val pages = rememberSaveableStateHolder()
    BoxWithConstraints(modifier) {
        val wide = maxWidth >= 600.dp
        val low = maxHeight < 480.dp
        val tabletop = LocalFold.current != null
        val content = rememberMovable {
            AnimatedContent(place, Modifier.fillMaxSize(), transitionSpec = { FoldMotion.dissolve() }, label = "live_tv_place") { shown ->
                pages.SaveableStateProvider(shown.key) {
                    val list = rememberLazyListState()
                    lists[shown.key] = list
                    when (shown) {
                        LiveTvPlaceOnPage.Start -> StartPage(state, page, actions, list, wide, low, tabletop, query, { query = it }, open, onPlaylistsClick, menu)
                        LiveTvPlaceOnPage.Sport -> SportPage(page, actions, list, wide, tabletop, back, menu)
                        is LiveTvPlaceOnPage.Topic -> TopicPage(shown.topic, state, page, actions, list, wide, tabletop, back, menu)
                        LiveTvPlaceOnPage.All -> AllChannelsPage(state, actions, list, wide, tabletop, back, { open(LiveTvPlaceOnPage.Groups) }, menu)
                        LiveTvPlaceOnPage.Groups -> GroupsPage(state, list, wide, tabletop, back, { open(LiveTvPlaceOnPage.Group(it)) }, menu)
                        is LiveTvPlaceOnPage.Group -> GroupPage(shown.name, state, actions, list, wide, tabletop, back, menu)
                        LiveTvPlaceOnPage.Guide -> GuidePage(state, page, actions, list, tabletop, back, menu)
                        LiveTvPlaceOnPage.Reminders -> RemindersPage(state, actions, list, tabletop, back, menu)
                    }
                }
            }
        }
        if (tabletop) {
            val featured = remember(state.channels, state.library, openedId) {
                state.channels.firstOrNull { it.id == (openedId ?: state.library.recent.firstOrNull()) }
                    ?: state.channels.firstOrNull { it.id in state.favourites }
                    ?: state.channels.firstOrNull()
            }
            HingeStack(
                modifier = Modifier.fillMaxSize(),
                top = {
                    Column(Modifier.fillMaxSize().padding(horizontal = MaterialTheme.nuvio.spacing.screenHorizontal).pageTopPadding().padding(top = 8.dp)) {
                        NuvioScreenHeader(title = titleOf(place), includeStatusBarPadding = false, onBack = back.takeIf { opened.isNotEmpty() }) { menu() }
                        featured?.let { LiveTvFeatured(it, state, now, clock, onWatch = { actions.watch(it) }, Modifier.weight(1f)) }
                    }
                },
                bottom = content,
            )
        } else {
            content()
        }
    }
    moreOf?.let { channel ->
        LiveTvChannelSheet(
            channel, actions,
            onBeside = {
                val wall = state.library.wall.filter { id -> state.channels.any { it.id == id } }
                LiveTvRepository.setWall(if (channel.id in wall) wall else wall.takeLast(MaxWallTiles - 1) + channel.id)
                moreOf = null
                onWallClick()
            },
            onDismiss = { moreOf = null },
        )
    }
    if (choosingCountry) CountrySheet(onDismiss = { choosingCountry = false })
}

@Composable
internal fun titleOf(place: LiveTvPlaceOnPage): String = when (place) {
    LiveTvPlaceOnPage.Start -> stringResource(Res.string.live_tv_title)
    LiveTvPlaceOnPage.Sport -> stringResource(Res.string.builtin_live_sport)
    is LiveTvPlaceOnPage.Topic -> stringResource(Ways.firstOrNull { it.first == place.topic }?.third ?: Res.string.live_tv_title)
    LiveTvPlaceOnPage.All -> stringResource(Res.string.live_tv_all_channels)
    LiveTvPlaceOnPage.Groups -> stringResource(Res.string.live_tv_every_group)
    is LiveTvPlaceOnPage.Group -> place.name
    LiveTvPlaceOnPage.Guide -> stringResource(Res.string.live_tv_guide)
    LiveTvPlaceOnPage.Reminders -> stringResource(Res.string.live_tv_reminders)
}

/** Everything that isn't needed each time. "Everywhere" is first, because it changes what the page shows. */
@Composable
private fun PageMenu(
    hasGuide: Boolean,
    hasChannels: Boolean,
    open: (LiveTvPlaceOnPage) -> Unit,
    onWallClick: () -> Unit,
    onPlaylistsClick: () -> Unit,
    onCountryClick: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val everywhere by LiveTvPlace.everywhere.collectAsStateWithLifecycle()
    fun choose(action: () -> Unit): () -> Unit = {
        expanded = false
        action()
    }
    Box {
        IconButton(modifier = Modifier.foldPanel(), onClick = { expanded = true }) {
            Icon(Icons.Rounded.MoreHoriz, stringResource(Res.string.bar_more), tint = MaterialTheme.nuvio.colors.textPrimary)
        }
        Menu(expanded, onDismissRequest = { expanded = false }) {
            if (hasChannels) {
                MenuItem(stringResource(Res.string.live_tv_everywhere), choose { LiveTvPlace.showEverywhere(!everywhere) }, selected = everywhere)
                if (hasGuide) MenuItem(stringResource(Res.string.live_tv_guide), choose { open(LiveTvPlaceOnPage.Guide) })
                MenuItem(stringResource(Res.string.live_tv_wall_title), choose(onWallClick))
            }
            MenuItem(stringResource(Res.string.live_tv_playlists), choose(onPlaylistsClick))
            if (LiveTvReminderAlarms.supported) MenuItem(stringResource(Res.string.live_tv_reminders), choose { open(LiveTvPlaceOnPage.Reminders) })
            MenuItem(stringResource(Res.string.live_tv_country), choose(onCountryClick))
        }
    }
}

@Composable
private fun StartPage(
    state: LiveTvUiState,
    page: LiveTvPage?,
    actions: LiveTvActions,
    list: LazyListState,
    wide: Boolean,
    /** A phone held sideways: the search shares the title's line. */
    low: Boolean,
    tabletop: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    open: (LiveTvPlaceOnPage) -> Unit,
    onPlaylistsClick: () -> Unit,
    menu: @Composable () -> Unit,
) {
    val found = rememberFoundChannels(state, query)
    val yours = remember(state.channels, state.library.favourites, state.library.recent) { yourChannels(state.channels, state.library) }
    val header = @Composable { NuvioScreenHeader(title = titleOf(LiveTvPlaceOnPage.Start)) { menu() } }
    val search = @Composable { SearchField(query, onQuery, stringResource(Res.string.live_tv_name_or_number)) }
    val noChannels: (LazyListScope.() -> Unit)? = if (state.channels.isNotEmpty()) null else {
        { noChannels(state, onPlaylistsClick) }
    }
    val margin = MaterialTheme.nuvio.spacing.screenHorizontal
    val grid = rememberFoldGridState(0.dp, fallbackColumns = 2)
    if (wide && noChannels == null) {
        Column(Modifier.fillMaxSize().foldScreenBackground(MaterialTheme.nuvio.colors.background)) {
            Column(Modifier.padding(horizontal = margin).padding(top = if (tabletop) 16.dp else MaterialTheme.nuvio.spacing.screenTop, bottom = 12.dp)) {
                if (low && !tabletop) {
                    NuvioScreenHeader(title = titleOf(LiveTvPlaceOnPage.Start), oneLine = true) {
                        Box(Modifier.width(360.dp)) { search() }
                        menu()
                    }
                } else {
                    if (!tabletop) header()
                    search()
                }
            }
            // The field above stays the same one, so the keyboard doesn't close while someone types.
            if (found != null) NuvioScreen(Modifier.weight(1f), topPadding = 4.dp) { results(found, query, actions, grid, margin, open) }
            else BoxWithConstraints(Modifier.weight(1f)) {
                HingeSplit(
                    modifier = Modifier.fillMaxSize(),
                    fallbackStartWidth = maxWidth / 2,
                    start = {
                        NuvioScreen(topPadding = 4.dp, listState = list) {
                            if (yours.isNotEmpty()) {
                                movingItem("yours_title") { LiveTvHeading(stringResource(Res.string.builtin_live_mine)) }
                                movingItems((yours.size + 1) / 2, key = { "yours_${yours[it * 2].id}" }) { row ->
                                    SideBySide(yours.subList(row * 2, minOf(row * 2 + 2, yours.size))) { channel, cell -> YourChannel(channel, actions, cell) }
                                }
                            }
                            movingItem("ways") { WaysIn(state, page, open, Modifier.padding(top = 4.dp)) }
                        }
                    },
                    end = { NuvioScreen(topPadding = 4.dp, listState = rememberLazyListState()) { onNow(page, actions, top = 0.dp) } },
                )
            }
        }
        return
    }
    NuvioScreen(modifier = Modifier.fillMaxSize(), topPadding = 16.dp.takeIf { tabletop }, listState = list) {
        if (!tabletop) stickyHeader(key = "header") { header() }
        if (noChannels != null) {
            noChannels()
            return@NuvioScreen
        }
        movingItem(key = "search") { search() }
        if (found != null) {
            results(found, query, actions, grid = null, margin, open)
            return@NuvioScreen
        }
        if (yours.isNotEmpty()) {
            item(key = "yours") {
                Column(Modifier.padding(top = 6.dp), Arrangement.spacedBy(12.dp)) {
                    LiveTvHeading(stringResource(Res.string.builtin_live_mine))
                    val sides = PaddingValues(horizontal = margin)
                    LazyRow(Modifier.fillMaxWidth().nuvioHorizontalScrollBleed(sides), contentPadding = sides, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(yours, key = { it.id }) { YourChannel(it, actions, Modifier.width(164.dp).animateItem()) }
                    }
                }
            }
        }
        movingItem(key = "ways") { WaysIn(state, page, open, Modifier.padding(top = 6.dp)) }
        onNow(page, actions)
    }
}

private fun LazyListScope.results(found: LiveTvFound, query: String, actions: LiveTvActions, grid: FoldGridState?, margin: Dp, open: (LiveTvPlaceOnPage) -> Unit) {
    if (found.groups.isNotEmpty()) {
        movingItem(key = "groups", fades = false) {
            val sides = PaddingValues(horizontal = margin)
            LiveTvFoundGroups(found.groups, sides, onClick = { open(LiveTvPlaceOnPage.Group(it)) }, Modifier.nuvioHorizontalScrollBleed(sides))
        }
    }
    if (found.channels.isEmpty()) movingItem(key = "nothing") { PageText(Res.string.live_tv_nothing_found) }
    lines(found.channels, grid) { ChannelLine(it, actions, query = query, showNumber = true) }
}

/** What is on in the viewer's country, or everywhere. */
private fun LazyListScope.onNow(page: LiveTvPage?, actions: LiveTvActions, top: Dp = 6.dp) {
    if (page == null || page.onNow.isEmpty()) return
    movingItem(key = "now_title") {
        val country = rememberLiveTvCountry()
        val aside = if (page.everywhere) stringResource(Res.string.live_tv_everywhere) else remember(country) { country?.let(::countryName) }
        LiveTvHeading(stringResource(Res.string.live_tv_on_now), Modifier.padding(top = top), aside)
    }
    movingItems(page.onNow, key = { "now_${it.id}" }, contentType = { "channel" }) { ChannelLine(it.channel, actions) }
}

@Composable
private fun YourChannel(channel: LiveTvChannel, actions: LiveTvActions, modifier: Modifier) {
    val station = remember(channel, actions.stations, actions.guide) { actions.stationOf(channel) }
    LiveStationCard(station, actions.nowMs, onClick = { actions.watch(channel) }, modifier, onLongClick = { actions.more(channel) })
}

@Composable
private fun WaysIn(state: LiveTvUiState, page: LiveTvPage?, open: (LiveTvPlaceOnPage) -> Unit, modifier: Modifier) {
    val counts = page?.stations?.counts.orEmpty()
    val live = page?.sport?.live?.size ?: 0
    val ways = Ways.filter { (counts[it.first] ?: 0) > 0 }.map { (topic, icon, title) ->
        val onAir = live.takeIf { topic == LiveTopic.Sport && it > 0 }
        val count = if (onAir != null) stringResource(Res.string.live_tv_live_count, onAir) else (counts[topic] ?: 0).toString()
        Way(icon, stringResource(title), count, onAir, if (topic == LiveTopic.Sport) LiveTvPlaceOnPage.Sport else LiveTvPlaceOnPage.Topic(topic))
    } + Way(Icons.AutoMirrored.Rounded.List, stringResource(Res.string.live_tv_all_channels), state.channels.size.toString(), null, LiveTvPlaceOnPage.All)
    Column(modifier, Arrangement.spacedBy(8.dp)) {
        ways.chunked(2).forEach { row -> SideBySide(row, gap = 8.dp) { way, cell -> WayIn(way.icon, way.title, way.count, { open(way.place) }, cell, way.onAir) } }
    }
}

private class Way(val icon: ImageVector, val title: String, val count: String, val onAir: Int?, val place: LiveTvPlaceOnPage)

/** One or two cells of the same width beside each other. */
@Composable
private fun <T> SideBySide(row: List<T>, gap: Dp = 12.dp, cell: @Composable (T, Modifier) -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(gap)) {
    row.forEach { cell(it, Modifier.weight(1f)) }
    if (row.size == 1) Box(Modifier.weight(1f))
}

/** [channels] below each other, or in two columns on each side of the hinge. */
internal fun LazyListScope.lines(channels: List<LiveTvChannel>, grid: FoldGridState?, line: @Composable (LiveTvChannel) -> Unit) {
    val perRow = if (grid != null) 2 else 1
    movingItems((channels.size + perRow - 1) / perRow, key = { channels[it * perRow].id }, contentType = { "channel" }) { row ->
        if (grid == null) line(channels[row])
        else TwoColumns(grid) { for (index in row * 2 until minOf(row * 2 + 2, channels.size)) line(channels[index]) }
    }
}

@Composable
internal fun SearchField(query: String, onQuery: (String) -> Unit, placeholder: String) = NuvioInputField(
    value = query,
    onValueChange = onQuery,
    placeholder = placeholder,
    leadingContent = { Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.nuvio.colors.textSecondary) },
    trailingContent = if (query.isEmpty()) null else {
        { IconButton(onClick = { onQuery("") }, Modifier.fadesIn(true)) { Icon(Icons.Rounded.Clear, stringResource(Res.string.compose_search_clear)) } }
    },
)

@Composable
internal fun PageText(text: StringResource) = Text(
    text = stringResource(text),
    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
    color = MaterialTheme.nuvio.colors.textSecondary,
    style = MaterialTheme.typography.bodyLarge,
    textAlign = TextAlign.Start,
)

/** While the playlists are read, or when none could be. */
private fun LazyListScope.noChannels(state: LiveTvUiState, onPlaylistsClick: () -> Unit) {
    if (state.busy.isNotEmpty() || state.problems.isEmpty()) {
        movingItem(key = "loading") { Column(Modifier.fillMaxWidth().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally) { PageLoading() } }
    } else {
        movingItem(key = "problem") {
            Column {
                PageText(state.problems.values.first().message())
                NuvioPrimaryButton(text = stringResource(Res.string.live_tv_manage), onClick = onPlaylistsClick)
            }
        }
    }
}

/** One or two equally tall cells, split at the hinge when one crosses the row and in the middle otherwise. */
@Composable
internal fun TwoColumns(grid: FoldGridState, content: @Composable () -> Unit) {
    Layout(content = content, modifier = Modifier.fillMaxWidth().then(grid.rowModifier)) { measurables, constraints ->
        val width = constraints.maxWidth
        val hinge = with(grid) { hingeIn(width) }
        val gap = HingeClearance.roundToPx()
        val left = hinge?.let { it.first - gap } ?: (width / 2 - gap)
        val right = hinge?.let { it.end + gap } ?: (width / 2 + gap)
        // A row is read start to end, so in RTL its first cell is the one right of the hinge.
        val ltr = layoutDirection == LayoutDirection.Ltr
        val cells = if (ltr) listOf(0 to left, right to width - right) else listOf(right to width - right, 0 to left)
        val height = measurables.mapIndexed { index, cell -> cell.minIntrinsicHeight(cells[index].second) }.maxOrNull() ?: 0
        val placeables = measurables.mapIndexed { index, cell ->
            cell.measure(Constraints.fixed(cells[index].second, constraints.constrainHeight(height)))
        }
        layout(width, placeables.maxOfOrNull { it.height } ?: 0) {
            placeables.forEachIndexed { index, placeable -> placeable.place(cells[index].first, 0) }
        }
    }
}
