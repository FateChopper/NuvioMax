package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.LiveTopic.Kids
import com.nuvio.app.features.livetv.LiveTopic.News
import com.nuvio.app.features.livetv.LiveTopic.Sport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the Live TV page is made of, without drawing it. */
class LiveTvPageTest {
    private fun channel(name: String, group: String = "", id: String = name) = LiveTvChannel(id = id, name = name, streamUrl = "", guideId = id, group = group)

    private fun viewer(nowMs: Long = Now) = LiveViewer(emptyList(), emptyList(), nowMs, 20, false)

    private fun stations(channels: List<LiveTvChannel>, programmes: Map<String, List<LiveTvProgramme>> = emptyMap()) =
        LiveStations.of(channels, emptyList(), LiveTvGuide(programmes.mapKeys { it.key.lowercase() }), LiveTvCountry.of("GB"), emptySet())

    @Test
    fun `your channels are the favourites in their order and then the last watched, twenty at most`() {
        val all = (1..60).map { channel("c$it") }
        val library = LiveTvLibrary(favourites = listOf("c9", "gone", "c3"), recent = listOf("c3", "c5") + (10..50).map { "c$it" })
        val yours = yourChannels(all, library).map { it.id }
        assertEquals(listOf("c9", "c3", "c5", "c10"), yours.take(4))
        assertEquals(20, yours.size)
        assertTrue(yourChannels(all, LiveTvLibrary()).isEmpty())
    }

    @Test
    fun `all channels are in the order of their names with a place for each letter`() {
        val alphabet = LiveTvAlphabet(listOf("UK: Zebra", "Étoile", "beta", "4 Seasons", "Alpha", "Ένα", "Échec").map(::channel))
        assertEquals(listOf("4 Seasons", "Alpha", "beta", "Échec", "Étoile", "UK: Zebra", "Ένα"), alphabet.channels.map { it.name })
        assertEquals(listOf("#" to 0, "A" to 1, "B" to 2, "E" to 3, "Z" to 5, "\u0395" to 6), alphabet.letters)
    }

    @Test
    fun `a game is there once with every channel that shows it, own country first`() {
        val game = LiveTvProgramme("City v Rovers", Now - Hour, Now + Hour, Sport.bit)
        val known = stations(
            listOf(channel("DE: Eins", "DE | Sport"), channel("One", "UK | Sport"), channel("Paper", "UK | News"), channel("Two", "UK | Sport")),
            mapOf(
                "DE: Eins" to listOf(game.copy(title = "LIVE: City v Rovers")),
                "One" to listOf(game, LiveTvProgramme("Tennis", Now + Hour, Now + 2 * Hour, Sport.bit)),
                "Paper" to listOf(LiveTvProgramme("Sports News", Now - Hour, Now + Hour, Sport.bit or News.bit)),
                // Something that fills the whole day isn't a game.
                "Two" to listOf(LiveTvProgramme("Sport all day", Now - 10 * Hour, Now + 10 * Hour, Sport.bit)),
            ),
        )
        val sport = known.sport(Now)
        assertEquals(listOf("One", "DE: Eins"), sport.live.single().stations.map { it.id })
        assertEquals("City v Rovers", sport.live.single().title)
        assertEquals(listOf("Tennis"), sport.later.map { it.title })
    }

    @Test
    fun `on now has the own country's channels, those with a programme first`() {
        val known = stations(
            listOf(channel("GR: One", "Greece"), channel("Plain", "UK | General"), channel("Shown", "UK | General")),
            mapOf("Shown" to listOf(LiveTvProgramme("Quiz", Now - Hour, Now + Hour))),
        )
        assertEquals(listOf("Shown", "Plain"), known.onNow(everywhere = false, viewer()).map { it.id })
        assertEquals(listOf("Shown", "Plain", "GR: One"), known.onNow(everywhere = true, viewer()).map { it.id })
        assertEquals(listOf("Shown"), known.withGuide(viewer()).map { it.id })
    }

    @Test
    fun `on now keeps the playlist's order all day`() {
        val names = (1..20).map { "Channel $it" }
        val known = stations(names.map { channel(it, "UK | General") })
        for (hour in 0..24) assertEquals(names, known.onNow(everywhere = false, viewer(Now + hour * Hour)).map { it.id })
    }

    @Test
    fun `topics are counted from what channels are about`() {
        val counts = stations(listOf(channel("a", "UK | Kids"), channel("b", "UK | Kids"), channel("c", "UK | News"))).counts
        assertEquals(2, counts[Kids])
        assertEquals(1, counts[News])
        assertNull(counts[Sport])
    }

    @Test
    fun `the words of a search are marked in a name, whatever their accents`() {
        assertEquals(listOf(4..6), foundIn("Old Harbour TV", "har"))
        assertEquals(listOf(0..4, 7..11), foundIn("Étoile Sport", "etoil sport"))
        assertTrue(foundIn("Harbour", "news").isEmpty())
    }

    @Test
    fun `sixty thousand channels are ready in a moment`() {
        val many = (1..60_000).map { channel("Channel $it", if (it % 9 == 0) "UK | Sport" else "UK | General") }
        val guide = many.associate { it.id to listOf(LiveTvProgramme("Show ${it.id}", Now - Hour, Now + Hour), LiveTvProgramme("Next", Now + Hour, Now + 2 * Hour)) }
        val started = System.nanoTime()
        val known = stations(many, guide)
        known.onNow(false, viewer())
        known.sport(Now)
        LiveTvAlphabet(many)
        val took = (System.nanoTime() - started) / 1_000_000
        assertTrue(took < 8_000, "$took ms")
    }

    private companion object {
        const val Hour = 60L * 60 * 1000
        const val Now = 500_000 * Hour
    }
}
