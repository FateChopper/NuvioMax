package com.nuvio.app.features.player

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.player.skip.SkipInterval
import com.nuvio.app.features.player.skip.isOfferedAt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class PlayerExtrasTest {
    private val hour = 3_600_000L
    private fun playing(positionMs: Long) =
        PlayerPlaybackSnapshot(isLoading = false, isPlaying = true, durationMs = hour, positionMs = positionMs)

    private val ended = PlayerPlaybackSnapshot(isLoading = false, isEnded = true, durationMs = hour, positionMs = hour)

    @Test
    fun `a stream that breaks off keeps its place and is not over`() {
        val guard = AbruptEndGuard()
        var reports = 0
        val first = guard.check(ended, playing(600_000)) { reports++ }
        assertFalse(first.isEnded)
        assertFalse(first.isPlaying)
        assertEquals(600_000, first.positionMs)
        val again = guard.check(ended, first) { reports++ }
        assertEquals(600_000, again.positionMs)
        assertEquals(1, reports)
    }

    @Test
    fun `the last minute is a normal end`() {
        val guard = AbruptEndGuard()
        assertTrue(guard.check(ended, playing(hour - 59_000)) { error("not abrupt") }.isEnded)
        assertTrue(guard.check(ended, null) { error("nothing known") }.isEnded)
    }

    @Test
    fun `skipping the credits to the end is a normal end but only right after the seek`() {
        val time = TestTimeSource()
        val guard = AbruptEndGuard(time)
        guard.onSeek(hour - 1)
        assertTrue(guard.check(ended, playing(600_000)) { error("sought") }.isEnded)
        guard.reset()
        guard.onSeek(hour - 1)
        time += 30.seconds
        assertFalse(guard.check(ended, playing(600_000)) {}.isEnded)
    }

    @Test
    fun `a clip too short to be real is left to the other rules`() {
        val clip = ended.copy(durationMs = 100_000, positionMs = 100_000)
        assertTrue(AbruptEndGuard().check(clip, playing(1_000).copy(durationMs = 100_000)) { error("clip") }.isEnded)
    }

    @Test
    fun `the skip button moves later or earlier and never past the segment`() {
        val intro = SkipInterval(60.0, 90.0, "intro", "test")
        assertTrue(intro.isOfferedAt(60.0, 0))
        assertFalse(intro.isOfferedAt(63.0, 5))
        assertTrue(intro.isOfferedAt(65.0, 5))
        assertTrue(intro.isOfferedAt(56.0, -5))
        assertFalse(intro.isOfferedAt(90.0, -5))
        assertTrue(SkipInterval(2.0, 30.0, "intro", "test").isOfferedAt(0.0, -5))
    }

    @Test
    fun `a film offers the next one only while its credits roll and once it is over`() {
        val film = 2 * hour
        fun credits(startMs: Long) = listOf(SkipInterval(startMs / 1_000.0, film / 1_000.0, "movie-credits", "test"))
        val closing = credits(film - 10 * 60_000)
        assertEquals(FilmEnding.NotYet, filmEnding(film - 11 * 60_000, film, false, closing))
        assertEquals(FilmEnding.Credits, filmEnding(film - 9 * 60_000, film, false, closing))
        assertEquals(FilmEnding.LastMoments, filmEnding(film - 20_000, film, false, closing))
        assertEquals(FilmEnding.NotYet, filmEnding(film - 20_000, film, false, emptyList())) // credits not known
        assertEquals(FilmEnding.NotYet, filmEnding(1_000, film, false, credits(500))) // no credits at the start
        assertEquals(FilmEnding.Over, filmEnding(0, film, true, emptyList()))
        assertEquals(FilmEnding.NotYet, filmEnding(500_000, 600_000, false, emptyList())) // a short clip
    }

    @Test
    fun `film suggestions leave out what was watched or has no picture`() {
        fun film(id: String, poster: String? = "p") = MetaPreview(id = id, type = "movie", name = id, poster = poster)
        val offered = filmSuggestions(
            listOf(film("now"), film("a"), film("a"), film("seen"), film("blank", null), film("b")),
            currentId = "now",
            watchedKeys = com.nuvio.app.features.watched.watchedItemKeys(type = "movie", id = "seen").toSet(),
        )
        assertEquals(listOf("a", "b"), offered.map { it.id })
    }

    @Test
    fun `two taps in either order set the delay`() {
        assertNull(SyncByEar(heardMs = 1_000).delayFrom(0))
        assertEquals(1_500, SyncByEar(heardMs = 10_000, sawMs = 8_500).delayFrom(0)) // the subtitle came early
        assertEquals(-500, SyncByEar(heardMs = 10_000, sawMs = 11_000).delayFrom(500))
        assertEquals(SUBTITLE_DELAY_MAX_MS, SyncByEar(heardMs = 900_000, sawMs = 0).delayFrom(0))
    }

    @Test
    fun `the quality menu names wide films right and shows each picture once`() {
        fun q(id: String, w: Int, h: Int, rate: Int) = PlayerVideoQuality(id, w, h, rate)
        val menu = listOf(q("a", 1280, 534, 3_000_000), q("b", 1920, 800, 6_000_000), q("c", 1920, 800, 8_000_000), q("d", 3840, 1600, 18_000_000)).forMenu()
        assertEquals(listOf("4K", "1080p", "720p"), menu.map { it.label() })
        assertEquals(listOf("d", "c", "a"), menu.map { it.id })
        assertEquals("18 Mbps", menu.first().bitrateLabel())
        assertEquals(emptyList(), listOf(q("a", 1920, 1080, 0)).forMenu())
        assertEquals("1080p 50", q("s", 1920, 1080, 0).copy(frameRate = 50f).label())
    }
}
