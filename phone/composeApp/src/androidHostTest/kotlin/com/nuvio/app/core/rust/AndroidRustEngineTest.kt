package com.nuvio.app.core.rust

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvFiles
import com.nuvio.app.features.livetv.LiveTvGuide
import com.nuvio.app.features.streams.StreamBadgeFilter
import com.nuvio.app.features.streams.StreamBadgeImport
import com.nuvio.app.features.streams.StreamBadgeMatcher
import com.nuvio.app.features.streams.StreamBadgeRules
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assume.assumeNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Compares the Rust engine with the Kotlin code it takes over from. Runs when this computer has the engine: build it
 * with `cargo build --release -p nuvio-android` and start Gradle with LD_LIBRARY_PATH set to rust/target/release.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AndroidRustEngineTest {
    private val before = rustEngine

    @Before
    fun setUp() = assumeNotNull(AndroidRustEngine.load())

    @After
    fun tearDown() {
        rustEngine = before
    }

    private fun <T> withBoth(run: () -> T): T {
        rustEngine = null
        val kotlin = run()
        rustEngine = AndroidRustEngine
        assertEquals(kotlin, run())
        return kotlin
    }

    @Test
    fun `finds the same badges`() {
        val patterns = listOf(
            "(?i)\\bremux\\b", "(?i)(?<![^\\s\\[(_\\-.,])(english|eng)(?![ .\\-_]?sub(title)?s?)(?=[\\s\\)\\]_.\\-,]|$)",
            "(?i)^(?=.*(?:2160[pi]?|4k|uhd))(?!.*(?:1080[pi]?|720[pi]?))", "(?i)(?<![\\s\\S])(?=[\\s\\S]*?seadex)",
            "\\p{Alpha}{9}", "(unclosed", "\\hHDR",
        )
        val rules = StreamBadgeRules(
            listOf(StreamBadgeImport("https://example.test/badges.json", patterns.map { StreamBadgeFilter(name = it, pattern = it) })),
        )
        val texts = listOf("Movie.2026.2160p.REMUX-GRP", "Movie ENG Subs HDR", "Movie.ENG.4K.1080p", "📺 SeaDex", "Extraordinary", "")
        val found = withBoth {
            val filters = StreamBadgeMatcher.compile(rules)
            texts.map { text -> StreamBadgeMatcher.matchedBadges(listOf(text), filters).map { patterns.indexOf(it.name) } }
        }
        assertEquals(listOf(listOf(0, 2), listOf(6), listOf(1), listOf(3), listOf(4), emptyList()), found)
    }

    @Test
    fun `reads the same guide`() {
        val now = System.currentTimeMillis()
        val time = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC)
        fun at(minutes: Int) = time.format(Instant.ofEpochMilli(now + minutes * 60_000L)) + " +0000"
        val details = listOf(
            "<desc>x</desc>", "<sub-title>Final ¦ one</sub-title><desc>Live: City v Rovers.</desc><category>Football</category><live/>",
            "<desc>@ Harbour Bears. ${"é😀".repeat(200)}</desc>", "<desc>Ζωντανά από το λιμάνι</desc>", "<previously-shown start=\"2020\"/><desc>\n Прямая трансляция\n</desc>",
            "<desc>Alive and well, vivid</desc><live></live>", "<desc>CANLI maç</desc>", "<sub-title>Only this</sub-title>", "<desc>${"a ".repeat(120)}live</desc>",
        )
        val xml = buildString {
            append("<?xml version=\"1.0\"?><!DOCTYPE tv SYSTEM \"xmltv.dtd\"><tv><channel id=\"c3.uk\"><display-name>Third HD</display-name></channel>")
            for (channel in 1..5) for (slot in -3..60) {
                append("<programme start=\"${at(slot * 30)}\" stop=\"${at(slot * 30 + 30)}\" channel=\"C$channel.uk\">")
                append("<title>$channel &amp; <![CDATA[<$slot>]]>\tÉté</title>")
                // What a game is found in, as each reader has to keep the same of it.
                append(details[(slot + 3) % details.size])
                append("</programme>")
            }
        }
        val channels = listOf("One" to "c1.UK", "Two" to "C2.uk", "Third" to null, "None" to "c9").map { (name, id) ->
            LiveTvChannel(id = name, name = name, streamUrl = "http://example.test/$name", guideId = id)
        }
        LiveTvFiles.initialize(ApplicationProvider.getApplicationContext())
        MockWebServer().use { server ->
            repeat(2) { server.enqueue(MockResponse().setBody(xml)) }
            val url = server.url("/xmltv.php").toString()
            val programmes = withBoth {
                val guide: LiveTvGuide = runBlocking { LiveTvFiles.guide(url, channels, now, maxAgeMs = 0) }
                val saved = runBlocking { LiveTvFiles.savedGuide(url, channels) }
                assertEquals(now, saved?.readAtMs)
                assertEquals(channels.map(guide::programmesFor).map { list -> list.map { it.startMs } }, channels.map(saved!!.guide::programmesFor).map { list -> list.map { it.startMs } })
                channels.map(guide::programmesFor).map { list -> list.map { it.copy(title = it.title.replace('\t', ' '), detail = it.detail?.replace('\n', ' ')) } }
            }
            assertTrue(programmes.take(3).all { it.size == 48 } && programmes[3].isEmpty())
            assertEquals(7, programmes[0].mapNotNull { it.detail?.take(8) }.distinct().size)
            assertEquals("1 & <0> Été", programmes[0].first { it.startMs >= now - 60_000 }.title)
        }
    }
}
