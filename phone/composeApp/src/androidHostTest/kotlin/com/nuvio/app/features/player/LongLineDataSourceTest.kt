package com.nuvio.app.features.player

import android.app.Application
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LongLineDataSourceTest {
    private val channel = Uri.parse("http://tv/1")

    /** Gives one answer for each connection. Null refuses it. After the last byte the line breaks, or ends. */
    private class Server(private val answers: List<ByteArray?>, private val length: Long = -1, private val breaks: IOException? = IOException(), private val refusal: IOException = IOException("refused")) : DataSource {
        val opened = mutableListOf<DataSpec>()
        private var body = ByteArray(0)
        private var at = 0

        override fun open(dataSpec: DataSpec): Long {
            opened += dataSpec
            body = answers.getOrNull(opened.size - 1) ?: throw refusal
            at = 0
            return length
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (at == body.size) return if (breaks == null) C.RESULT_END_OF_INPUT else throw breaks
            val count = minOf(length, 500, body.size - at)
            body.copyInto(buffer, offset, at, at + count)
            at += count
            return count
        }

        override fun close() = Unit
        override fun getUri(): Uri? = null
        override fun addTransferListener(transferListener: TransferListener) = Unit
    }

    private var clock = 0L

    private fun DataSource.everything(uri: Uri = channel): ByteArray {
        open(DataSpec(uri))
        val (out, buffer) = ByteArrayOutputStream() to ByteArray(700)
        while (true) {
            val count = read(buffer, 0, buffer.size)
            if (count == C.RESULT_END_OF_INPUT) return out.toByteArray()
            out.write(buffer, 0, count)
        }
    }

    private fun line(server: Server) = LongLineDataSource(server, channel, { clock }, { clock += it + 100 })

    @Test
    fun goesOnWhereTheChannelBrokeOff() {
        for (breaks in listOf(null, IOException())) {
            clock = 0
            val server = Server(listOf(TsChannel.part(0, 100), null, TsChannel.part(60, 200)), breaks = breaks)
            val got = line(server).everything()
            assertEquals((0..198).toList(), TsChannel.seen(got, TsChannel.VIDEO))
            assertEquals((0..198).toList(), TsChannel.seen(got, TsChannel.SOUND))
            // It is given up in the end, after trying for a while.
            assertTrue(clock in 40_000..50_000, "$clock")
        }
    }

    @Test
    fun doesNotAskAgainWhenTheServerSaysNo() {
        val no = HttpDataSource.InvalidResponseCodeException(404, null, null, emptyMap(), DataSpec(channel), ByteArray(0))
        val server = Server(listOf(TsChannel.part(0, 100)), refusal = no)
        line(server).everything()
        assertEquals(2, server.opened.size)
    }

    @Test
    fun takesANewLinkFromThePortalWhenTheOldOneIsNoLongerGood() {
        val no = HttpDataSource.InvalidResponseCodeException(404, null, null, emptyMap(), DataSpec(channel), ByteArray(0))
        val server = Server(listOf(TsChannel.part(0, 100), null, TsChannel.part(60, 200)), refusal = no)
        val links = ArrayDeque(listOf("http://tv/1?new"))
        val got = LongLineDataSource(server, channel, { clock }, { clock += it + 100 }, { Uri.parse("http://tv/1?now") }) {
            links.removeFirstOrNull()?.let(Uri::parse)
        }.everything()
        assertEquals((0..198).toList(), TsChannel.seen(got, TsChannel.SOUND))
        // The last one is refused too, and the portal has no other.
        assertEquals(listOf("now", "now", "new", "new"), server.opened.map { it.uri.query })
    }

    @Test
    fun asksThePortalAgainWhenItCouldNotBeReachedEither() {
        val server = Server(listOf(TsChannel.part(0, 100), null, null, TsChannel.part(60, 200)))
        val links = ArrayDeque(listOf(null, "http://tv/1?new"))
        LongLineDataSource(server, channel, { clock }, { clock += it + 100 }, { Uri.parse("http://tv/1?now") }) {
            links.removeFirstOrNull()?.let(Uri::parse)
        }.everything()
        assertEquals(listOf("now", "now", "now", "new"), server.opened.take(4).map { it.uri.query })
    }

    @Test
    fun endsWhereTheClockBeginsAgainSoThatThePlayerOpensItAnew() {
        val got = line(Server(listOf(TsChannel.part(0, 100, 90_000_000), TsChannel.part(0, 100)))).everything()
        assertEquals(98, TsChannel.seen(got, TsChannel.VIDEO).last())
        assertTrue(clock < 1_000)
    }

    @Test
    fun leavesListsAndFilesAndTheirPartsToThePlayer() {
        val list = "#EXTM3U".encodeToByteArray()
        val part = TsChannel.part(0, 20)
        val ends = Server(listOf(list), breaks = null)
        assertContentEquals(list, line(ends).everything())
        val file = Server(listOf(part), length = part.size.toLong(), breaks = null)
        assertContentEquals(part, line(file).everything())
        // A piece of a list ends where it ends.
        val piece = Server(listOf(part, part), breaks = null)
        assertContentEquals(part, line(piece).everything(Uri.parse("http://tv/piece.ts")))
        assertEquals(listOf(1, 1, 1), listOf(ends, file, piece).map { it.opened.size })
        assertTrue(piece.opened.single().httpRequestHeaders.isEmpty())
    }

    @Test
    fun stopsAtOnceWhenThePlayerGivesUpTheRead() {
        val server = Server(listOf(TsChannel.part(0, 20)), breaks = IOException(InterruptedIOException()))
        assertFailsWith<IOException> { line(server).everything() }
        assertEquals(1, server.opened.size)
    }

    /** With real connections: the server falls silent, and the new one is there long before the usual timeout. */
    @Test
    fun noticesASilentServer() {
        ServerSocket(0).use { socket ->
            val requests = mutableListOf<String>()
            thread(isDaemon = true) {
                for (part in listOf(TsChannel.part(0, 100), TsChannel.part(60, 200))) {
                    val line = runCatching { socket.accept() }.getOrNull() ?: return@thread
                    requests += line.getInputStream().bufferedReader().lineSequence().takeWhile { it.isNotEmpty() }.joinToString("\n")
                    line.getOutputStream().apply { write("HTTP/1.1 200 OK\r\n\r\n".encodeToByteArray()); write(part); flush() }
                }
            }
            val url = "http://127.0.0.1:${socket.localPort}/1"
            val source = LongLineDataSource.Factory(PlayerPlaybackNetworking.createHttpDataSourceFactory(), url).createDataSource()
            val began = System.nanoTime()
            source.open(DataSpec(Uri.parse(url)))
            val (got, buffer) = ByteArrayOutputStream() to ByteArray(4096)
            while (TsChannel.seen(got.toByteArray(), TsChannel.SOUND).size < 199) got.write(buffer, 0, source.read(buffer, 0, buffer.size))
            source.close()
            assertEquals((0..198).toList(), TsChannel.seen(got.toByteArray(), TsChannel.VIDEO))
            assertTrue(System.nanoTime() - began < 8_000_000_000)
            assertTrue(requests.none { it.contains(LongLineTimeouts.MARK, ignoreCase = true) })
        }
    }
}
