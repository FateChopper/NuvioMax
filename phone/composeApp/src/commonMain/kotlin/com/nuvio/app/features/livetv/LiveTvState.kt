package com.nuvio.app.features.livetv

import kotlin.concurrent.Volatile

/** Which channels the list shows. */
internal sealed interface LiveTvFilter {
    data object All : LiveTvFilter
    data object Favourites : LiveTvFilter
    data class Group(val name: String) : LiveTvFilter
}

internal data class LiveTvUiState(
    val profileId: Int? = null,
    val library: LiveTvLibrary = LiveTvLibrary(),
    /** Channels by playlist id, for the playlists read so far. */
    val channelsByPlaylist: Map<String, List<LiveTvChannel>> = emptyMap(),
    val problems: Map<String, LiveTvProblem> = emptyMap(),
    /** Playlists being read or updated. */
    val busy: Set<String> = emptySet(),
    val guide: LiveTvGuide = LiveTvGuide(),
    /** Kept here so the player's channel list shows the same channels as the tab. */
    val filter: LiveTvFilter = LiveTvFilter.All,
) {
    val playlists: List<LiveTvPlaylist> get() = library.playlists

    private val lineup: LiveTvLineup by lazy { LiveTvLineup.of(playlists.mapNotNull { channelsByPlaylist[it.id] }) }

    /** The same list for as long as the playlists hold the same channels. */
    val channels: List<LiveTvChannel> get() = lineup.channels

    val groups: List<String> get() = lineup.groups

    val favourites: Set<String> by lazy { library.favourites.toHashSet() }

    /** The channels of [filter] whose name holds every word of [query]. */
    fun shown(query: String = ""): List<LiveTvChannel> {
        val filtered = when (filter) {
            LiveTvFilter.All -> channels
            LiveTvFilter.Favourites -> {
                val byId = channels.associateBy { it.id }
                library.favourites.mapNotNull(byId::get)
            }
            is LiveTvFilter.Group -> channels.filter { it.group == filter.name }
        }
        return filtered.named(query)
    }
}

/** Those whose name holds every word of [query]. */
internal fun List<LiveTvChannel>.named(query: String): List<LiveTvChannel> {
    val words = query.split(' ').filter(String::isNotBlank)
    return if (words.isEmpty()) this else filter { channel -> words.all { channel.name.contains(it, ignoreCase = true) } }
}

/** All playlists' channels in one list. Kept while they stay the same, because the state changes far more often. */
private class LiveTvLineup(private val parts: List<List<LiveTvChannel>>) {
    val channels: List<LiveTvChannel> = parts.singleOrNull() ?: parts.flatten()
    val groups: List<String> = channels.mapTo(LinkedHashSet()) { it.group }.filter(String::isNotBlank)

    companion object {
        @Volatile
        private var last: LiveTvLineup? = null

        fun of(parts: List<List<LiveTvChannel>>): LiveTvLineup =
            last?.takeIf { it.parts.size == parts.size && it.parts.indices.all { index -> it.parts[index] === parts[index] } }
                ?: LiveTvLineup(parts).also { last = it }
    }
}
