package com.nuvio.app.features.journal

import com.nuvio.app.core.time.isoDateFromEpochDay
import com.nuvio.app.core.time.isoEpochDay
import com.nuvio.app.features.watched.WatchedItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WatchJournalTest {
    private val dayMs = 86_400_000L
    private val today = isoEpochDay("2026-12-25")
    private fun at(day: Long, minutes: Long = 0) = day * dayMs + minutes * 60_000
    private fun film(id: String, day: Long) = WatchedItem(id, "movie", "Film $id", markedAtEpochMs = at(day))
    private fun episode(id: String, season: Int, episode: Int, day: Long) =
        WatchedItem(id, "series", "Show $id", season = season, episode = episode, markedAtEpochMs = at(day, episode.toLong()))
    private fun journal(items: List<WatchedItem>) = watchJournal(items, today) { isoDateFromEpochDay(it / dayMs) }

    @Test
    fun totalsCountEachTitleOnce() {
        val result = journal(listOf(film("a", today), film("a", today - 9), episode("s", 1, 1, today), episode("s", 1, 2, today)))
        assertEquals(Triple(1, 2, 1), Triple(result.films, result.episodes, result.series))
    }

    @Test
    fun aDayGroupsTheEpisodesOfAShow() {
        val day = journal(listOf(episode("s", 1, 3, today), episode("s", 1, 2, today), film("a", today))).days.single()
        assertEquals(listOf("s", "a"), day.entries.map { it.id })
        assertEquals(Triple(1, 2, 3), day.entries.first().episodeRun())
        assertNull(day.entries.last().episodeRun())
    }

    @Test
    fun episodesWithAGapAreNoRun() {
        val entry = journal(listOf(episode("s", 1, 1, today), episode("s", 1, 4, today))).days.single().entries.single()
        assertNull(entry.episodeRun())
    }

    @Test
    fun aStreakStaysAliveUntilTheDayIsOver() {
        val result = journal((1L..3L).map { film("$it", today - it) } + (10L..14L).map { film("$it", today - it) })
        assertEquals(3, result.currentStreak)
        assertEquals(5, result.longestStreak)
        assertEquals(0, journal(listOf(film("a", today - 2))).currentStreak)
    }

    @Test
    fun theChartHoldsTwelveMonthsAndCountsEpisodes() {
        val months = journal(
            listOf(film("a", today), episode("s", 1, 1, today), episode("s", 1, 2, today), film("old", isoEpochDay("2025-11-30")),
                film("first", isoEpochDay("2026-01-01"))),
        ).months
        assertEquals(12, months.size)
        assertEquals(JournalMonth(2026, 1, 1), months.first())
        assertEquals(JournalMonth(2026, 12, 3), months.last())
        assertEquals("2026-01-01", months.first().isoDate)
    }

    @Test
    fun anEmptyHistoryIsEmpty() {
        assertTrue(journal(emptyList()).isEmpty)
    }
}
