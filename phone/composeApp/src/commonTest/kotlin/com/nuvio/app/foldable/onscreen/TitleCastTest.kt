package com.nuvio.app.foldable.onscreen

import com.nuvio.app.features.details.MetaPerson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TitleCastTest {
    private fun TitleCast.names() = actors.map(Actor::name)

    @Test
    fun `notes leave the role`() {
        assertEquals("Woody" to true, readRole("Woody (voice)"))
        assertEquals("Bus Driver" to false, readRole("Bus Driver (uncredited)"))
        assertEquals("Eren (Child)" to true, readRole("Eren (Child) (English voice)"))
        assertEquals("Broken" to true, readRole("Broken (voice"))
        assertEquals("" to false, readRole(""))
    }

    @Test
    fun `ids become questions only when they are ids`() {
        assertEquals("P345" to "tt0056923", wikidataId("tt0056923", "movie", null))
        assertEquals("P345" to "tt0056923", wikidataId("tmdb:4808", "movie", "tt0056923"))
        assertEquals("P4983" to "12", wikidataId("tmdb:12", "series", null))
        assertEquals("P11495" to "7442", wikidataId("kitsu:7442:3", "series", null))
        assertNull(wikidataId("tt1\" } #", "movie", null))
        assertNull(wikidataId("tmdb:1 }", "movie", null))
        assertNull(wikidataId("yt:abc", "movie", null))
    }

    @Test
    fun `reads what Wikidata answers`() {
        fun cell(name: String, value: String) = "\"$name\":{\"type\":\"literal\",\"value\":\"$value\"}"
        val photo = "commons.wikimedia.org/wiki/Special:FilePath/Ned%20Glass.jpg"
        val rows = listOf(
            listOf(cell("nameLabel", "Ned Glass"), cell("known", "14"), cell("image", "http://$photo")),
            listOf(
                cell("nameLabel", "Yuki Kaji"), cell("partLabel", "Eren"), cell("named", "x"), cell("voice", "1"), cell("tongue", "ja"),
                cell("known", "23"), cell("image", "http://commons.wikimedia.org/wiki/Special:FilePath/a.svg"),
            ),
            listOf(cell("nameLabel", "Q1234")),
        ).joinToString(",") { "{${it.joinToString(",")}}" }
        assertEquals(
            listOf(
                Actor("Yuki Kaji", "Eren", voice = true, language = "ja"),
                Actor("Ned Glass", photo = "https://$photo?width=330"),
            ),
            readWikidata("""{"results":{"bindings":[$rows]}}"""),
        )
    }

    @Test
    fun `a dub has its own voices`() {
        val voices = listOf("ja", "ja", "ja", "en", "en").mapIndexed { at, tongue -> Actor("$tongue$at", voice = true, language = tongue) }
        val tmdb = listOf(Actor("original", voice = true))
        assertEquals(listOf("en3", "en4"), chooseCast(tmdb, voices, emptyList(), true, "en").names())
        assertEquals(listOf("original"), chooseCast(tmdb, voices, emptyList(), true, "de").names())
        val other = chooseCast(emptyList(), voices, emptyList(), true, "de")
        assertEquals(listOf("ja0", "ja1", "ja2"), other.names())
        assertTrue(other.otherLanguage)
        assertFalse(chooseCast(emptyList(), voices, emptyList(), true, "").otherLanguage)
    }

    @Test
    fun `a cast of voices is drawn`() {
        val drawn = chooseCast(listOf(Actor("A", voice = true), Actor("B", voice = true), Actor("C")), emptyList(), emptyList(), false, "")
        assertTrue(drawn.drawn && drawn.actors.all(Actor::voice))
        val seen = chooseCast(listOf(Actor("A"), Actor("B", voice = true)), emptyList(), emptyList(), false, "")
        assertFalse(seen.drawn)
        assertTrue(seen.actors[1].voice)
        assertEquals(TitleCast(), chooseCast(emptyList(), emptyList(), emptyList(), false, ""))
    }

    @Test
    fun `the page fills gaps and gives the order`() {
        val known = listOf(MetaPerson("Second", "Two (voice)", "p"), MetaPerson("First", "One", "p", tmdbId = 7))
        val cast = chooseCast(emptyList(), listOf(Actor("Extra"), Actor("First"), Actor("Second")), known, false, "")
        assertEquals(listOf("Second", "First", "Extra"), cast.names())
        assertEquals(Actor("First", "One", "p", tmdbId = 7), cast.actors[1])
        assertEquals(listOf("Second", "First"), chooseCast(emptyList(), emptyList(), known, false, "").names())
    }

    @Test
    fun `someone with two photos is there once`() {
        val found = onceEach(listOf(Actor("A", photo = "1"), Actor("B"), Actor("A", photo = "2"), Actor("a", photo = "1")))
        assertEquals(listOf(Actor("A", photo = "1", more = listOf("2")), Actor("B")), found)
    }

    @Test
    fun `languages have short codes`() {
        assertEquals(listOf("de", "en", "ja", "", ""), listOf("ger", "en-US", "jpn", "", null).map(::shortLanguage))
    }

    @Test
    fun `initials are those of the first and the last name`() {
        assertEquals(listOf("JM", "C", ""), listOf("J. Farrell MacDonald", "cher", "").map(::initials))
    }
}
