package com.nuvio.app.features.livetv

import com.nuvio.app.features.usenet.UsenetText

/** What a search found, the best first. */
internal class LiveTvFound(val channels: List<LiveTvChannel>, val groups: List<String>)

/**
 * Finds [channels] by name, number and group, whatever group is open. Making one takes a moment with tens of
 * thousands of channels, and each search after that a few milliseconds. The TV and desktop app has the same rules.
 */
internal class LiveTvSearch(private val channels: List<LiveTvChannel>, private val groups: List<String>) {
    private val names = Array(channels.size) { searchable(channels[it].name) }
    private val groupNames = groups.associateWith(::searchable)

    /** Channels whose name or group holds every word of [query]. Only digits also find the channel's number. */
    fun find(query: String, favourites: Set<String>): LiveTvFound {
        val words = searchable(query).split(' ').filter(String::isNotEmpty)
        if (words.isEmpty()) return LiveTvFound(channels, emptyList())
        val text = words.joinToString(" ")
        val number = text.takeIf { it.all { char -> char in '0'..'9' } }?.let(::plainNumber)
        // Favourites and the others of each match, best match first.
        val found = Array(Match.entries.size * 2) { mutableListOf<LiveTvChannel>() }
        channels.forEachIndexed { index, channel ->
            val match = matchOf(names[index], groupNames[channel.group].orEmpty(), channel.number, words, text, number) ?: return@forEachIndexed
            found[match.ordinal * 2 + if (channel.id in favourites) 0 else 1] += channel
        }
        repeat(2) { found[Match.NumberStart.ordinal * 2 + it].sortBy { channel -> channel.number?.let(::plainNumber)?.length } }
        return LiveTvFound(found.flatMap { it }, groups.filter { group -> words.all { it in groupNames.getValue(group) } })
    }

    private enum class Match { Number, NumberStart, NameStart, Name, Group }

    private fun matchOf(name: String, group: String, channelNumber: String?, words: List<String>, text: String, number: String?): Match? {
        if (number != null && channelNumber != null) {
            val own = plainNumber(channelNumber)
            if (own == number) return Match.Number
            if (own.startsWith(number)) return Match.NumberStart
        }
        return when {
            name.startsWith(text) -> Match.NameStart
            words.all { it in name } -> Match.Name
            words.all { it in name || it in group } -> Match.Group
            else -> null
        }
    }
}

/** 007 is channel 7. */
private fun plainNumber(number: String): String = number.trimStart('0').ifEmpty { "0" }

/** [text] without capitals and accents, so that "telé" finds "TELE". */
private fun searchable(text: String): String {
    val small = text.trim().lowercase()
    if (small.all { it.code < 0x80 }) return small
    return UsenetText.decomposed(small).filterNot { it.category == CharCategory.NON_SPACING_MARK }
}
