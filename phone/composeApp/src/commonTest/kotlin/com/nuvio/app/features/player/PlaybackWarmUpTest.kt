package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class PlaybackWarmUpTest {
    private val time = TestTimeSource()
    private val connected = mutableListOf<String>()
    private val warmUp = PlaybackWarmUp(time) { connected += it }

    @Test
    fun onlyTheServerIsTakenFromALink() {
        assertEquals("https://cdn.example:8443", playbackOrigin("HTTPS://CDN.example:8443/film.mkv?token=secret#t"))
        assertEquals("http://cdn.example", playbackOrigin("http://cdn.example?file=1"))
        assertNull(playbackOrigin("https://name:password@cdn.example/film.mkv"))
        assertNull(playbackOrigin("magnet:?xt=urn:btih:1"))
        assertNull(playbackOrigin("file:///storage/film.mkv"))
    }

    @Test
    fun thisDeviceNeedsNoWarmUp() {
        listOf("http://127.0.0.1:11470/x", "http://localhost/x", "http://[::1]:80/x").forEach { assertNull(playbackOrigin(it)) }
    }

    @Test
    fun aServerIsConnectedToOnceAndOnlyAFewAtOnce() {
        warmUp.warm(listOf("https://a/1", "https://a/2", "https://b/1", "https://c/1", "https://d/1"))
        assertEquals(listOf("https://a", "https://b", "https://c"), connected)
        warmUp.warm(listOf("https://a/3"))
        assertEquals(3, connected.size)
        time += 60.seconds
        warmUp.warm(listOf("https://a/3"))
        assertEquals("https://a", connected.last())
        assertEquals(4, connected.size)
    }
}
