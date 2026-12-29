package com.nuvio.app.core.poster

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.toLibraryItem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PosterOriginalsTest {
    private val film = MetaPreview("tt0137523", "movie", "Fight Club", poster = "https://img/own.jpg")

    @AfterTest
    fun forget() = PosterOriginals.forget()

    @Test
    fun aBttrPosterRemembersTheTitlesOwn() {
        val shown = film.withCustomPosterUrl(BttrPosterPattern)
        assertEquals("https://btttr.cc/poster/imdb/poster-default/tt0137523.jpg", shown.poster)
        assertEquals("https://img/own.jpg", PosterOriginals.of(shown.poster!!))
        assertEquals("https://btttr.cc/poster/tmdb/poster-default/series-1396.jpg", film.copy(id = "tmdb:1396", type = "series").withCustomPosterUrl(BttrPosterPattern).poster)
        assertNull(PosterOriginals.of("https://img/own.jpg"))
    }

    @Test
    fun aSavedTitleKeepsItsOwnPoster() {
        assertEquals("https://img/own.jpg", film.withCustomPosterUrl(BttrPosterPattern).toLibraryItem(1).poster)
    }

    @Test
    fun aMissingPosterIsNotAskedAgainAndAServiceThatIsDownRests() {
        PosterOriginals.failed("a")
        assertTrue(PosterOriginals.isUnavailable("a"))
        assertFalse(PosterOriginals.isUnavailable("b"))
        PosterOriginals.loaded()
        repeat(5) { PosterOriginals.failed("x$it") }
        assertFalse(PosterOriginals.isUnavailable("b"))
        PosterOriginals.failed("x5")
        assertTrue(PosterOriginals.isUnavailable("b"))
    }
}
