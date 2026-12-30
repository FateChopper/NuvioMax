package com.nuvio.app.features.livetv

import com.nuvio.app.features.home.MetaPreview
import kotlin.math.abs

/** Cards in the row on Home, and how many of them are the viewer's own channels. */
private const val InRow = 24
private const val MineInRow = 8

/** The most channels a topic's page lists. */
private const val InTopic = 300

/** A programme that is nearly over makes way for one that isn't. */
private const val NearlyOver = 0.85f

private const val LaterMs = 12L * 60 * 60 * 1000
private const val LongestEventMs = 7L * 60 * 60 * 1000
private const val SameStartMs = 15L * 60 * 1000
private const val SameGameMs = 90L * 60 * 1000
/** The most of one sport that a page lists of what comes later. */
private const val LaterEvents = 30

/** For how long the programmes that were gone through reach far enough. */
private const val ShowsLastMs = 30L * 60 * 1000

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

    /** Whether it is from the viewer's country. */
    val isHere: Boolean get() = topics and LiveTopic.Country.bit != 0

    fun on(nowMs: Long): LiveTvProgramme? = programmes.firstOrNull { it.isOn(nowMs) }
}

/** What Home shows of the channels: the [row] with what is on, and how many there are of each topic, in order. */
internal data class LiveTvOnHome(
    val row: List<LiveStation> = emptyList(),
    val counts: Map<LiveTopic, Int> = emptyMap(),
)

/** One game or race, with the channels that show it. */
internal data class LiveEvent(
    val title: String,
    val startMs: Long,
    val endMs: Long,
    /** The own country's first. */
    val stations: List<LiveStation>,
    val kind: LiveSportKind = LiveSportKind.Other,
    /** The programme's title when the guide names the game only in its description. */
    val caption: String? = null,
    val isGame: Boolean = false,
    /** The guide says that it is live, not only that it is on. */
    val isLive: Boolean = false,
)

/** What is on, and what is [later], by time and with up to [LaterEvents] of each sport. */
internal data class LiveSport(val live: List<LiveEvent> = emptyList(), val later: List<LiveEvent> = emptyList()) {
    /** What to show of all sports together of what comes later. */
    val soon: List<LiveEvent> by lazy { later.nearest(LaterEvents) }

    /** What is on now by sport, the one with the own country's and the most games first, and what is no known sport last. */
    val kinds: List<Pair<LiveSportKind, List<LiveEvent>>> by lazy {
        live.groupBy { it.kind }.toList()
            .sortedWith(compareBy({ it.first == LiveSportKind.Other }, { !it.second.first().stations.first().isHere }, { -it.second.count(LiveEvent::isGame) }, { it.first }))
    }
}

/** The [count] that someone wants to see most, by time: the own country's before the others, and games before the rest. */
internal fun List<LiveEvent>.nearest(count: Int): List<LiveEvent> =
    sortedWith(compareByDescending<LiveEvent> { it.stations.first().isHere }.thenByDescending { it.isGame }.thenBy { it.startMs }).take(count).sortedBy { it.startMs }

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

    private val byId by lazy { all.associateBy { it.id } }

    /** How many channels there are of each topic. */
    val counts: Map<LiveTopic, Int> by lazy {
        val counts = IntArray(LiveTopic.entries.size)
        for (station in all) LiveTopic.entries.forEach { if (station.topics and it.bit != 0) counts[it.ordinal]++ }
        LiveTopic.entries.filter { counts[it.ordinal] > 0 }.associateWith { counts[it.ordinal] }
    }

    operator fun get(id: String): LiveStation? = byId[id]

    /** Works out what a page asks for while it is drawn. */
    fun prepare() {
        byId
        counts
    }

    /**
     * What is on in the viewer's own country, or [everywhere], where the own country is first. Those with a programme and a
     * logo come first, then it is the playlist's order: a list that stays the same can be learnt.
     */
    fun onNow(everywhere: Boolean, viewer: LiveViewer): List<LiveStation> {
        val here = LiveTopic.Country.bit
        return all.filter { everywhere || it.topics and here != 0 }.map { station ->
            val on = station.on(viewer.nowMs)
            val away = if (station.topics and here != 0) 0L else 4L
            Ranked(away + (if (on != null) 0L else 2L) + (if (station.channel.logoUrl != null) 0L else 1L), station)
        }.sortedBy(Ranked::rank).take(InTopic).map(Ranked::station)
    }

    /** The channels that have a programme to show in the guide: the viewer's own, then those of the country. */
    fun withGuide(viewer: LiveViewer): List<LiveStation> {
        val mine = (viewer.favourites + viewer.recent).distinct().withIndex().associate { it.value to it.index }
        return all.filter { station -> station.programmes.any { it.endMs > viewer.nowMs } }
            .sortedBy { station -> mine[station.id] ?: if (station.topics and LiveTopic.Country.bit != 0) mine.size else mine.size + 1 }
    }

    private class Shown(val station: LiveStation, val programme: LiveTvProgramme, val show: LiveSportShow)

    private class SportShows(val untilMs: Long, val shown: List<Shown>)

    @Volatile
    private var sportShows: SportShows? = null

    /** Every programme of the next hours that is sport, with what it shows. Kept for a while, as [sport] is asked for every minute. */
    private fun sportShowsAt(nowMs: Long): List<Shown> {
        sportShows?.let { if (nowMs in it.untilMs - ShowsLastMs..it.untilMs) return it.shown }
        val until = nowMs + ShowsLastMs
        val sport = LiveTopic.Sport.bit
        val shown = ArrayList<Shown>()
        for (station in all) {
            for (programme in station.programmes) {
                if (programme.endMs <= nowMs || programme.startMs > until + LaterMs) continue
                val about = programme.topics
                if (about and sport == 0 && (about != 0 || station.topics and sport == 0 && !programme.isSportByTitle())) continue
                if (about and LiveTopic.News.bit != 0 || programme.endMs - programme.startMs > LongestEventMs) continue
                shown += Shown(station, programme, liveSportShowOf(programme, station.channel) ?: continue)
            }
        }
        sportShows = SportShows(until, shown)
        return shown
    }

    /** What is on now and later in sport, one entry for all channels that show the same. */
    fun sport(nowMs: Long): LiveSport {
        val live = LinkedHashMap<String, MutableList<Shown>>()
        val later = LinkedHashMap<String, MutableList<MutableList<Shown>>>()
        for (shown in sportShowsAt(nowMs)) {
            val programme = shown.programme
            if (programme.endMs <= nowMs || programme.startMs > nowMs + LaterMs) continue
            if (programme.isOn(nowMs)) {
                live.getOrPut(shown.show.key) { ArrayList() } += shown
            } else {
                // One channel begins with the talk before the game, another with the game.
                val same = later.getOrPut(shown.show.key) { ArrayList() }
                val apart = if (shown.show.isGame) SameGameMs else SameStartMs
                val group = same.firstOrNull { abs(it.first().programme.startMs - programme.startMs) < apart }
                if (group != null) group += shown else same += mutableListOf(shown)
            }
        }
        val soon = nowMs + SameGameMs
        return LiveSport(
            // The own country's first, then games, and what more channels show is what more people want to see.
            live = live.values.map { it.asEvent() }.sortedWith(
                compareByDescending<LiveEvent> { it.stations.first().isHere }.thenByDescending { it.isGame }.thenByDescending { it.isLive }
                    .thenByDescending { it.stations.size }.thenByDescending { it.startMs },
            ),
            later = later.flatMap { (key, groups) -> groups.filterNot { key in live && it.first().programme.startMs < soon } }
                .map { it.asEvent() }
                .groupBy { it.kind }.flatMap { (_, events) -> events.nearest(LaterEvents) }.sortedBy { it.startMs },
        )
    }

    private fun List<Shown>.asEvent(): LiveEvent {
        val here = sortedBy { if (it.station.isHere) 0 else 1 }
        val first = here.first()
        return LiveEvent(
            first.show.title, first.programme.startMs, first.programme.endMs, here.map { it.station }.distinctBy { it.id },
            // One channel may say more than the other.
            kind = firstOrNull { it.show.kind != LiveSportKind.Other }?.show?.kind ?: LiveSportKind.Other,
            caption = first.show.caption,
            isGame = first.show.isGame,
            isLive = any { it.show.isLive },
        )
    }

    /** The channels of [topic]: the viewer's own and those of the country before the others, each with those that show something of it now first. */
    fun about(topic: LiveTopic, viewer: LiveViewer): List<LiveStation> {
        if (topic == LiveTopic.Mine) return ofViewer(viewer.favourites + viewer.recent).take(InTopic)
        val mine = (viewer.favourites + viewer.recent).toHashSet()
        return all.mapNotNull { station ->
            val on = station.on(viewer.nowMs)
            val shows = on != null && on.topics and topic.bit != 0
            // A channel for films is one also while the guide calls its film a drama.
            if (!shows && station.topics and topic.bit == 0) return@mapNotNull null
            val isMine = station.id in mine
            val rank = (if (isMine || station.topics and LiveTopic.Country.bit != 0) 0 else 16) + (if (shows) 0 else 8) + (if (isMine) 0 else 4) +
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
                lists[index] += Ranked(((away * AwayRank + fit) shl TurnBits) or turn, station)
            }
        }
        // Channels that say nothing about themselves are better than none.
        if (lists.all { it.isEmpty() }) lists.first() += bare

        val mine = ofViewer(viewer.favourites + viewer.recent)
        val row = LinkedHashMap<String, LiveStation>()
        ofViewer(viewer.recent.take(4) + viewer.favourites).take(MineInRow).forEach { row[it.id] = it }
        val ranked = lists.map { list -> list.sortedBy(Ranked::rank).take(InRow * 2) }
        // The other countries only fill what the own one leaves.
        for (isAway in listOf(false, true)) {
            val turns = ranked.map { list -> list.filter { (it.rank shr TurnBits >= AwayRank) == isAway }.iterator() }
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

        /** More than how well a channel fits a topic can count. */
        private const val AwayRank = 8L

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
                if (country != null && (country.hasName(channel.name, channel.group) || country.hasGuide(channel.guideId.orEmpty()) || country.isIn(channel.country))) topics = topics or here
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
