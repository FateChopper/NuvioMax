package com.nuvio.app.features.player

import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.nuvio.app.features.livetv.LiveTvPlayback
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import okhttp3.Interceptor
import okhttp3.Response
import java.util.concurrent.TimeUnit

/**
 * Reads a channel that is one long stream (MPEG-TS). When the server hangs up or falls silent, it connects again and goes
 * on where the channel was, so the player only sees one connection that never ends. Everything else, such as HLS, is
 * passed on as it is.
 *
 * The same rules as in `steady/line.rs` of the TV and desktop app.
 */
@OptIn(UnstableApi::class)
internal class LongLineDataSource(
    private val upstream: DataSource,
    private val channel: Uri,
    private val now: () -> Long = SystemClock::elapsedRealtime,
    private val pause: (Long) -> Unit = Thread::sleep,
    /** Where the channel is now, which changes when a portal makes links. */
    private val address: () -> Uri = { channel },
    /** Asks for a new link. Null when there is none. */
    private val renew: () -> Uri? = { null },
) : DataSource by upstream {
    private lateinit var asked: DataSpec
    private val chunk = ByteArray(16 * 1024)
    /** What the player gets next. */
    private var ready = ByteArray(0)
    private var given = 0
    private val out = ByteArrayOutputStream()
    private var splice: TsSplice? = null
    /** The connection was lost, or never came back. */
    private var lost = false
    /** The server answered, and said no. Asking again wouldn't change that. */
    private var refused = false
    /** When the new connection began, until something new comes. */
    private var joinedAt: Long? = null

    override fun open(dataSpec: DataSpec): Long {
        splice = null
        ready = ByteArray(0)
        given = 0
        lost = false
        refused = false
        joinedAt = null
        if (dataSpec.uri != channel || dataSpec.position != 0L) return upstream.open(dataSpec)
        asked = dataSpec.withUri(address()).withAdditionalHeaders(mapOf(LongLineTimeouts.MARK to "1"))
        val length = upstream.open(asked)
        if (length != C.LENGTH_UNSET.toLong()) return length
        val first = ByteArrayOutputStream()
        while (first.size() <= TsSplice.PACKET) {
            val count = upstream.read(chunk, 0, chunk.size)
            if (count == C.RESULT_END_OF_INPUT) break
            first.write(chunk, 0, count)
        }
        val bytes = first.toByteArray()
        if (bytes.size > TsSplice.PACKET && bytes[0] == TsSplice.SYNC && bytes[TsSplice.PACKET] == TsSplice.SYNC) {
            splice = TsSplice().also { it.feed(bytes, bytes.size, out) }
            handOver()
        } else {
            ready = bytes
        }
        return length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        while (given == ready.size) {
            val splice = splice ?: return upstream.read(buffer, offset, length)
            if (!more(splice)) return C.RESULT_END_OF_INPUT
        }
        val count = minOf(length, ready.size - given)
        ready.copyInto(buffer, offset, given, given + count)
        given += count
        return count
    }

    // Not left to the delegation, which skips methods that Java interfaces implement themselves.
    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    private fun handOver() {
        ready = out.toByteArray()
        given = 0
        out.reset()
    }

    /** False when the channel can't be reached any more, or only goes on with another clock, which the player opens anew. */
    private fun more(splice: TsSplice): Boolean {
        var lostAt = 0L
        var tries = 0
        var isNewLink = false
        // The old link may have been good for one connection only.
        fun renewOnce() {
            if (isNewLink) return
            asked = asked.withUri(renewed() ?: return)
            isNewLink = true
            refused = false
        }
        while (true) {
            if (!lost) {
                val count = attempt { upstream.read(chunk, 0, chunk.size) } ?: C.RESULT_END_OF_INPUT
                if (count > 0) {
                    if (!splice.feed(chunk, count, out)) return false
                    // What was there already comes in one go. A server that takes longer over it has begun its clock again.
                    if (splice.isBehind && now() - (joinedAt ?: now()) > REPEATS_FOR) return false
                    if (!splice.isBehind) joinedAt = null
                    if (out.size() == 0) continue
                    handOver()
                    return true
                }
                lost = true
                splice.join()
                attempt { upstream.close() }
                if (tries > 0) renewOnce()
            }
            // Counted from the last new bytes, so a server that only repeats itself is given up too.
            if (tries == 0) lostAt = now() else if (now() - lostAt > TRIES_FOR) return false
            try {
                pause(PAUSES[tries.coerceAtMost(PAUSES.lastIndex)])
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                throw InterruptedIOException()
            }
            tries++
            val opened = attempt { upstream.open(asked) }
            if (opened == null) {
                attempt { upstream.close() }
                renewOnce()
            }
            if (refused) return false
            lost = opened == null
            joinedAt = now()
        }
    }

    private fun renewed(): Uri? = try {
        renew()
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        throw InterruptedIOException()
    }

    /** Null when the line failed. The player giving up the read is no failure of the line. */
    private fun <T> attempt(what: () -> T): T? = try {
        what()
    } catch (error: IOException) {
        val givenUp = generateSequence<Throwable>(error) { it.cause }.any { it is InterruptedIOException && it !is SocketTimeoutException }
        if (Thread.currentThread().isInterrupted || givenUp) throw error
        if (error is HttpDataSource.InvalidResponseCodeException && error.responseCode in FINAL) refused = true
        null
    }

    class Factory(private val upstream: DataSource.Factory, private val url: String) : DataSource.Factory {
        override fun createDataSource(): DataSource = LongLineDataSource(
            upstream = upstream.createDataSource(),
            channel = Uri.parse(url),
            address = { Uri.parse(LiveTvPlayback.address(url)) },
            renew = { runBlocking { LiveTvPlayback.renew(url) }?.let(Uri::parse) },
        )
    }

    private companion object {
        /** How long it tries to connect again. */
        const val TRIES_FOR = 40_000L
        const val REPEATS_FOR = 2_000L
        /** Signed out, or gone. Others, such as too many connections, pass when the server forgets the old one. */
        val FINAL = setOf(401, 404, 410)
        val PAUSES = longArrayOf(0, 500, 1_000, 2_000, 3_000)
    }
}

/** Notices sooner than for other videos that a channel fell silent. [LongLineDataSource] marks its requests for it. */
internal object LongLineTimeouts : Interceptor {
    const val MARK = "X-Long-Line"
    private const val SILENT = 4L

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.header(MARK) == null) return chain.proceed(request)
        val response = chain.proceed(request.newBuilder().removeHeader(MARK).build())
        if (response.isSuccessful && response.body.contentLength() < 0) response.body.source().timeout().timeout(SILENT, TimeUnit.SECONDS)
        return response
    }
}
