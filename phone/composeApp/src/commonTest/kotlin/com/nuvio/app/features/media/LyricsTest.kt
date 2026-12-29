package com.nuvio.app.features.media

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LyricsTest {
    private val song = AudioTrack("s", "Slow Tide (feat. Juno Hart)", "Mira Vale", "x", durationMs = 187_000)

    @Test
    fun timedWordsAreReadInTheirOrder() {
        val lyrics = assertNotNull(lyricsOf("[ar:Mira Vale]\r\n[offset:500]\r\n[00:12.50]The boats <00:13.00>are in\r\n[01:02.5][00:20]Slow tide\r\n[00:16.000]\r\n"))
        assertTrue(lyrics.timed)
        assertEquals(listOf(12_000L to "The boats are in", 15_500L to "", 19_500L to "Slow tide", 62_000L to "Slow tide"), lyrics.lines.map { it.atMs to it.text })
        assertEquals(listOf(-1, 0, 2, 3), listOf(0L, 12_000L, 30_000L, 900_000L).map(lyrics::lineAt))
    }

    @Test
    fun plainWordsKeepTheirVerses() {
        val lyrics = assertNotNull(lyricsOf("\n[Chorus]\nThe boats are in\n\nSlow tide\n\n"))
        assertFalse(lyrics.timed)
        assertEquals(listOf("[Chorus]", "The boats are in", "", "Slow tide"), lyrics.lines.map { it.text })
        assertNull(lyricsOf(" \n[ar:Mira Vale]\n"))
    }

    private fun entry(title: String, artist: String, seconds: Double, timed: String?, plain: String?) =
        """{"trackName":"$title","artistName":"$artist","duration":$seconds,"instrumental":false,"syncedLyrics":${timed?.let { "\"$it\"" }},"plainLyrics":${plain?.let { "\"$it\"" }}}"""

    @Test
    fun theTimesAreThoseOfTheSameRecording() = runTest {
        var asked = ""
        val other = entry("Slow Tide", "Somebody Else", 187.0, "[00:01.00]No", "No")
        val longer = entry("Slow Tide", "Mira Vale", 196.0, "[00:09.00]Longer", "Words")
        val same = entry("Slow Tide", "Mira Vale", 188.2, "[00:02.00]Same", "Words")
        suspend fun of(vararg rows: String) = LyricsCatalog { asked = it; rows.joinToString(",", "[", "]") }.of(song)
        assertEquals(LyricLine("Same", 2_000), of(other, longer, same)?.lines?.single())
        assertEquals("https://lrclib.net/api/search?track_name=Slow%20Tide&artist_name=Mira%20Vale", asked)
        assertEquals(LyricLine("Words"), of(other, longer)?.lines?.single())
        assertEquals(LyricLine("Only timed"), of(entry("Slow Tide", "Mira Vale", 196.0, "[00:09.00]Only timed", null))?.lines?.single())
        assertNull(of(other, entry("Slow Tide", "Mira Vale", 187.0, null, null)))
        assertFailsWith<IllegalStateException> { LyricsCatalog { error("away") }.of(song) }
    }

    @Test
    fun aSongWithoutAMakerAndAStationAreNotAskedFor() {
        assertTrue(LyricsCatalog.canAsk(song))
        assertFalse(LyricsCatalog.canAsk(song.copy(artist = "")))
        assertFalse(LyricsCatalog.canAsk(song.copy(id = "radio:1")))
    }
}
