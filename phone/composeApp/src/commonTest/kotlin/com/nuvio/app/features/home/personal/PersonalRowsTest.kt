package com.nuvio.app.features.home.personal

import com.nuvio.app.features.collection.builtin.BuiltInCatalog
import com.nuvio.app.features.collection.builtin.BuiltInFolder
import com.nuvio.app.features.collection.builtin.BuiltInIdPrefix
import com.nuvio.app.features.collection.builtin.builtInFolder
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.library.LibrarySection
import com.nuvio.app.features.library.LibrarySourceMode
import com.nuvio.app.features.library.LibraryUiState
import com.nuvio.app.features.tracking.TrackingLibraryTab
import com.nuvio.app.features.tracking.TrackingLibraryTabKind
import com.nuvio.app.features.tracking.TrackingListStatus
import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PersonalRowsTest {
    private fun title(id: String, name: String = id, year: Int? = null, type: String = "movie", rating: String? = null, vararg genres: String) =
        MetaPreview(id, type, name, poster = "https://img/$id.jpg", releaseInfo = year?.toString(), imdbRating = rating, genres = genres.toList())

    private fun titles(vararg ids: String) = ids.map { title(it) }

    private fun seen(id: String, at: Long, name: String = id, type: String = "movie", episode: Int? = null) =
        WatchedItem(id, type, name, season = episode?.let { 1 }, episode = episode, markedAtEpochMs = at)

    private fun progress(id: String, at: Long, percent: Float) = WatchProgressEntry(
        contentType = "movie", parentMetaId = id, parentMetaType = "movie", videoId = id, title = id,
        lastPositionMs = 0, durationMs = 0, lastUpdatedEpochMs = at, progressPercent = percent,
    )

    private fun saved(id: String, at: Long = 0, status: TrackingListStatus? = null, genres: List<String> = emptyList()) =
        LibraryItem(id, "movie", id, savedAtEpochMs = at, status = status, genres = genres)

    @Test
    fun aSeriesCountsOnceByItsLastEpisodeAndAShortTryIsNoTaste() {
        val taste = tasteOf(
            watched = listOf(seen("tt1", 10), seen("tt2", 5, type = "series", episode = 1), seen("tt2", 20, type = "series", episode = 2)),
            progress = listOf(progress("tt3", 30, percent = 4f), progress("tt4", 15, percent = 50f), progress("nuvio-server:1", 40, 90f)),
            library = LibraryUiState(items = listOf(saved("tt3"), saved("tt5", 1), saved("tt6", 9), saved("tt7", status = TrackingListStatus.DROPPED))),
            tabs = emptyList(),
        )
        assertEquals(listOf("tt2", "tt4", "tt1"), taste.watched.map { it.id }.filter { it.startsWith("tt") })
        assertTrue("tt3" in taste.started.map { it.id })
        assertEquals(listOf("tt5", "tt6"), taste.watchlist.map { it.id }.sorted())
    }

    @Test
    fun aTrackersListsBecomeRowsButItsStatusesDoNot() {
        fun tab(key: String, kind: TrackingLibraryTabKind) = TrackingLibraryTab(key, key, null, kind)
        val library = LibraryUiState(
            sourceMode = LibrarySourceMode.TRAKT,
            items = listOf(saved("tt1", 1), saved("tt2", 2), saved("tt3", 3)),
            sections = listOf(
                LibrarySection("watchlist", "Watchlist", listOf(saved("tt1", 1), saved("tt2", 2))),
                LibrarySection("mine", "Rainy days", listOf(saved("tt3"))),
                LibrarySection("done", "Completed", listOf(saved("tt3"))),
            ),
        )
        val tabs = listOf(tab("watchlist", TrackingLibraryTabKind.WATCHLIST), tab("mine", TrackingLibraryTabKind.PERSONAL), tab("done", TrackingLibraryTabKind.STATUS))
        val taste = tasteOf(emptyList(), emptyList(), library, tabs)
        assertEquals(listOf("tt2", "tt1"), taste.watchlist.map { it.id })
        assertEquals(listOf("Rainy days"), taste.lists.map { it.displayTitle })
    }

    @Test
    fun theSecondSeedChangesFromDayToDayAndTheFirstStays() {
        val taste = Taste(watched = (1..5).map { WatchedTitle("tt$it", "movie", "$it") })
        val (first, second) = taste.seeds("2026-12-24")
        val (tomorrow, other) = taste.seeds("2026-12-25")
        assertEquals("tt1", first?.id)
        assertEquals("tt1", tomorrow?.id)
        assertNotEquals(second, other)
        assertNotEquals("tt1", second?.id)
        assertEquals(null to null, Taste().seeds("2026-12-24"))
    }

    @Test
    fun whatWasWatchedLastDecidesTheFavoriteGenre() {
        val genres = mapOf("a" to listOf("Science Fiction"), "b" to listOf("Sci-Fi & Fantasy"), "c" to listOf("Horror"))
        val taste = Taste(
            watched = listOf("a", "b", "c").map { WatchedTitle(it, "movie", it) },
            saved = listOf(saved("d", genres = listOf("Horror")), saved("e", genres = listOf("Comedy"))),
        )
        val order = taste.favoriteGenres { genres[it.id].orEmpty() }.map { it.id }
        assertEquals("genre-scifi", order.first())
        assertTrue(order.indexOf("genre-horror") < order.indexOf("genre-comedy"))
        assertFalse("genre-western" in order)
        assertTrue(Taste().favoriteGenres { emptyList() }.isEmpty())
    }

    @Test
    fun aTitleIsTheSameWhicheverIdItComesWith() {
        val set = TitleSet()
        set.add("tt0137523", "movie", "Fight Club", 1999)
        assertTrue(title("tmdb:550", "Fight club", 1999) in set)
        assertTrue(title("tmdb:550", "Fight Club", 2000) in set)
        assertFalse(title("tmdb:9", "Fight Club", 2015) in set)
        assertFalse(title("tmdb:9", "Fight Club", 1999, type = "series") in set)
    }

    @Test
    fun nothingWatchedIsSuggestedAndNothingTwice() {
        val rows = listOf(
            PersonalRow("because", "Because", titles("a", "b", "c", "d", "e", "saved")),
            PersonalRow("watchlist", "Watchlist", titles("saved"), suggests = false),
            PersonalRow("genre", "Genre", titles("a", "f", "g", "h", "i")),
            PersonalRow("short", "Short", titles("a", "j", "k", "l")),
        )
        val sections = personalSections(rows, started = listOf(WatchedTitle("e", "movie", "e")), source = "Made for you")
        assertEquals(listOf("a", "b", "c", "d"), sections[0].items.map { it.id })
        assertEquals(listOf("saved"), sections[1].items.map { it.id })
        assertEquals(listOf("f", "g", "h", "i"), sections[2].items.map { it.id })
        assertEquals(3, sections.size) // with one title gone "short" has too little left
    }

    @Test
    fun theMostAlikeTitlesComeFirst() {
        val pool = listOf(
            title("far", year = 1970, genres = arrayOf("Drama", "Crime")),
            title("one", year = 2020, genres = arrayOf("Drama")),
            title("near", year = 2021, genres = arrayOf("Crime", "Drama")),
            title("wide", year = 2021, genres = arrayOf("Crime", "Drama", "War", "Romance")),
        )
        assertEquals(listOf("near", "far", "wide"), pool.mostLike(listOf("Drama", "Crime"), 2020).map { it.id })
        assertTrue(pool.mostLike(emptyList(), 2020).isEmpty())
    }

    @Test
    fun onlyWellRatedTitlesAreTheBestRated() {
        val pool = listOf(title("a", rating = "7.9"), title("b", rating = "9.1"), title("c", rating = "6.0"), title("d"))
        assertEquals(listOf("b", "a"), pool.bestRated().map { it.id })
    }

    @Test
    fun aChartHasItsTitlesEvenWhenAnotherRowHasThemTooButNoneThatWasWatched() {
        val rows = listOf(
            PersonalRow("because", "Because", titles("a", "b", "c", "d")),
            PersonalRow("chart", "Popular", titles("a", "b", "c", "d", "e"), isChart = true),
            PersonalRow("genre", "Genre", titles("e", "f", "g", "h", "i")),
        )
        val sections = personalSections(rows, started = listOf(WatchedTitle("d", "movie", "d")), source = "")
        assertEquals(listOf("a", "b", "c", "e"), sections.first { it.key == "chart" }.items.map { it.id })
        assertEquals(listOf("e", "f", "g", "h", "i"), sections.first { it.key == "genre" }.items.map { it.id })
    }

    @Test
    fun theFoldersOfTheDayDifferFromEachOtherAndFromDayToDay() {
        fun on(day: String) = foldersOfTheDay(BuiltInCatalog, day, taken = setOf("genre-action")) { it.id != "genre-western" }
        val today = on("2026-12-26")
        val genres = listOf(ChartSlot.Genre, ChartSlot.SecondGenre, ChartSlot.ThirdGenre).map { today.getValue(it).id }
        assertEquals(3, genres.toSet().size)
        assertEquals(emptySet(), genres.toSet() intersect on("2026-12-27").let { next -> genresOf(next).toSet() })
        val year = (1..28).flatMap { genresOf(on("2027-01-" + "$it".padStart(2, '0'))) }.toSet()
        assertTrue("genre-action" !in year && "genre-western" !in year)
        assertEquals(BuiltInCatalog.first { it.id.endsWith("genres") }.folders.size - 2, year.size)
        assertTrue(foldersOfTheDay(BuiltInCatalog, "2026-12-26", emptySet()) { false }.isEmpty())
    }

    private fun genresOf(day: Map<ChartSlot, BuiltInFolder>) =
        listOf(ChartSlot.Genre, ChartSlot.SecondGenre, ChartSlot.ThirdGenre).mapNotNull { day[it]?.id }

    @Test
    fun aChartOfAFolderAsksForOneThatIsThere() {
        ChartSlot.entries.mapNotNull { it.folder }.forEach { assertTrue(builtInFolder(it) != null, it) }
        ChartSlot.entries.mapNotNull { it.collection }.forEach { id -> assertTrue(BuiltInCatalog.any { it.id == BuiltInIdPrefix + id }, id) }
        assertTrue(ChartSlot.entries.all { isPersonalKey(it.key) && isPersonalChart(it.key) })
    }
}
