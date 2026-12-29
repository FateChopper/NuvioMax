package com.nuvio.app.features.journal

import com.nuvio.app.core.time.isoDateFromEpochDay

/** What one calendar year of the journal holds. */
internal data class YearInReview(
    val year: Int,
    val films: Int,
    val episodes: Int,
    val series: Int,
    /** Days on which something was watched. */
    val days: Int,
    val longestStreak: Int,
    /** The most episodes on one day, and that day. Null without episodes. */
    val busiestDay: JournalDay?,
    /** January to December. */
    val months: List<JournalMonth>,
    /** The series with the most episodes, the most first. */
    val topSeries: List<YearTitle>,
    /** The first and the last title of the year. */
    val first: JournalEntry?,
    val last: JournalEntry?,
)

internal data class YearTitle(val entry: JournalEntry, val episodes: Int)

private const val TopSeries = 5

private fun JournalEntry.weight() = maxOf(1, episodes.size)

private fun JournalDay.year() = isoDateFromEpochDay(epochDay).substringBefore('-').toInt()

/** The years with anything watched, the newest first. */
internal fun WatchJournal.years(): List<Int> = days.map { it.year() }.distinct()

/** [year] of the journal, worked out on the device. The idea is from Arc (GPL-3.0). */
internal fun WatchJournal.review(year: Int): YearInReview {
    // Newest first, as the journal is.
    val own = days.filter { it.year() == year }
    val entries = own.flatMap(JournalDay::entries)
    val dates = own.mapTo(HashSet(), JournalDay::epochDay)
    val series = entries.filter { it.episodes.isNotEmpty() }.groupBy(JournalEntry::id)
    val counts = own.groupBy { isoDateFromEpochDay(it.epochDay).split('-')[1].toInt() }
        .mapValues { (_, days) -> days.sumOf { day -> day.entries.sumOf { it.weight() } } }
    return YearInReview(
        year = year,
        films = entries.filter { it.type == "movie" }.distinctBy(JournalEntry::id).size,
        episodes = series.values.sumOf { it.distinctEpisodes() },
        series = series.size,
        days = own.size,
        longestStreak = dates.filter { it + 1 !in dates }.maxOfOrNull { streakEndingAt(it, dates) } ?: 0,
        busiestDay = own.filter { day -> day.entries.any { it.episodes.isNotEmpty() } }
            .maxByOrNull { day -> day.entries.sumOf { it.episodes.size } },
        months = (1..12).map { JournalMonth(year, it, counts[it] ?: 0) },
        topSeries = series.values
            .map { YearTitle(it.first(), it.distinctEpisodes()) }
            .sortedByDescending(YearTitle::episodes)
            .take(TopSeries),
        first = own.lastOrNull()?.entries?.lastOrNull(),
        last = own.firstOrNull()?.entries?.firstOrNull(),
    )
}

private fun List<JournalEntry>.distinctEpisodes() = flatMap(JournalEntry::episodes).distinct().size
