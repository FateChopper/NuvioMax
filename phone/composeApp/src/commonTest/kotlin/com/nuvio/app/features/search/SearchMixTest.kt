package com.nuvio.app.features.search

import com.nuvio.app.features.browse.BrowseHit
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.foldable.chipStarts
import kotlin.test.Test
import kotlin.test.assertEquals

class SearchMixTest {
    private fun item(name: String, type: String = "movie", year: Int = 2020, id: String = "tt$name", genres: List<String> = emptyList(), rating: String? = null) =
        MetaPreview(id = id, type = type, name = name, releaseInfo = "$year", genres = genres, imdbRating = rating)

    private fun List<MetaPreview>.names() = map { it.name }

    @Test
    fun namesThatMatchComeFirstWhateverTheirKind() {
        val films = listOf(item("Something Dark"), item("The Dark Knight"), item("Unrelated"))
        val series = listOf(item("Dark", "series"), item("Dark Matter", "series"))
        assertEquals(
            listOf("Dark", "The Dark Knight", "Dark Matter", "Something Dark", "From the AI", "Unrelated", "Alike"),
            mixTitles("dark", listOf(films, series), listOf(item("From the AI")), listOf(item("Alike"))).names(),
        )
    }

    @Test
    fun aTitleFromSeveralSourcesShowsOnce() {
        val same = listOf(item("Dune", year = 2021, id = "tt1160419"), item("Dune", year = 2021, id = "tmdb:438631"))
        assertEquals(listOf("tt1160419"), same.withoutCopies().map { it.id })
        val different = listOf(
            item("Dune", year = 1984, id = "tt0087182"),
            item("Dune", year = 2021, id = "tt1160419"),
            item("Dune", "series", 2021, id = "tmdb:1"),
            item("Dune", year = 2021, id = "tt99"),
        )
        assertEquals(different, different.withoutCopies())
    }

    @Test
    fun filtersAndSorts() {
        val items = listOf(
            item("A", year = 1994, genres = listOf("Sci-Fi"), rating = "7.0"),
            item("B", "series", 2026, genres = listOf("Science Fiction"), rating = "8.0"),
            item("C", year = 2026, genres = listOf("Drama")),
        )
        fun shown(filters: SearchFilters) = items.narrowed(filters) { it.genres }.names()
        assertEquals(listOf("A", "B"), shown(SearchFilters(genre = "Sci-Fi")))
        assertEquals(listOf("A", "C"), shown(SearchFilters(type = "movie")))
        assertEquals(listOf("A"), shown(SearchFilters(years = 1990..1999)))
        assertEquals(listOf("B", "C", "A"), shown(SearchFilters(order = SearchOrder.Newest)))
        assertEquals(listOf("B", "A", "C"), shown(SearchFilters(order = SearchOrder.Rating)))
        assertEquals(listOf(2026..2026, 2020..2029, 1990..1999), yearsIn(items, 2026))
        assertEquals(listOf("Sci-Fi", "Drama"), genresIn(items.map { it.genres } + listOf(listOf("2026"))))
    }

    @Test
    fun lateTitlesDoNotMoveTheOthers() {
        val (a, b, c, d) = listOf("A", "B", "C", "D").map { BrowseHit.Title(item(it)) }
        assertEquals(listOf(a, c, d, b), listOf(d, a, b, c).keepingPlaces(before = listOf(a, c)))
        assertEquals(listOf(a, b), listOf(b, a).keepingPlaces(before = listOf(a, c, b)))
    }

    @Test
    fun aFilterThatWouldLieOnTheFoldGoesBehindIt() {
        val widths = listOf(100, 100, 100)
        assertEquals(listOf(16, 124, 232), chipStarts(widths, edge = 16, gap = 8, fold = null))
        assertEquals(listOf(16, 124, 260), chipStarts(widths, edge = 16, gap = 8, fold = 230..260))
        assertEquals(listOf(16, 180, 288), chipStarts(widths, edge = 16, gap = 8, fold = 150..180))
    }
}
