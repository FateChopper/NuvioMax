package com.nuvio.app.features.journal

import com.nuvio.app.core.time.isoDateFromEpochDay
import com.nuvio.app.core.time.isoEpochDay
import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watched.isEpisode

/** One title on one day: a film, or a series with the episodes marked that day. */
internal data class JournalEntry(
    val id: String,
    val type: String,
    val name: String,
    val poster: String?,
    /** Season and episode, in order. Empty for a film. */
    val episodes: List<Pair<Int, Int>>,
    val markedAt: Long,
)

internal data class JournalDay(val epochDay: Long, val entries: List<JournalEntry>)

/** How many films and episodes one month holds. [month] runs from 1 to 12. */
internal data class JournalMonth(val year: Int, val month: Int, val count: Int) {
    val isoDate get() = "$year-${month.toString().padStart(2, '0')}-01"
}

internal data class WatchJournal(
    val films: Int = 0,
    val episodes: Int = 0,
    val series: Int = 0,
    val currentStreak: Int = 0,
    val longestStreak: Int = 0,
    val months: List<JournalMonth> = emptyList(),
    val days: List<JournalDay> = emptyList(),
) {
    val isEmpty get() = films == 0 && episodes == 0
}

private const val JournalMonths = 12

/**
 * A profile's own watch history and totals, worked out on the device from its watched marks.
 * [localDate] gives the ISO date of a moment where the person lives. Idea from Nuvio Pro (GPL-3.0).
 */
internal fun watchJournal(items: List<WatchedItem>, today: Long, localDate: (Long) -> String?): WatchJournal {
    if (items.isEmpty()) return WatchJournal()
    val dayOf = HashMap<Long, Long?>()
    val byDay = items.filter { it.markedAtEpochMs > 0 }
        .groupBy { item ->
            // Whole seasons share one moment, so the date is worked out once for them.
            dayOf.getOrPut(item.markedAtEpochMs) { localDate(item.markedAtEpochMs)?.let(::isoEpochDay) }
        }
    val days = byDay.entries.mapNotNull { (day, marks) -> day?.let { JournalDay(it, marks.toEntries()) } }
        .sortedByDescending(JournalDay::epochDay)
    val dates = days.mapTo(HashSet(), JournalDay::epochDay)
    val (episodes, others) = items.partition(WatchedItem::isEpisode)
    return WatchJournal(
        films = others.filter { it.type == "movie" }.distinctBy(WatchedItem::id).size,
        episodes = episodes.distinctBy { Triple(it.id, it.season, it.episode) }.size,
        series = episodes.distinctBy(WatchedItem::id).size,
        currentStreak = streakEndingAt(if (today in dates) today else today - 1, dates),
        longestStreak = dates.filter { it + 1 !in dates }.maxOfOrNull { streakEndingAt(it, dates) } ?: 0,
        months = lastMonths(days, today),
        days = days,
    )
}

private fun List<WatchedItem>.toEntries(): List<JournalEntry> = groupBy { it.type to it.id }
    .map { (key, marks) ->
        val latest = marks.maxBy(WatchedItem::markedAtEpochMs)
        JournalEntry(
            id = key.second,
            type = key.first,
            name = latest.name,
            poster = marks.firstNotNullOfOrNull { it.poster?.takeIf(String::isNotBlank) },
            episodes = marks.mapNotNull { mark -> mark.season?.let { season -> mark.episode?.let { season to it } } }
                .distinct()
                .sortedWith(compareBy({ it.first }, { it.second })),
            markedAt = latest.markedAtEpochMs,
        )
    }
    .sortedByDescending(JournalEntry::markedAt)

internal fun streakEndingAt(day: Long, dates: Set<Long>): Int {
    var length = 0
    while (day - length in dates) length++
    return length
}

/** The last twelve months, oldest first, with the empty ones in place. */
private fun lastMonths(days: List<JournalDay>, today: Long): List<JournalMonth> {
    val counts = HashMap<Int, Int>()
    for (day in days) {
        counts.add(monthIndex(day.epochDay), day.entries.sumOf { maxOf(1, it.episodes.size) })
    }
    val last = monthIndex(today)
    return (last - JournalMonths + 1..last).map { JournalMonth(it / 12, it % 12 + 1, counts[it] ?: 0) }
}

private fun HashMap<Int, Int>.add(key: Int, amount: Int) {
    this[key] = (this[key] ?: 0) + amount
}

private fun monthIndex(epochDay: Long): Int {
    val (year, month) = isoDateFromEpochDay(epochDay).split('-')
    return year.toInt() * 12 + month.toInt() - 1
}

/** "S1 E2 to E5" needs a run of episodes in one season; other days list their count instead. */
internal fun JournalEntry.episodeRun(): Triple<Int, Int, Int>? {
    val (season, first) = episodes.firstOrNull() ?: return null
    val last = episodes.last()
    val isRun = last.first == season && last.second - first == episodes.size - 1
    return if (isRun) Triple(season, first, last.second) else null
}
