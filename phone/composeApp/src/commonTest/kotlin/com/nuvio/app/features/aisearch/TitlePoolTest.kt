package com.nuvio.app.features.aisearch

import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.AddonExtraProperty
import com.nuvio.app.features.home.MetaPreview
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class TitlePoolTest {
    private fun catalog(vararg options: String, required: Boolean = false) =
        AddonCatalog("movie", "c", "C", extra = listOf(AddonExtraProperty("genre", isRequired = required, options = options.toList())))

    private fun item(name: String, year: String, about: String = "") =
        MetaPreview(id = name, type = "movie", name = name, releaseInfo = year, description = about)

    @Test
    fun readsYearCatalogsForThisYearAndLast() = assertEquals(
        listOf("2026" to 0, "2025" to 0),
        catalog("2026", "2025", "2024", required = true).poolGenres(2026),
    )

    @Test
    fun readsPopularTitlesBeforeThoseOfOneGenre() {
        assertEquals(listOf(null to 1, "Comedy" to 2, "Horror" to 3), catalog("Comedy", "Horror").poolGenres(2026))
        assertEquals(listOf("Comedy" to 2), catalog("Comedy", required = true).poolGenres(2026))
    }

    @Test
    fun aBrokenPageDoesNotHideTheOthers() = runBlocking {
        val pages = listOf(
            PoolPage(0) { listOf(item("A", "2026"), item("B", "2026")) },
            PoolPage(0) { error("down") },
            PoolPage(1) { listOf(item("C", "2020"), item("A", "2026")) },
        )
        assertEquals(listOf("A", "C", "B"), readPages(pages).map { it.name })
    }

    @Test
    fun readsKindAndYearsInARequest() {
        assertEquals(Wish(true, 1980..1989, "about spies"), wishIn("80s series about spies", 2026))
        assertEquals(Wish(false, 2025..2026, "horror"), wishIn("new horror movies", 2026))
        assertEquals(Wish(null, 1999..1999, "matrix"), wishIn("matrix 1999", 2026))
        assertEquals(Wish(null, 2026..2026, "comedy"), wishIn("comedy this year", 2026))
    }

    @Test
    fun kindYearsOrGenreAreEnoughForARequest() {
        // One word, one number, and no scale.
        val meaning = Meaning(byteArrayOf(1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 'x'.code.toByte(), 0, 0, 0, 0, 0))
        val titles = listOf(item("Old", "1994"), item("New", "2026").copy(genres = listOf("Thriller")))
            .map { PooledTitle(it, about = null) }
        fun found(request: String) = titles.alike(request, meaning, 2026).map { it.name }
        assertEquals(listOf("Old"), found("the best movies from the 90s"))
        assertEquals(listOf("New"), found("new movies"))
        assertEquals(emptyList(), found("the best"))
        assertEquals(listOf("New"), found("good thrillers"))
        assertEquals(emptyList(), found("comedies"))
    }

    @Test
    fun readsPicks() {
        val titles = listOf(item("A", "2026"), item("The B", "2026"))
        fun pick(line: String) = parsePick(line, titles)?.name
        assertEquals("The B", pick("**2** | B"))
        assertEquals("The B", pick("1. | The B | why"))
        assertEquals(null, pick("1 | Not listed"))
        assertEquals(null, pick("none"))
    }

    @Test
    fun putsPiecesTogetherIntoLines() = runBlocking {
        assertEquals(listOf("one", "", "two", "three"), flowOf("on", "e\n\ntw", "o\nthree").lines().toList())
    }

    @Test
    fun stopsAnAiThatRepeatsItself() = runBlocking {
        var written = 0
        val ai = object : PhoneAi {
            override suspend fun status() = PhoneAiStatus.Ready
            override fun download() = flowOf<Int?>()
            override suspend fun remove() = Unit
            override fun answer(instructions: String, request: String) = flow {
                repeat(50) {
                    written++
                    emit("Dune | 2021 | movie\n")
                }
            }
        }
        assertEquals(listOf("Dune"), ai.suggestTitles("sand").toList().map { it.title })
        assertEquals(3, written)
    }
}
