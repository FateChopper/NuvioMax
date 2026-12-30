package com.nuvio.app.features.livetv

import com.nuvio.app.core.sync.AppForegroundMonitor
import com.nuvio.app.core.sync.AppVisibility
import com.nuvio.app.core.time.isoEpochDay
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.collection.builtin.LiveCollectionId
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.personal.Country
import com.nuvio.app.features.home.personal.deviceCountry
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.WatchProgressClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Sorts the channels of the profile's playlists and add-ons for the live TV collection on Home: what is on now, and the
 * topics with how many channels each has. It follows both, the guide and the time of the day.
 */
internal object LiveTvCollections {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private var job: Job? = null

    private val _onHome = MutableStateFlow(LiveTvOnHome())
    val onHome: StateFlow<LiveTvOnHome> = _onHome.asStateFlow()

    private val _topics = MutableStateFlow<List<LiveTopic>?>(null)

    /** The topics that have channels, in order. Empty until the channels are read, and null when nothing has any. */
    val topics: StateFlow<List<LiveTopic>?> = _topics.asStateFlow()

    private val _stations = MutableStateFlow<LiveStations?>(null)

    /** Every channel. Null until they are read. */
    val stations: StateFlow<LiveStations?> = _stations.asStateFlow()

    /** Someone opened a topic, so the channels are read even when the row is off. */
    private val opened = MutableStateFlow(false)

    /** Where the phone is from and how long Home has to itself first. Tests set others. */
    internal var country: () -> Country? = ::deviceCountry
    internal var startAfterMs = StartAfterMs

    private data class Inputs(val profileId: Int?, val hasPlaylists: Boolean, val requests: List<LiveTvRequest>, val country: LiveTvCountry?)

    /** What the channels are put together from. Compared by identity, as going through them all takes long. */
    private class Lineup(val channels: List<LiveTvChannel>, val guide: LiveTvGuide, val favourites: List<String>, val recent: List<String>) {
        override fun equals(other: Any?) = other is Lineup && other.channels === channels && other.guide === guide &&
            other.favourites == favourites && other.recent == recent

        override fun hashCode() = channels.size
    }

    /** Follows the current profile from now on. It goes on while other pages are open. */
    fun start() {
        if (job?.isActive == true) return
        LibraryRepository.ensureLoaded()
        job = scope.launch {
            LiveTvPlace.chosen.map { LiveTvCountry.of(it ?: country()?.code) }.collectLatest { here ->
                combine(
                    LiveTvRepository.state.map { it.profileId to it.playlists.isNotEmpty() }.distinctUntilChanged(),
                    AddonRepository.uiState.map { it.addons.liveTvRequests(here) }.distinctUntilChanged(),
                ) { (profileId, hasPlaylists), requests -> Inputs(profileId, hasPlaylists, requests, here) }
                    .distinctUntilChanged().collectLatest(::follow)
            }
        }
    }

    /** A page of the collection is open. */
    fun open() {
        opened.value = true
    }

    private suspend fun follow(inputs: Inputs) {
        clear()
        if (inputs.profileId == null || !inputs.hasPlaylists && inputs.requests.isEmpty()) return
        _topics.value = emptyList()
        // Nothing is asked for a row that is turned off.
        HomeCatalogSettingsRepository.uiState.map { home -> home.items.firstOrNull { it.key == "collection_$LiveCollectionId" }?.enabled != false }
            .combine(opened) { isOnHome, isOpen -> isOnHome || isOpen }
            .first { it }
        val kept = AddedChannelStore.load(inputs.profileId, inputs.requests)
        val added = MutableStateFlow(kept?.channels.orEmpty())
        coroutineScope {
            launch { refresh(inputs, added, kept?.readAtMs ?: 0L) }
            combine(
                LiveTvRepository.state.map { Lineup(it.channels, it.guide, it.library.favourites, it.library.recent) }.distinctUntilChanged(),
                added,
                LibraryRepository.uiState.map { library -> library.items.filter { it.type == "tv" || it.type == "channel" }.map { it.id } }.distinctUntilChanged(),
            ) { lineup, others, saved -> Triple(lineup, others, saved) }.collectLatest { (lineup, others, saved) -> sort(lineup, others, saved, inputs.country) }
        }
    }

    /** Keeps the playlists, their guide and the add-ons' channels from getting old. */
    private suspend fun refresh(inputs: Inputs, added: MutableStateFlow<List<AddedChannel>>, readAtMs: Long) {
        var askedAtMs = readAtMs
        LiveTvRepository.alsoGuide(added.value.guideNames())
        delay(startAfterMs) // Home's own rows come first
        while (true) {
            if (inputs.hasPlaylists) LiveTvRepository.open()
            val now = WatchProgressClock.nowEpochMs()
            if (inputs.requests.isNotEmpty() && now - askedAtMs !in 0..AddedLastMs) {
                inputs.requests.ask()?.let { answer ->
                    val channels = answer.after(added.value)
                    // What didn't come is asked for again at the next look.
                    askedAtMs = if (answer.isWhole) now else now - AddedLastMs / 2
                    added.value = channels
                    LiveTvRepository.alsoGuide(channels.guideNames())
                    AddedChannelStore.save(inputs.profileId ?: return, inputs.requests, AddedChannelStore.Kept(askedAtMs, channels))
                }
            }
            delay(CheckEveryMs)
            awaitForeground()
        }
    }

    /** Nobody looks at Home while the app is only playing music or downloading. */
    private suspend fun awaitForeground() {
        AppForegroundMonitor.events().flowOn(Dispatchers.Main).first { it == AppVisibility.Foreground }
    }

    private fun List<AddedChannel>.guideNames() = map { it.title.name.withoutCountryLabel() }

    private suspend fun sort(lineup: Lineup, added: List<AddedChannel>, saved: List<String>, country: LiveTvCountry?) {
        delay(SettleMs) // a playlist arrives in pieces
        val favourites = lineup.favourites + saved
        val stations = LiveStations.of(lineup.channels, added, lineup.guide, country, (favourites + lineup.recent).toHashSet())
        _stations.value = stations.takeUnless { it.isEmpty }
        while (true) {
            val picked = stations.pick(viewer(lineup.recent, favourites))
            _onHome.value = picked
            _topics.value = picked.counts.keys.toList()
            delay(PickLastsMs)
        }
    }

    /** The channels of [topic] now, the best first. */
    suspend fun about(topic: LiveTopic, stations: LiveStations): List<LiveStation> = withContext(Dispatchers.Default) {
        val library = LiveTvRepository.state.value.library
        val saved = LibraryRepository.uiState.value.items.filter { it.type == "tv" || it.type == "channel" }.map { it.id }
        stations.about(topic, viewer(library.recent, library.favourites + saved))
    }

    /** The sport that is on now and later. */
    suspend fun sport(stations: LiveStations, nowMs: Long): LiveSport = withContext(Dispatchers.Default) { stations.sport(nowMs) }

    private fun viewer(recent: List<String>, favourites: List<String>): LiveViewer {
        val now = WatchProgressClock.nowEpochMs()
        val today = CurrentDateProvider.todayIsoDate()
        val hour = CurrentDateProvider.localStartOfDayEpochMs(today)?.let { ((now - it) / HourMs).toInt() } ?: 20
        // 1 January 1970 was a Thursday.
        return LiveViewer(recent, favourites, now, hour, isWeekend = (isoEpochDay(today) + 3).mod(7) >= 5)
    }

    private fun clear() {
        _stations.value = null
        _onHome.value = LiveTvOnHome()
        _topics.value = null
    }

    /** Stops following. For tests. */
    internal fun stop() {
        job?.cancel()
        job = null
        opened.value = false
        country = ::deviceCountry
        startAfterMs = StartAfterMs
        clear()
    }

    private const val HourMs = 60L * 60 * 1000
    private const val StartAfterMs = 4_000L
    private const val SettleMs = 600L
    private const val CheckEveryMs = HourMs / 2
    private const val AddedLastMs = HourMs
    private const val PickLastsMs = HourMs / 6
}
