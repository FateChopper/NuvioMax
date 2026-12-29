package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTimedValue

class LiveTvSearchTest {
    private val channels = listOf(
        channel("World News", "News", "21"),
        channel("News One", "News", "7"),
        channel("Télé Sport", "Sport", "70"),
        channel("Channel 7", "General", "3"),
        channel("Harbour", "Local News", "107"),
        channel("Seventh", "General", "700"),
        channel("Late", "General", "71"),
    )

    @Test
    fun `names that begin with the text come before names that hold it and groups`() {
        assertEquals(listOf("News One", "World News", "Harbour"), found("news"))
        assertEquals(listOf("News", "Local News"), search().find("news", emptySet()).groups)
    }

    @Test
    fun `favourites come first among equal matches only`() {
        val more = channels + channel("News Two", "News", null)
        val found = LiveTvSearch(more, groupsOf(more)).find("news", setOf("News Two", "Harbour")).channels.map { it.name }
        assertEquals(listOf("News Two", "News One", "World News", "Harbour"), found)
    }

    @Test
    fun `every word is in the name or the group, without capitals or accents`() {
        assertEquals(listOf("Télé Sport"), found("  TELE  sport "))
        assertEquals(listOf("Télé Sport"), found("téle"))
        assertEquals(listOf("Harbour"), found("harbour news"))
        assertTrue(found("harbour sport").isEmpty())
    }

    @Test
    fun `digits find the number first`() {
        assertEquals(listOf("News One", "Télé Sport", "Late", "Seventh", "Channel 7"), found("7"))
        assertEquals("News One", found("007").first())
        assertEquals(listOf("Harbour"), found("107"))
        assertTrue(found("999").isEmpty())
    }

    @Test
    fun `fifty thousand channels are searched in a blink`() {
        val many = List(50_000) { channel("Chaîne ${it % 977} Télé $it", "Groupe ${it % 300}", "$it") }
        val (search, making) = measureTimedValue { LiveTvSearch(many, groupsOf(many)) }
        listOf("4", "tele 49", "groupe 12", "nothing").forEach { search.find(it, emptySet()) } // warm
        val times = listOf("4", "tele 49", "groupe 12", "nothing").map { measureTimedValue { search.find(it, emptySet()) }.duration }
        println("LiveTvSearch: made in $making, searched in $times")
        assertEquals("49999", search.find("49999", emptySet()).channels.first().number)
        assertTrue(times.all { it < 250.milliseconds }, "$times")
    }

    private fun search() = LiveTvSearch(channels, groupsOf(channels))
    private fun found(query: String, favourites: Set<String> = emptySet()) = search().find(query, favourites).channels.map { it.name }
    private fun groupsOf(channels: List<LiveTvChannel>) = channels.map { it.group }.distinct()
    private fun channel(name: String, group: String, number: String?) =
        LiveTvChannel(id = name, name = name, streamUrl = "http://tv.test/$name", group = group, number = number)
}
