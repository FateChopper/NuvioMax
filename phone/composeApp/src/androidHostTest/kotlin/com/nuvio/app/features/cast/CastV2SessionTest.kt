package com.nuvio.app.features.cast

import com.nuvio.app.features.player.SubtitleSyncCue
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Rule
import org.junit.rules.TemporaryFolder

/** The TV's side of the protocol, over a real socket. */
class CastV2SessionTest {
    @get:Rule val folder = TemporaryFolder()

    private val local = InetAddress.getLoopbackAddress()
    private val server = ServerSocket(0, 5, local)
    private val asked = LinkedBlockingQueue<Pair<CastMessage, JsonObject>>()
    @Volatile private var tv: Socket? = null
    private var clock = 0L
    private val session by lazy {
        CastV2Session({ Socket(local, server.localPort) }, { CastRelay(OkHttpClient(), local) }, { clock })
    }

    init {
        thread(isDaemon = true) {
            while (true) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                tv = socket
                thread(isDaemon = true) {
                    runCatching {
                        val input = DataInputStream(socket.getInputStream())
                        while (true) CastMessage.read(input)?.let { asked += it to Json.parseToJsonElement(it.payload).jsonObject }
                    }
                }
            }
        }
    }

    @AfterTest
    fun hangUp() {
        session.close()
        server.close()
    }

    private fun next(type: String): Pair<CastMessage, JsonObject> {
        while (true) {
            val message = assertNotNull(asked.poll(10, TimeUnit.SECONDS), "no $type")
            if (message.second["type"]?.jsonPrimitive?.content == type) return message
        }
    }

    private fun say(namespace: String, payload: String, source: String = "receiver-0") =
        CastMessage(source, "sender-0", "urn:x-cast:com.google.cast.$namespace", payload).writeTo(tv!!.getOutputStream())

    private fun launched() {
        next("LAUNCH")
        say("receiver", """{"type":"RECEIVER_STATUS","status":{"volume":{"level":0.4,"muted":false},"applications":[{"appId":"CC1AD845","sessionId":"s","transportId":"t"}]}}""")
    }

    private fun status(request: Int, state: String, at: Double, extra: String = "") = say(
        "media", """{"type":"MEDIA_STATUS","requestId":$request,"status":[{"mediaSessionId":7,"playerState":"$state","currentTime":$at$extra}]}""", "t",
    )

    private fun until(what: String, check: (CastPlayback) -> Boolean) {
        repeat(500) {
            if (check(session.playback.value)) return
            Thread.sleep(20)
        }
        error("$what: ${session.playback.value}")
    }

    private fun JsonObject.id() = getValue("requestId").jsonPrimitive.content.toInt()

    @Test
    fun aFilmPlaysAndIsSteered() {
        session.load(CastMedia("https://example.test/film.mp4", title = "Film", startPositionMs = 90_000, captions = "WEBVTT\n"))
        launched()
        val (message, load) = next("LOAD")
        assertEquals("t", message.destination)
        val media = load.getValue("media").jsonObject
        assertEquals("https://example.test/film.mp4", media.getValue("contentId").jsonPrimitive.content)
        assertEquals("90.0", load.getValue("currentTime").jsonPrimitive.content)
        val captions = media.getValue("tracks").jsonArray.single().jsonObject.getValue("trackContentId").jsonPrimitive.content
        (URL(captions).openConnection() as HttpURLConnection).let {
            assertEquals("*", it.getHeaderField("Access-Control-Allow-Origin"))
            assertEquals("WEBVTT\n", it.inputStream.reader().readText())
        }

        status(load.id(), "PLAYING", 90.0, ""","media":{"duration":600.0},"playbackRate":1""")
        until("playing") { it.playing && !it.loading && it.durationMs == 600_000L && it.volume == 0.4f }
        clock += 2_000
        assertEquals(92_000, session.positionMs())

        session.pause()
        assertEquals("7", next("PAUSE").second.getValue("mediaSessionId").jsonPrimitive.content)
        clock += 5_000
        assertEquals(92_000, session.positionMs())
        session.seekTo(300_000)
        assertEquals("300.0", next("SEEK").second.getValue("currentTime").jsonPrimitive.content)

        status(0, "IDLE", 600.0, ""","idleReason":"FINISHED"""")
        until("ended") { it.ended && it.problem == null }

        // The next episode uses the same connection.
        session.load(CastMedia("https://example.test/next.mp4", title = "Next"))
        assertEquals("0.0", next("LOAD").second.getValue("currentTime").jsonPrimitive.content)
        session.close()
        assertEquals("s", next("STOP").second.getValue("sessionId").jsonPrimitive.content)
    }

    @Test
    fun whatIsAskedWhileTheVideoOpensIsDoneOnceItIsOpen() {
        val number = session.load(CastMedia("https://example.test/film.mp4", title = "Film"))
        launched()
        val load = next("LOAD").second
        session.pause()
        session.setSpeed(1.5f)
        session.seekTo(40_000)
        until("asked") { it.speed == 1.5f && !it.playing }
        status(load.id(), "PLAYING", 0.0)

        assertEquals("40.0", next("SEEK").second.getValue("currentTime").jsonPrimitive.content)
        assertEquals("1.5", next("SET_PLAYBACK_RATE").second.getValue("playbackRate").jsonPrimitive.content)
        next("PAUSE")
        assertEquals(number, session.playback.value.load)
        assertEquals(number + 1, session.load(CastMedia("https://example.test/next.mp4", title = "Next")))
    }

    @Test
    fun aVideoThatHasEndedIsOpenedAgain() {
        session.load(CastMedia("https://example.test/film.mp4", title = "Film", startPositionMs = 5_000))
        launched()
        status(next("LOAD").second.id(), "PLAYING", 5.0, ""","media":{"duration":600.0}""")
        until("playing") { it.playing }
        status(0, "IDLE", 600.0, ""","idleReason":"FINISHED"""")
        until("ended") { it.ended }

        session.play()

        assertEquals("0.0", next("LOAD").second.getValue("currentTime").jsonPrimitive.content)
        until("opening") { it.loading && !it.ended }
    }

    @Test
    fun aFileTheTvRefusesIsTriedInOtherWaysThenReported() {
        session.load(CastMedia("https://example.test/film.mkv", title = "Film"))
        launched()
        val tries = List(3) {
            val load = next("LOAD").second
            say("media", """{"type":"LOAD_FAILED","requestId":${load.id()}}""", "t")
            load.getValue("media").jsonObject
        }
        assertEquals(listOf("video/x-matroska", "video/x-matroska", "video/mp4"), tries.map { it.getValue("contentType").jsonPrimitive.content })
        assertTrue(tries[1].getValue("contentId").jsonPrimitive.content.startsWith("http://127.0.0.1"))
        until("refused") { it.problem == CastProblem.CannotPlay }
    }

    @Test
    fun aBrokenConnectionComesBackWithoutStartingOver() {
        session.load(CastMedia("https://example.test/film.mp4", title = "Film"))
        launched()
        status(next("LOAD").second.id(), "PLAYING", 10.0)
        until("playing") { it.playing && !it.loading }
        tv!!.close()
        next("GET_STATUS")
        say("receiver", """{"type":"RECEIVER_STATUS","status":{"applications":[{"appId":"CC1AD845","sessionId":"s","transportId":"t"}]}}""")
        assertEquals("t", next("GET_STATUS").first.destination)
        assertNull(session.playback.value.problem)

        // Somebody starts something else on the TV.
        say("receiver", """{"type":"RECEIVER_STATUS","status":{"applications":[{"appId":"other","sessionId":"x","transportId":"y"}]}}""")
        until("ended") { it.problem == CastProblem.Ended && !it.playing }
    }

    @Test
    fun theRelayFetchesWithHeadersAndKeepsListsReachable(): Unit = MockWebServer().use { source ->
        source.enqueue(MockResponse().setBody("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"\npart1.ts\n").setHeader("Content-Type", "application/x-mpegurl"))
        source.enqueue(MockResponse().setResponseCode(206).setBody("abc").setHeader("Content-Range", "bytes 5-7/20"))
        CastRelay(OkHttpClient(), local).use { relay ->
            val list = URL(relay.share(source.url("/live/index.m3u8").toString(), mapOf("Referer" to "https://site.test/"), null)).readText()
            assertEquals("https://site.test/", source.takeRequest().getHeader("Referer"))
            assertFalse("${source.port}/" in list, list)
            val part = list.lines().single { it.startsWith("http") }
            val answer = (URL(part).openConnection() as HttpURLConnection).apply { setRequestProperty("Range", "bytes=5-7") }
            assertEquals("abc", answer.inputStream.reader().readText())
            assertEquals("bytes 5-7/20", answer.getHeaderField("Content-Range"))
            val asked = source.takeRequest()
            assertEquals("/live/part1.ts", asked.path)
            assertEquals("bytes=5-7", asked.getHeader("Range"))
            assertEquals("https://site.test/", asked.getHeader("Referer"))

            // Nothing else is served, neither files nor addresses.
            val port = URL(part).port
            for (path in listOf("/", "/etc/hosts", "/0-1", "/${"0".repeat(32)}/0-1")) {
                assertEquals(404, (URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection).responseCode)
            }
        }
    }

    @Test
    fun theRelayServesPartsOfADownload() {
        val file = folder.newFile("film.mkv").apply { writeText("0123456789") }
        CastRelay(OkHttpClient(), local).use { relay ->
            val address = relay.share(file.toURI().toString(), emptyMap(), "video/x-matroska")
            fun get(range: String?) = (URL(address).openConnection() as HttpURLConnection).apply { range?.let { setRequestProperty("Range", it) } }
            assertEquals("0123456789", get(null).inputStream.reader().readText())
            get("bytes=3-5").let {
                assertEquals(206, it.responseCode)
                assertEquals("bytes 3-5/10", it.getHeaderField("Content-Range"))
                assertEquals("345", it.inputStream.reader().readText())
            }
            assertEquals("89", get("bytes=8-").inputStream.reader().readText())
            assertEquals("89", get("bytes=-2").inputStream.reader().readText())
            assertEquals(416, get("bytes=10-").responseCode)
        }
    }

    @Test
    fun messagesSurviveTheWire() {
        val bytes = ByteArrayOutputStream()
        val message = CastMessage("sender-0", "receiver-0", "ns", "é".repeat(200))
        message.writeTo(bytes)
        assertEquals(message, CastMessage.read(DataInputStream(ByteArrayInputStream(bytes.toByteArray()))))
    }

    @Test
    fun whatCanBeCast() {
        assertTrue(canCastDirectly("https://host.test/a.mp4", emptyMap()))
        assertFalse(canCastDirectly("https://host.test/a.mp4", mapOf("Referer" to "x")))
        assertFalse(canCastDirectly("http://127.0.0.1:9000/a", emptyMap()))
        assertFalse(canCastDirectly("file:///data/a.mp4", emptyMap()))
        assertNull(castDevice("1", "Speaker", "Mini", "2052", "10.0.0.2", 8009))
        assertNotNull(castDevice("1", "TV", "Chromecast", "465413", "10.0.0.2", 8009))
        assertEquals(
            "WEBVTT\n\n01:00:01.500 --> 01:00:03.000\nA &lt;i>B\nC\n\n",
            webVtt(listOf(SubtitleSyncCue(3_601_500, 3_603_000, "A <i>B\n\nC"), SubtitleSyncCue(5_000, 5_000, "x"))),
        )
    }
}
