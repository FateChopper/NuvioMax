package com.nuvio.app.features.player

import android.app.Application
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/** A server that gives every connection the same small speed, or shares one speed among all of them. */
private class SlowServer(
    private val sizeBytes: Long,
    private val bytesPerSecond: Int,
    private val shared: Boolean = false,
    private val refusesAfter: Int = Int.MAX_VALUE,
) {
    private val socket = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val active = AtomicInteger()
    val most = AtomicInteger()
    val url get() = "http://127.0.0.1:${socket.localPort}/film.mkv"

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) runCatching { socket.accept() }.onSuccess { thread(isDaemon = true) { runCatching { serve(it) } } }
        }
    }

    fun stop() = socket.close()

    /** Waits until it noticed that everybody left, and counts from new. */
    fun countAgain() {
        while (active.get() > 0) Thread.sleep(10)
        most.set(0)
    }

    private fun serve(line: Socket) = line.use {
        val input = it.getInputStream().bufferedReader()
        while (true) {
            val request = generateSequence { input.readLine() }.takeWhile(String::isNotEmpty).toList().ifEmpty { return }
            val range = request.firstOrNull { row -> row.startsWith("Range:", ignoreCase = true) }?.substringAfter("bytes=")
            val from = range?.substringBefore('-')?.toLong() ?: 0L
            val to = range?.substringAfter('-')?.toLongOrNull() ?: (sizeBytes - 1)
            val now = active.incrementAndGet()
            most.updateAndGet { old -> maxOf(old, now) }
            try {
                val out = it.getOutputStream()
                if (now > refusesAfter) {
                    out.write("HTTP/1.1 429 Too Many Requests\r\nContent-Length: 0\r\n\r\n".toByteArray())
                    continue
                }
                out.write(
                    ("HTTP/1.1 206 Partial Content\r\nAccept-Ranges: bytes\r\nContent-Length: ${to - from + 1}\r\n" +
                        "Content-Range: bytes $from-$to/$sizeBytes\r\n\r\n").toByteArray(),
                )
                send(out, from, to)
            } finally {
                active.decrementAndGet()
            }
        }
    }

    private fun send(out: OutputStream, from: Long, to: Long) {
        var at = from
        while (at <= to) {
            val speed = if (shared) bytesPerSecond / active.get().coerceAtLeast(1) else bytesPerSecond
            val chunk = ByteArray(minOf(speed / 100L, to - at + 1).toInt()) { index -> byteAt(at + index) }
            out.write(chunk)
            out.flush()
            at += chunk.size
            Thread.sleep(10)
        }
    }
}

private fun byteAt(position: Long): Byte = (position * 31 + position / 251).toByte()

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SeveralLinesDataSourceTest {
    private val size = 24L * 1024 * 1024
    private var server: SlowServer? = null
    private val limits = SeveralLinesDataSource.Limits(pieceBytes = 512 * 1024, smallestFileBytes = 1L, watchMs = 600L)
    private val memory = SeveralLinesDataSource.LineMemory()

    @AfterTest
    fun stop() = server?.stop() ?: Unit

    private fun source(isShort: Boolean = true): DataSource = SeveralLinesDataSource(
        single = PlayerPlaybackNetworking.createHttpDataSourceFactory().createDataSource(),
        extra = PlayerPlaybackNetworking.createHttpDataSourceFactory(ownConnections = true),
        memory = memory,
        isShort = { isShort },
        limits = limits,
        nanos = System::nanoTime,
    )

    /** Reads [count] bytes, checks each of them, and returns the bytes a second. */
    private fun DataSource.take(url: String, from: Long, count: Int): Double {
        val started = System.nanoTime()
        open(DataSpec(Uri.parse(url), from, C.LENGTH_UNSET.toLong()))
        try {
            val buffer = ByteArray(32 * 1024)
            var position = from
            while (position < from + count) {
                val read = read(buffer, 0, buffer.size)
                if (read == C.RESULT_END_OF_INPUT) break
                for (index in 0 until read) if (byteAt(position + index) != buffer[index]) fail("byte ${position + index} is wrong")
                position += read
            }
        } finally {
            close()
        }
        return count * 1e9 / (System.nanoTime() - started)
    }

    @Test
    fun aServerThatIsSlowForEachConnectionIsReadOverThree() {
        val slow = SlowServer(size, bytesPerSecond = 1_000_000).also { server = it }
        val first = source().take(slow.url, from = 0L, count = 6_000_000)
        // The server may still count the first one for a moment after it was closed.
        assertTrue(slow.most.get() in 3..4, "${slow.most}")
        // A jump goes on over three at once.
        val afterJump = source().take(slow.url, from = 10_000_000L, count = 6_000_000)
        println("one connection 1.0 MB/s, first read ${first / 1e6} MB/s, after a jump ${afterJump / 1e6} MB/s")
        assertTrue(first > 1_300_000, "$first")
        assertTrue(afterJump > 1_800_000, "$afterJump")
        assertFalse(memory.refused)
    }

    /** A piece takes longer than the time after which a speed is judged. */
    @Test
    fun aVerySlowServerIsNotGivenUpWithinOnePiece() {
        val slow = SlowServer(size, bytesPerSecond = 400_000).also { server = it }
        source().take(slow.url, from = 0L, count = 4_000_000)
        assertFalse(memory.refused)
    }

    @Test
    fun aFullBufferKeepsOneConnection() {
        val slow = SlowServer(size, bytesPerSecond = 1_000_000).also { server = it }
        source(isShort = false).take(slow.url, from = 0L, count = 2_000_000)
        assertEquals(1, slow.most.get())
    }

    @Test
    fun moreConnectionsThatBringNothingAreGivenUp() {
        val slow = SlowServer(size, bytesPerSecond = 1_500_000, shared = true).also { server = it }
        source().take(slow.url, from = 0L, count = 8_000_000)
        assertTrue(memory.refused)
        slow.countAgain()
        source().take(slow.url, from = 100L, count = 1_500_000)
        assertEquals(1, slow.most.get())
    }

    @Test
    fun aServerThatRefusesASecondConnectionIsReadToTheEndOverOne() {
        val slow = SlowServer(size, bytesPerSecond = 2_000_000, refusesAfter = 1).also { server = it }
        source().take(slow.url, from = size - 4_000_000L, count = 4_000_000)
        assertTrue(memory.refused)
    }

    @Test
    fun theEndIsReached() {
        val slow = SlowServer(size, bytesPerSecond = 1_000_000).also { server = it }
        memory.singleSpeed = 1_000_000.0
        val source = source()
        source.open(DataSpec(Uri.parse(slow.url), size - 1_700_000L, C.LENGTH_UNSET.toLong()))
        val buffer = ByteArray(64 * 1024)
        val total = generateSequence { source.read(buffer, 0, buffer.size).takeIf { it != C.RESULT_END_OF_INPUT } }.sum()
        source.close()
        assertEquals(1_700_000, total)
    }

    @Test
    fun playlistAccountsKeepTheirOneConnection() {
        assertFalse(SeveralLinesDataSource.mayServe("http://panel.example:8080/movie/name/word/1234.mkv"))
        assertTrue(SeveralLinesDataSource.mayServe("https://host.example/dl/abc/Film.mkv"))
        assertFalse(SeveralLinesDataSource.mayServe("content://films/1"))
    }
}
