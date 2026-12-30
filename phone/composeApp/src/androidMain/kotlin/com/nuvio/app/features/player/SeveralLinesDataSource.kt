package com.nuvio.app.features.player

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import java.io.IOException
import java.io.InterruptedIOException
import java.util.ArrayDeque
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/**
 * Reads a film over several connections when one of them is too slow for it. A server far away gives each connection
 * only a part of what the line can carry, and there a few of them side by side add up.
 *
 * Every film starts on one connection, and most stay there. More are opened only when the player keeps waiting for
 * data while its buffer is short, and they are given up again when they don't help or the server refuses them.
 *
 * The idea is from Nuvio TV and Nuviofy (GPL-3.0). When to do it, and when to stop, is this app's own.
 */
@OptIn(UnstableApi::class)
internal class SeveralLinesDataSource(
    private val single: DataSource,
    private val extra: DataSource.Factory,
    private val memory: LineMemory,
    private val isShort: () -> Boolean,
    private val limits: Limits = Limits(),
    private val nanos: () -> Long = SystemClock::elapsedRealtimeNanos,
) : DataSource {
    data class Limits(
        val lines: Int = 3,
        val pieceBytes: Int = 4 * 1024 * 1024,
        val smallestFileBytes: Long = 64L * 1024 * 1024,
        val watchMs: Long = 6_000L,
        val waitingShare: Double = 0.85,
        val gain: Double = 1.2,
        val reopenWaitsMs: List<Long> = listOf(300L, 1_000L),
    )

    /** What was learned about a video's server. All sources of one player share it. */
    class LineMemory {
        /** The speed one connection had, in bytes a second, once several were opened. */
        @Volatile var singleSpeed = 0.0

        @Volatile var refused = false
    }

    private var spec: DataSpec? = null
    private var ledTo: Uri? = null
    private var position = 0L
    private var end = C.LENGTH_UNSET.toLong()
    private var singleOpen = false
    private var splittable = false

    /** Where the one connection hands over to the pieces. */
    private var singleUntil = Long.MAX_VALUE
    private val pieces = ArrayDeque<Piece>()
    private val spares = ArrayDeque<ByteArray>()
    private var headOffset = 0
    private var nextPieceAt = 0L

    private var windowStart = 0L
    private var windowWaited = 0L
    private var windowBytes = 0L
    private var windowPieces = 0

    override fun addTransferListener(transferListener: TransferListener) = single.addTransferListener(transferListener)

    override fun getUri(): Uri? = ledTo

    override fun getResponseHeaders(): Map<String, List<String>> = single.responseHeaders

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        position = dataSpec.position
        singleUntil = Long.MAX_VALUE
        singleOpen = true
        val length = single.open(dataSpec)
        ledTo = single.uri ?: dataSpec.uri
        end = if (length == C.LENGTH_UNSET.toLong()) length else position + length
        splittable = length >= limits.smallestFileBytes && !memory.refused && servesRanges()
        resetWindow()
        // The server is known to be slow, so a jump within the film doesn't wait to find that out again.
        if (splittable && memory.singleSpeed > 0.0) openLines()
        return length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (position >= singleUntil) return readPieces(buffer, offset, length)
        val started = nanos()
        val room = minOf(length.toLong(), singleUntil - position).toInt()
        val count = single.read(buffer, offset, room)
        if (count == C.RESULT_END_OF_INPUT) return count
        position += count
        measure(count, nanos() - started)
        if (singleUntil == Long.MAX_VALUE && splittable && isTooSlow()) openLines()
        return count
    }

    override fun close() {
        dropPieces()
        spares.clear()
        splittable = false
        closeSingle()
    }

    private fun closeSingle() {
        if (!singleOpen) return
        singleOpen = false
        single.close()
    }

    private fun servesRanges(): Boolean = single.responseHeaders.any { (name, values) ->
        name.equals("Content-Range", ignoreCase = true) ||
            name.equals("Accept-Ranges", ignoreCase = true) && values.any { it.equals("bytes", ignoreCase = true) }
    }

    private fun resetWindow() {
        windowStart = nanos()
        windowWaited = 0L
        windowBytes = 0L
        windowPieces = 0
    }

    private fun measure(bytes: Int, waited: Long) {
        windowBytes += bytes
        windowWaited += waited
    }

    /** The bytes a second of a whole window in which the player did little but wait, or null. */
    private fun waitingSpeed(): Double? {
        val elapsed = nanos() - windowStart
        if (elapsed < limits.watchMs * 1_000_000) return null
        val speed = (windowBytes * 1e9 / elapsed).takeIf { windowWaited >= elapsed * limits.waitingShare }
        resetWindow()
        return speed
    }

    private fun isTooSlow(): Boolean {
        val speed = waitingSpeed() ?: return false
        if (!isShort()) return false
        memory.singleSpeed = speed
        return true
    }

    private fun openLines() {
        singleUntil = position + limits.pieceBytes
        nextPieceAt = singleUntil
        if (singleUntil >= end) {
            singleUntil = Long.MAX_VALUE
            splittable = false
            return
        }
        Log.i(TAG, "one connection gives ${(memory.singleSpeed / 1024).toInt()} KB/s, opening more")
        // The first connection still brings its own piece, so one less is needed beside it.
        fillLines(limits.lines - 1)
        resetWindow()
    }

    private fun fillLines(count: Int = limits.lines) {
        while (pieces.size < count && nextPieceAt < end) {
            val size = minOf(limits.pieceBytes.toLong(), end - nextPieceAt).toInt()
            val piece = Piece(nextPieceAt, size, spares.poll() ?: ByteArray(limits.pieceBytes))
            val pieceSpec = requireNotNull(spec).buildUpon()
                .setUri(requireNotNull(ledTo))
                .setPosition(piece.start)
                .setLength(size.toLong())
                .build()
            piece.job = workers.submit { piece.fetch(extra.createDataSource(), pieceSpec) }
            pieces.add(piece)
            nextPieceAt += size
        }
    }

    private fun readPieces(buffer: ByteArray, offset: Int, length: Int): Int {
        val head = pieces.peek() ?: return if (position >= end) C.RESULT_END_OF_INPUT else backToOne(buffer, offset, length)
        val started = nanos()
        val count = head.read(headOffset, buffer, offset, length)
        if (count < 0) return backToOne(buffer, offset, length)
        // Kept until here, because it can simply go on when the server refused the others.
        if (singleOpen) {
            closeSingle()
            // Until here it was still the first connection's own speed.
            resetWindow()
        }
        fillLines()
        measure(count, nanos() - started)
        headOffset += count
        position += count
        if (headOffset == head.size) {
            pieces.poll()
            spares.add(head.bytes)
            headOffset = 0
            windowPieces++
        }
        // The pieces of one round arrive side by side but are read one after the other: the first as fast as it comes,
        // the others at once. Only a whole round tells how fast they are together.
        val speed = if (headOffset == 0 && windowPieces >= limits.lines) waitingSpeed() else null
        if (speed != null && speed < memory.singleSpeed * limits.gain) {
            Log.i(TAG, "several connections bring no more, back to one")
            return count.also { resumeOne() }
        }
        return count
    }

    private fun backToOne(buffer: ByteArray, offset: Int, length: Int): Int {
        Log.i(TAG, "the server refused another connection, back to one")
        resumeOne()
        return read(buffer, offset, length)
    }

    private fun resumeOne() {
        memory.refused = true
        splittable = false
        dropPieces()
        singleUntil = Long.MAX_VALUE
        if (!singleOpen) reopenSingle()
        resetWindow()
    }

    /** A server that counts connections needs a moment to notice that the others are gone. */
    private fun reopenSingle() {
        // The link itself, not where it led: that place may be what stopped working.
        val rest = requireNotNull(spec).buildUpon()
            .setPosition(position)
            .setLength(if (end >= 0L) end - position else end)
            .build()
        for (waitMs in limits.reopenWaitsMs) {
            try {
                singleOpen = true
                single.open(rest)
                return
            } catch (_: HttpDataSource.InvalidResponseCodeException) {
                closeSingle()
                try {
                    Thread.sleep(waitMs)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException()
                }
            }
        }
        singleOpen = true
        single.open(rest)
    }

    private fun dropPieces() {
        pieces.forEach(Piece::cancel)
        pieces.clear()
        headOffset = 0
    }

    private class Piece(val start: Long, val size: Int, val bytes: ByteArray) {
        private val lock = Object()
        private var filled = 0
        private var failed = false

        @Volatile private var cancelled = false

        @Volatile var job: Future<*>? = null

        fun fetch(source: DataSource, spec: DataSpec) {
            try {
                try {
                    source.open(spec)
                    var count = 0
                    while (count < size) {
                        if (cancelled) return
                        val read = source.read(bytes, count, size - count)
                        if (read == C.RESULT_END_OF_INPUT) throw IOException("a piece ended early")
                        count += read
                        synchronized(lock) {
                            filled = count
                            lock.notifyAll()
                        }
                    }
                } finally {
                    source.close()
                }
            } catch (error: Exception) {
                if (!cancelled) Log.w(TAG, "a piece failed: ${error.javaClass.simpleName}")
                synchronized(lock) {
                    failed = filled < size
                    lock.notifyAll()
                }
            }
        }

        /** Copies what is there from [from] on, waiting for the first byte, or returns -1 when it won't come. */
        fun read(from: Int, target: ByteArray, offset: Int, length: Int): Int {
            val available = synchronized(lock) {
                try {
                    while (filled <= from && !failed) lock.wait()
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException()
                }
                filled - from
            }
            if (available <= 0) return -1
            val count = minOf(available, length)
            bytes.copyInto(target, offset, from, from + count)
            return count
        }

        fun cancel() {
            cancelled = true
            job?.cancel(true)
        }
    }

    class Factory(
        private val single: DataSource.Factory,
        private val extra: DataSource.Factory,
        private val isShort: () -> Boolean,
    ) : DataSource.Factory {
        private val memory = LineMemory()

        override fun createDataSource(): DataSource =
            SeveralLinesDataSource(single.createDataSource(), extra, memory, isShort)
    }

    companion object {
        private const val TAG = "SeveralLines"

        private val workers: ExecutorService by lazy {
            (Executors.newCachedThreadPool { Thread(it, "film-line").apply { isDaemon = true } }
                as java.util.concurrent.ThreadPoolExecutor).apply { setKeepAliveTime(10, TimeUnit.SECONDS) }
        }

        /** A playlist account often allows one connection only, and another one would throw the first out. */
        private val accountPath = Regex("/(movie|series|live)/[^/]+/[^/]+/\\d+(\\.\\w+)?$")

        fun mayServe(url: String): Boolean {
            val uri = Uri.parse(url)
            val isWeb = uri.scheme.equals("https", ignoreCase = true) || uri.scheme.equals("http", ignoreCase = true)
            return isWeb && !accountPath.containsMatchIn(uri.path.orEmpty())
        }
    }
}
