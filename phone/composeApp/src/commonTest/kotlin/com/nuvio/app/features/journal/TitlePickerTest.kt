package com.nuvio.app.features.journal

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TitlePickerTest {
    private fun title(id: String, type: String = "movie", rating: String? = null, runtime: String? = null, vararg genres: String) =
        MetaPreview(id = id, type = type, name = id, imdbRating = rating, runtime = runtime, genres = genres.toList())

    private val pool = pickPool(
        library = listOf(title("saved", genres = arrayOf("Drama")), title("seen"), title("c", type = "channel")),
        home = listOf(title("short", runtime = "95 min"), title("long", runtime = "150 min"), title("show", type = "series", genres = arrayOf("Drama")), title("saved")),
        watched = setOf("movie:seen"),
    )

    private fun ids(filters: PickFilters) = pool.matching(filters).map { it.id }

    @Test
    fun watchedTitlesAndChannelsAreLeftOut() {
        assertEquals(listOf("saved", "short", "long", "show"), ids(PickFilters()))
    }

    @Test
    fun filtersNarrowThePool() {
        assertEquals(listOf("show"), ids(PickFilters(kind = PickKind.Series)))
        assertEquals(listOf("saved", "show"), ids(PickFilters(genre = "drama")))
        assertEquals(listOf("short"), ids(PickFilters(shortOnly = true)))
        assertEquals(listOf("saved"), ids(PickFilters(libraryOnly = true)))
        assertEquals(listOf("Drama"), pool.genres())
    }

    @Test
    fun everyTitleIsOfferedBeforeOneRepeats() {
        val candidates = pool.matching(PickFilters())
        val shown = mutableListOf<String>()
        repeat(candidates.size) { shown += pickNext(candidates, shown, Random(it))!!.stableKey() }
        assertEquals(candidates.size, shown.distinct().size)
        assertNotEquals(shown.last(), pickNext(candidates, shown, Random(1))!!.stableKey())
    }

    @Test
    fun betterTitlesComeUpMoreOften() {
        val candidates = listOf(title("good", rating = "9.0"), title("weak", rating = "4.0"))
        val good = (0 until 400).count { pickNext(candidates, emptyList(), Random(it))!!.id == "good" }
        assertTrue(good > 280, "good came up $good times")
    }

    @Test
    fun anEmptyPoolOffersNothing() {
        assertNull(pickNext(emptyList(), emptyList()))
    }
}
