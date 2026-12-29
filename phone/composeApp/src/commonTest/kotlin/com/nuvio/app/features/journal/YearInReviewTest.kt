package com.nuvio.app.features.journal

import com.nuvio.app.core.time.isoDateFromEpochDay
import com.nuvio.app.core.time.isoEpochDay
import com.nuvio.app.features.watched.WatchedItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class YearInReviewTest {
    private val dayMs = 86_400_000L
    private fun at(date: String, minutes: Int) = isoEpochDay(date) * dayMs + minutes * 60_000L
    private fun film(id: String, date: String) = WatchedItem(id, "movie", id, markedAtEpochMs = at(date, 0))
    private fun episode(id: String, episode: Int, date: String) =
        WatchedItem(id, "series", id, season = 1, episode = episode, markedAtEpochMs = at(date, episode))

    private val journal = watchJournal(
        listOf(
            film("old", "2025-12-31"),
            film("first", "2026-01-01"), film("first", "2026-06-01"),
            episode("a", 1, "2026-02-01"), episode("a", 2, "2026-02-01"), episode("a", 3, "2026-02-02"),
            episode("a", 1, "2026-02-03"),
            episode("b", 1, "2026-02-05"),
            film("last", "2026-11-05"),
        ),
        isoEpochDay("2026-12-25"),
    ) { isoDateFromEpochDay(it / dayMs) }

    @Test
    fun theYearsAreTheOnesWithAnythingWatched() {
        assertEquals(listOf(2026, 2025), journal.years())
    }

    @Test
    fun aYearCountsItsOwnTitlesOnce() {
        val year = journal.review(2026)
        assertEquals(listOf(2, 4, 2), listOf(year.films, year.episodes, year.series))
        assertEquals(7, year.days)
        assertEquals(3, year.longestStreak)
        assertEquals(listOf("a" to 3, "b" to 1), year.topSeries.map { it.entry.id to it.episodes })
        assertEquals("first" to "last", year.first?.id to year.last?.id)
    }

    @Test
    fun theMonthsRunFromJanuaryToDecember() {
        val months = journal.review(2026).months
        assertEquals((1..12).toList(), months.map { it.month })
        assertEquals(listOf(1, 5, 0, 0, 0, 1), months.take(6).map { it.count })
    }

    @Test
    fun theBusiestDayHasTheMostEpisodes() {
        assertEquals(isoEpochDay("2026-02-01"), journal.review(2026).busiestDay?.epochDay)
        assertNull(journal.review(2025).busiestDay)
    }
}
