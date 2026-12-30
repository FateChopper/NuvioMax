package com.nuvio.app.features.player

import com.nuvio.app.core.rust.BrokenRustEngine
import com.nuvio.app.core.rust.RustEngine
import com.nuvio.app.core.rust.rustEngine
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SubtitleTranslationTest {
    private val before = rustEngine

    @AfterTest
    fun tearDown() {
        rustEngine = before
    }

    private fun lines(vararg texts: String) =
        texts.mapIndexed { i, text -> SubtitleSyncCue(i * 5_000L, i * 5_000L + 2_000L, text) }

    @Test
    fun `lines from the position on come before those that were skipped`() {
        val lines = lines("One.", "Two.", "Three.", "Four.")
        val done = mutableSetOf<Int>()
        fun next() = nextLines(lines, done::contains, positionMs = 10_500, growing = false).also { done += it }
        assertEquals(2..3, next())
        assertEquals(0..1, next())
        assertTrue(next().isEmpty())
    }

    @Test
    fun `few lines are taken when one is due`() {
        val lines = lines(*Array(100) { "Line." })
        assertEquals(0..5, nextLines(lines, { false }, positionMs = 0, growing = false))
        assertEquals(6..29, nextLines(lines, { it < 6 }, positionMs = 0, growing = false))
    }

    @Test
    fun `a sentence without its end waits until it is due`() {
        val lines = lines("All of it.", "And then he", "went to")
        assertEquals(0..0, nextLines(lines, { false }, positionMs = 0, growing = true))
        assertTrue(nextLines(lines, { it == 0 }, positionMs = 0, growing = true).isEmpty())
        assertEquals(1..2, nextLines(lines, { it == 0 }, positionMs = 2_000, growing = true))
        assertEquals(1..2, nextLines(lines, { it == 0 }, positionMs = 0, growing = false))
    }

    @Test
    fun `a better model goes over the lines ahead in groups`() {
        // One every five seconds.
        val lines = lines(*Array(300) { "Line." })
        val good = mutableSetOf<Int>()
        fun next(positionMs: Long) = nextLinesAgain(lines, good::contains, positionMs).also { good += it }
        for (first in 1..57 step 8) assertEquals(first..first + 7, next(0))
        assertTrue(next(0).isEmpty())
        assertTrue(next(20_000).isEmpty())
        assertEquals(65..72, next(25_000))
        assertEquals(297..299, next(1_481_000))
        assertTrue(next(1_481_000).isEmpty())
    }

    @Test
    fun `translations are listed for what a title does not have, after what it has`() {
        rustEngine = object : RustEngine by BrokenRustEngine {
            private val known = mapOf("en" to "en", "eng" to "en", "el" to "el", "pt" to "pt", "pt-br" to "pt")
            override fun translationLanguage(name: String, text: String) = known[name.lowercase()]
        }
        val english = SubtitleTrack(index = 0, id = "1", label = "English", language = "eng")
        val brazilian = AddonSubtitle(id = "2", url = "https://example.com/a.srt", language = "pt-BR", display = "a")
        // Listed once per process, so only languages that every test knows can be looked for.
        val missing = listOf("en", "el", "pt").map(SubtitleTranslation::subtitle)
            .filter { it in SubtitleTranslation.missing(listOf(english), listOf(brazilian)) }
        assertEquals(listOf("el"), missing.map { it.language })
        assertTrue(missing.single().isTranslation)
        assertFalse(brazilian.isTranslation)

        val items = buildSubtitleLanguageItems(
            listOf(english), listOf(brazilian) + missing, preferredLanguages = emptyList(),
            showOnlyPreferredLanguages = false, selectedLanguageKey = SubtitleOffLanguageKey,
        )
        assertEquals(listOf(SubtitleOffLanguageKey, "en", "pt-br", "el"), items.map { it.key })
        assertEquals(listOf(false, false, false, true), items.map { it.isTranslated })
    }
}
