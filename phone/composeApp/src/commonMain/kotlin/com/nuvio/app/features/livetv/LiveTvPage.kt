package com.nuvio.app.features.livetv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.home.personal.deviceCountry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile

/** "Your channels" holds no more than this. */
private const val YoursAtMost = 20

/** How long the order of "On now" stays, so that a list doesn't move under the finger. */
private const val OrderLastsMs = 10L * 60 * 1000

/** Every channel by name, with the place where each letter begins. */
internal class LiveTvAlphabet(channels: List<LiveTvChannel>) {
    val channels: List<LiveTvChannel>
    val letters: List<Pair<String, Int>>

    init {
        val keyed = channels.map { it to it.name.withoutCountryLabel().plainWords() }
            .sortedWith(compareBy({ (_, key) -> key.firstOrNull()?.isLetter() == true }, { it.second }))
        this.channels = keyed.map { it.first }
        val starts = LinkedHashMap<String, Int>()
        keyed.forEachIndexed { index, (_, key) ->
            val first = key.firstOrNull()
            starts.getOrPut(if (first != null && first.isLetter()) first.uppercase() else "#") { index }
        }
        letters = starts.toList()
    }
}

/** What the page is made of, worked out off the main thread because there can be tens of thousands of channels. */
internal class LiveTvPage(
    val stations: LiveStations,
    val onNow: List<LiveStation>,
    /** Null until the guide was gone through for it, which the rest of the page doesn't wait for. */
    val sport: LiveSport?,
    val sportChannels: List<LiveTvChannel>,
    /** Whether [onNow] holds other countries too, because someone wants that or there is none from here. */
    val everywhere: Boolean,
)

/** The stations of the last time, for as long as their channels and guide are the same. */
private class Known(val channels: List<LiveTvChannel>, val guide: LiveTvGuide, val country: String?, val stations: LiveStations)

@Volatile
private var known: Known? = null

@Volatile
private var alphabet: Pair<List<LiveTvChannel>, LiveTvAlphabet>? = null

private fun stationsOf(state: LiveTvUiState, country: String?): LiveStations {
    known?.let { if (it.channels === state.channels && it.guide === state.guide && it.country == country) return it.stations }
    val mine = (state.library.favourites + state.library.recent).toHashSet()
    return LiveStations.of(state.channels, emptyList(), state.guide, LiveTvCountry.of(country), mine)
        .also {
            it.prepare()
            known = Known(state.channels, state.guide, country, it)
        }
}

/** Keeps nothing of the lists of whoever has signed out. */
internal fun forgetLiveTvPages() {
    known = null
    alphabet = null
}

/** The code of the country whose channels come first. */
@Composable
internal fun rememberLiveTvCountry(): String? {
    val chosen by LiveTvPlace.chosen.collectAsStateWithLifecycle()
    return chosen ?: remember { deviceCountry()?.code }
}

internal fun LiveTvUiState.viewer(nowMs: Long) = LiveViewer(library.recent, library.favourites, nowMs, hour = 20, isWeekend = false)

/** Null until the channels were gone through once. */
@Composable
internal fun rememberLiveTvPage(state: LiveTvUiState, nowMs: Long): LiveTvPage? {
    val country = rememberLiveTvCountry()
    val everywhere by LiveTvPlace.everywhere.collectAsStateWithLifecycle()
    var ordered by remember(state.profileId) { mutableStateOf<LiveTvPage?>(null) }
    var page by remember(state.profileId) { mutableStateOf<LiveTvPage?>(null) }
    LaunchedEffect(state.channels, state.guide, country, everywhere, nowMs / OrderLastsMs) {
        ordered = if (state.channels.isEmpty()) null else withContext(Dispatchers.Default) {
            val stations = stationsOf(state, country)
            val viewer = state.viewer(nowMs)
            val here = if (everywhere) emptyList() else stations.onNow(everywhere = false, viewer)
            val sports = stations.about(LiveTopic.Sport, LiveViewer(emptyList(), emptyList(), nowMs, 20, false)).map { it.channel }
            LiveTvPage(stations, here.ifEmpty { stations.onNow(everywhere = true, viewer) }, page?.sport, sports, here.isEmpty())
        }
        page = ordered
    }
    // A game that begins or ends moves at once, not with the order. The first time takes a moment, which the page doesn't wait for.
    LaunchedEffect(ordered, nowMs) {
        val now = ordered ?: return@LaunchedEffect
        page = withContext(Dispatchers.Default) { LiveTvPage(now.stations, now.onNow, now.stations.sport(nowMs), now.sportChannels, now.everywhere) }
    }
    return page
}

@Composable
internal fun rememberLiveTvAlphabet(channels: List<LiveTvChannel>): LiveTvAlphabet? {
    var sorted by remember { mutableStateOf(alphabet?.takeIf { it.first === channels }?.second) }
    LaunchedEffect(channels) {
        sorted = alphabet?.takeIf { it.first === channels }?.second
            ?: withContext(Dispatchers.Default) { LiveTvAlphabet(channels) }.also { alphabet = channels to it }
    }
    return sorted
}

/** The favourites in their order, then what was watched last. */
internal fun yourChannels(channels: List<LiveTvChannel>, library: LiveTvLibrary): List<LiveTvChannel> {
    val ids = (library.favourites + library.recent).distinct()
    if (ids.isEmpty()) return emptyList()
    val wanted = ids.toHashSet()
    val byId = HashMap<String, LiveTvChannel>()
    for (channel in channels) if (channel.id in wanted) byId[channel.id] = channel
    return ids.mapNotNull(byId::get).take(YoursAtMost)
}

/** Where in [name] the words of [query] are. */
internal fun foundIn(name: String, query: String): List<IntRange> {
    val plain = name.lowercase().map { PlainLetters[it] ?: it }.joinToString("")
    if (plain.length != name.length) return emptyList()
    return query.plainWords().split(' ').filter(String::isNotEmpty).mapNotNull { word ->
        plain.indexOf(word).takeIf { it >= 0 }?.let { it until it + word.length }
    }
}
