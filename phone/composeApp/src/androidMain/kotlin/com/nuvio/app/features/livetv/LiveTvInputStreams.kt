package com.nuvio.app.features.livetv

import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream

/** Fails with [LiveTvProblem.TooLarge] once more than [maxBytes] come out of [input]. */
internal class Bounded(private val input: InputStream, private val maxBytes: Long) : InputStream() {
    private var count = 0L

    override fun read(): Int = input.read().also { if (it >= 0) count(1) }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        input.read(buffer, offset, length).also { if (it > 0) count(it) }

    override fun close() = input.close()

    private fun count(bytes: Int) {
        count += bytes
        if (count > maxBytes) throw LiveTvException(LiveTvProblem.TooLarge)
    }
}

/** Fails with [LiveTvProblem.NotAPlaylist] at a line too long for any channel, before it fills the memory. */
internal class ShortLines(private val input: InputStream) : InputStream() {
    private var length = 0

    override fun read(): Int = input.read().also { if (it >= 0) count(it.toByte()) }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        input.read(buffer, offset, length).also { read -> for (index in offset until offset + read) count(buffer[index]) }

    private fun count(byte: Byte) {
        length = if (byte == LineFeed || byte == CarriageReturn) 0 else length + 1
        if (length > MaxLineBytes) throw LiveTvException(LiveTvProblem.NotAPlaylist)
    }

    private companion object {
        /** Room for a logo written into the line. */
        const val MaxLineBytes = 1024 * 1024
        const val LineFeed = '\n'.code.toByte()
        const val CarriageReturn = '\r'.code.toByte()
    }
}

/** Tells a connection that fails from content that is damaged. */
internal class NetworkStream(private val input: InputStream) : InputStream() {
    override fun read(): Int = reading { input.read() }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = reading { input.read(buffer, offset, length) }

    override fun close() = input.close()

    private inline fun reading(read: () -> Int): Int = try {
        read()
    } catch (_: IOException) {
        throw LiveTvException(LiveTvProblem.NoConnection)
    }
}

internal inline fun <T> File.readUnpacked(maxBytes: Long, block: (InputStream) -> T): T = inputStream().use { it.readUnpacked(maxBytes, block) }

/** Gives [block] at most [maxBytes] of the unzipped content. Damaged content is [LiveTvProblem.NotAPlaylist]. */
internal inline fun <T> InputStream.readUnpacked(maxBytes: Long, block: (InputStream) -> T): T = try {
    block(Bounded(unpacked(), maxBytes))
} catch (_: IOException) {
    throw LiveTvException(LiveTvProblem.NotAPlaylist)
}

/** The stream's content, unzipped when it is a gzip file whatever its name or headers say. */
internal fun InputStream.unpacked(): InputStream {
    val buffered = BufferedInputStream(this, 64 * 1024)
    buffered.mark(2)
    val gzip = buffered.read() == 0x1f && buffered.read() == 0x8b
    buffered.reset()
    return if (gzip) GZIPInputStream(buffered, 64 * 1024) else buffered
}
