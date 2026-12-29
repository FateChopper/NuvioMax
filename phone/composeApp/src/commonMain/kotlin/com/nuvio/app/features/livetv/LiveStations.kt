package com.nuvio.app.features.livetv

import com.nuvio.app.features.home.MetaPreview

/** Cards in the row on Home, and how many of them are the viewer's own channels. */
private const val InRow = 24
private const val MineInRow = 8

/** The most channels a topic's page lists. */
private const val InTopic = 300

/** A programme that is nearly over makes way for one that isn't. */
private const val NearlyOver = 0.85f

private const val PartOfDayMs = 3L * 60 * 60 * 1000

/** A channel of an add-on, with the topics that its catalog and genres name. */
internal data class AddedChannel(val title: MetaPreview, val topics: Int)

/** One channel with what it is about and what it shows. [title] is what to open when it is an add-on's. */
internal data class LiveStation(
    val channel: LiveTvChannel,
    val title: MetaPreview?,
    val topics: Int,
    val programmes: List<LiveTvProgramme>,
) {
    val id: String get() = channel.id
    val name: String get() = channel.name.withoutCountryLabel().trim()

    fun on(nowMs: Long): LiveTvProgramme? = programmes.firstOrNull { it.isOn(nowMs) }
}

/** What Home shows of the channels: the [row] with what is on, and how many there are of each topic, in order. */
internal data class LiveTvOnHome(
    val row: List<LiveStation> = emptyList(),
    val counts: Map<LiveTopic, Int> = emptyMap(),
)

/** Who is watching, and when. */
internal data class LiveViewer(
    /** The channels watched last, the latest first. */
    val recent: List<String>,
    val favourites: List<String>,
    val nowMs: Long,
    val hour: Int,
    val isWeekend: Boolean,
)

/** What people like to see at this time of the day comes first. */
internal fun liveTopicsAt(hour: Int, isWeekend: Boolean): List<LiveTopic> = when (hour) {
    in 5..9 -> listOf(LiveTopic.News, LiveTopic.Kids, LiveTopic.Country, LiveTopic.Shows, LiveTopic.Music, LiveTopic.Sport, LiveTopic.Films, LiveTopic.Documentary)
    in 10..17 if isWeekend -> listOf(LiveTopic.Sport, LiveTopic.Kids, LiveTopic.Country, LiveTopic.Films, LiveTopic.Shows, LiveTopic.Documentary, LiveTopic.News, LiveTopic.Music)
    in 10..15 -> listOf(LiveTopic.Shows, LiveTopic.News, LiveTopic.Country, LiveTopic.Documentary, LiveTopic.Kids, LiveTopic.Sport, LiveTopic.Films, LiveTopic.Music)
    in 16..18 -> listOf(LiveTopic.Kids, LiveTopic.Sport, LiveTopic.Country, LiveTopic.News, LiveTopic.Shows, LiveTopic.Films, LiveTopic.Music, LiveTopic.Documentary)
    in 19..22 -> listOf(LiveTopic.Films, LiveTopic.Sport, LiveTopic.Country, LiveTopic.Shows, LiveTopic.News, LiveTopic.Documentary, LiveTopic.Music, LiveTopic.Kids)
    else -> listOf(LiveTopic.Films, LiveTopic.Music, LiveTopic.Country, LiveTopic.Documentary, LiveTopic.Sport, LiveTopic.Shows, LiveTopic.News, LiveTopic.Kids)
}

/**
 * Every channel of the playlists and the add-ons once. Going through them takes a moment, because there can be tens of
 * thousands, so nothing here is called on the main thread.
 */
internal class LiveStations private constructor(private val all: List<LiveStation>) {
    val isEmpty: Boolean get() = all.isEmpty()

    /** The channels of [topic], those that show something of it now first. */
    fun about(topic: LiveTopic, viewer: LiveViewer): List<LiveStation> {
        if (topic == LiveTopic.Mine) return ofViewer(viewer.favourites + viewer.recent).take(InTopic)
        val mine = (viewer.favourites + viewer.recent).toHashSet()
        return all.mapNotNull { station ->
            val on = station.on(viewer.nowMs)
            val shows = on != null && on.topics and topic.bit != 0
            // A channel for films is one also while the guide calls its film a drama.
            if (!shows && station.topics and topic.bit == 0) return@mapNotNull null
            val rank = (if (shows) 0 else 8) + (if (station.id in mine) 0 else 4) +
                (if (on != null) 0 else 2) + (if (station.channel.logoUrl != null) 0 else 1)
            rank to station
        }.sortedBy { it.first }.take(InTopic).map { it.second }
    }

    /** The row and the topics for Home. */
    fun pick(viewer: LiveViewer): LiveTvOnHome {
        if (all.isEmpty()) return LiveTvOnHome()
        val order = liveTopicsAt(viewer.hour, viewer.isWeekend)
        val part = viewer.nowMs / PartOfDayMs
        val counts = IntArray(LiveTopic.entries.size)
        val lists = order.map { ArrayList<Ranked>() }
        val bare = ArrayList<Ranked>()
        for (station in all) {
            val on = station.on(viewer.nowMs)
            val shown = on?.topics ?: 0
            val about = station.topics or shown
            LiveTopic.entries.forEach { if (about and it.bit != 0) counts[it.ordinal]++ }
            if (on == null && station.channel.logoUrl == null) continue
            val turn = turnOf(station.id, part)
            if (about == 0) {
                if (station.channel.logoUrl != null) bare += Ranked(turn, station)
                continue
            }
            val ends = if (on != null && on.progress(viewer.nowMs) > NearlyOver) 1 else 0
            val away = if (station.topics and LiveTopic.Country.bit == 0) 1 else 0
            order.forEachIndexed { index, topic ->
                if (about and topic.bit == 0) return@forEachIndexed
                val fit = if (on == null) 4 else if (shown and topic.bit != 0) ends else 2 + ends
                lists[index] += Ranked(((fit * 2L + away) shl TurnBits) or turn, station)
            }
        }
        // Channels that say nothing about themselves are better than none.
        if (lists.all { it.isEmpty() }) lists.first() += bare

        val mine = ofViewer(viewer.favourites + viewer.recent)
        val row = LinkedHashMap<String, LiveStation>()
        ofViewer(viewer.recent.take(4) + viewer.favourites).take(MineInRow).forEach { row[it.id] = it }
        val turns = lists.map { list -> list.sortedBy(Ranked::rank).take(InRow * 2).iterator() }
        while (row.size < InRow) {
            val before = row.size
            for (turn in turns) {
                while (turn.hasNext()) {
                    val station = turn.next().station
                    if (station.id in row) continue
                    row[station.id] = station
                    break
                }
            }
            if (row.size == before) break
        }

        // The topics that the viewer watches move to the front.
        val watched = mine.take(12).map { it.topics or (it.on(viewer.nowMs)?.topics ?: 0) }
        val topics = order.sortedByDescending { topic -> watched.count { it and topic.bit != 0 }.coerceAtMost(3) }
        counts[LiveTopic.Mine.ordinal] = mine.size
        return LiveTvOnHome(
            row = row.values.take(InRow),
            counts = (listOf(LiveTopic.Mine) + topics).filter { counts[it.ordinal] > 0 }.associateWith { counts[it.ordinal] },
        )
    }

    private fun ofViewer(ids: List<String>): List<LiveStation> {
        if (ids.isEmpty()) return emptyList()
        val wanted = ids.toHashSet()
        val known = all.filter { it.id in wanted }.associateBy { it.id }
        return ids.distinct().mapNotNull(known::get)
    }

    private class Ranked(val rank: Long, val station: LiveStation)

    companion object {
        private const val TurnBits = 56

        /** Another number for each channel and part of the day, so that Home doesn't show the same ones all the time. */
        private fun turnOf(id: String, part: Long): Long {
            // Mixed as in SplitMix64, or names that end alike would stay together.
            var mixed = id.fold(part) { hash, char -> hash * 31 + char.code } * -0x61c8864680b583ebL
            mixed = (mixed xor (mixed ushr 30)) * -0x40a7b892e31b1a47L
            mixed = (mixed xor (mixed ushr 27)) * -0x6b2fb644ecceee15L
            return (mixed xor (mixed ushr 31)) ushr (64 - TurnBits)
        }

        /**
         * Puts the channels of the playlists and the add-ons together. One that several have is there once: the
         * playlists' own comes first, and one of [mine] always stays.
         */
        fun of(
            listed: List<LiveTvChannel>,
            added: List<AddedChannel>,
            guide: LiveTvGuide,
            country: LiveTvCountry?,
            mine: Set<String>,
        ): LiveStations {
            val here = LiveTopic.Country.bit
            // Playlists have few groups and many channels. Null for one that has no place on Home.
            val groups = HashMap<String, Int?>()
            val seen = HashSet<String>()
            val names = HashSet<String>()
            val all = ArrayList<LiveStation>(listed.size + added.size)
            listed.forEach { if (it.id in mine) seen += it.identity() }
            for (channel in listed) {
                val ofGroup = groups.getOrPut(channel.group) {
                    if (isAdultLiveTv(channel.group)) null
                    else liveTopicsOf(channel.group) or if (country?.hasGroup(channel.group) == true) here else 0
                } ?: continue
                if (isAdultLiveTv(channel.name)) continue
                val name = guideName(channel.name.withoutCountryLabel())
                names += name
                if (name.isNotEmpty() && !seen.add(channel.identity()) && channel.id !in mine) continue
                var topics = ofGroup
                // "Entertainment" is a group for everything, so the name may say more.
                if (topics and (here or LiveTopic.Shows.bit).inv() == 0) topics = topics or liveTopicsOf(channel.name)
                if (country != null && (country.hasName(channel.name) || country.hasGuide(channel.guideId.orEmpty()))) topics = topics or here
                all += LiveStation(channel, title = null, topics, guide.programmesFor(channel))
            }
            for ((title, about) in added) {
                val name = guideName(title.name.withoutCountryLabel())
                if (name.isNotEmpty() && !names.add(name)) continue
                val channel = title.asChannel()
                val topics = about or if (country?.hasName(title.name) == true) here else 0
                val programmes = guide.programmesFor(channel)
                    .ifEmpty { guide.programmesFor(channel.copy(name = title.name.withoutCountryLabel())) }
                all += LiveStation(channel, title, topics, programmes)
            }
            return LiveStations(all)
        }

        /** Two countries can have a channel of the same name. */
        private fun LiveTvChannel.identity(): String {
            val plain = name.withoutCountryLabel()
            val label = name.removeSuffix(plain)
            return label.ifEmpty { guideId?.substringAfterLast('.', "")?.ifEmpty { null } ?: group } + "|" + guideName(plain)
        }

        private fun MetaPreview.asChannel() = LiveTvChannel(id = id, name = name, streamUrl = "", logoUrl = logo ?: poster)
    }
}
