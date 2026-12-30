package com.nuvio.app.features.player

import java.io.ByteArrayOutputStream
import kotlin.math.abs

/**
 * Joins two connections to the same channel (MPEG-TS). The new one mostly begins a few seconds before where the old one
 * broke off, or a little after. What was there already is left out, so nothing is seen twice.
 *
 * The same rules as in `steady/splice.rs` of the TV and desktop app.
 */
internal class TsSplice {
    /** The sound or the picture. */
    private class Track {
        var video = false
        /** The part that is still arriving. Only whole ones go on, so that the next connection follows exactly. */
        val part = ByteArrayOutputStream()
        var stamp = 0L
        /** How many bytes of it are still to come. Pictures often don't say. */
        var missing = UNKNOWN
        /** The stamp of the last one that went on. */
        var last: Long? = null
        /** The new connection hasn't come to where the old one ended. */
        var behind = false
        /** The first stamp of the new connection. */
        var first: Long? = null
        /** The number of the last packet, also of the last one that went on, and what is added to those that come. */
        var counter = 0
        var sent = 0
        var shift = 0
    }

    private class Head(val video: Boolean, val stamp: Long, val whole: Boolean, val length: Int)

    private val packet = ByteArray(PACKET)
    private var filled = 0
    private val tracks = HashMap<Int, Track>()
    private var strangers = 0
    /** The latest stamp of the old connection. That of a rare subtitle may be long ago. */
    private var edge: Long? = null

    /** The new connection hasn't come to anything new yet. */
    var isBehind = false
        private set

    /** What comes from here on is from a new connection. */
    fun join() {
        filled = 0
        strangers = 0
        edge = tracks.values.mapNotNull { it.last }.reduceOrNull { one, two -> if (since(one, two) > 0) one else two }
        isBehind = edge != null
        for (track in tracks.values) {
            track.part.reset()
            track.counter = track.sent
            track.first = null
            track.behind = track.last != null
        }
    }

    /** Adds to [out] what follows on what is there already. False when the new connection has another clock or other tracks. */
    fun feed(bytes: ByteArray, length: Int, out: ByteArrayOutputStream): Boolean {
        var at = 0
        while (at < length) {
            if (filled == 0 && bytes[at] != SYNC) {
                at++
                continue
            }
            val taken = minOf(PACKET - filled, length - at)
            bytes.copyInto(packet, filled, at, at + taken)
            filled += taken
            at += taken
            if (filled == PACKET) {
                filled = 0
                if (!take(out)) return false
            }
        }
        return true
    }

    private fun take(out: ByteArrayOutputStream): Boolean {
        val id = (at(1) and 0x1F shl 8) or at(2)
        val head = if (at(1) and 0x40 != 0) head() else null
        if (head != null) {
            // Some tracks have a clock of their own, and a rare subtitle's last stamp is long ago. One of the two is near.
            if (isBehind && listOfNotNull(edge, tracks[id]?.last).all { abs(since(head.stamp, it)) > ELSEWHERE }) return false
            if (isBehind && id !in tracks && ++strangers > STRANGERS) return false
            begin(tracks.getOrPut(id, ::Track), head, out)
            if (isBehind && tracks.values.any { it.last != null && !it.behind }) isBehind = false
        }
        val track = tracks[id]
        when {
            // Lists of what the channel has, and everything before the first part.
            track == null -> out.write(packet, 0, PACKET)
            !track.behind -> {
                // The numbers of the packets go on too, or players take it for a loss.
                track.counter = at(3) + track.shift and 0x0F
                packet[3] = (at(3) and 0xF0 or track.counter).toByte()
                track.part.write(packet, 0, PACKET)
                // Subtitles are seldom, so a whole one doesn't wait for the next to begin.
                if (track.missing != UNKNOWN) {
                    track.missing -= PACKET - body()
                    if (track.missing <= 0) track.handOver(out)
                }
            }
        }
        return true
    }

    private fun begin(track: Track, head: Head, out: ByteArrayOutputStream) {
        track.video = head.video
        if (!track.behind) {
            if (track.part.size() > 0) track.handOver(out)
            track.stamp = head.stamp
            track.missing = head.length
            return
        }
        val last = track.last ?: head.stamp
        val ahead = since(head.stamp, last)
        val first = track.first ?: head.stamp.also { track.first = it }
        if (ahead <= 0) return
        // After a gap, a picture that builds on missing ones would be broken.
        val follows = ahead <= NEXT || since(first, last) <= 0
        if (!track.video || follows || head.whole || since(head.stamp, first) > PATIENCE) {
            track.behind = false
            track.stamp = head.stamp
            track.missing = head.length
            track.shift = track.counter + 1 - at(3) and 0x0F
        }
    }

    private fun Track.handOver(out: ByteArrayOutputStream) {
        part.writeTo(out)
        part.reset()
        missing = UNKNOWN
        last = stamp
        sent = counter
    }

    /** Where the contents of this packet begin. */
    private fun body(): Int = when {
        at(3) and 0x10 == 0 -> PACKET
        at(3) and 0x20 != 0 -> 5 + at(4)
        else -> 4
    }

    private fun at(index: Int) = packet[index].toInt() and 0xFF

    /** Reads the beginning of a picture or a piece of sound, if this packet holds one. */
    private fun head(): Head? {
        val hasExtra = at(3) and 0x20 != 0
        if (at(3) and 0x10 == 0) return null
        val whole = hasExtra && at(4) > 0 && at(5) and 0x40 != 0
        val body = body()
        if (body + 9 > PACKET || at(body) != 0 || at(body + 1) != 0 || at(body + 2) != 1) return null
        val kind = at(body + 3)
        val video = kind in 0xE0..0xEF
        if (!video && kind != 0xBD && kind !in 0xC0..0xDF && kind != 0xFD) return null
        // Pictures are sent in the order of the second time, if there is one.
        val time = when (at(body + 7) and 0xC0) {
            0x80 -> body + 9
            0xC0 -> body + 14
            else -> return null
        }
        if (time + 5 > PACKET) return null
        fun part(index: Int) = at(time + index).toLong()
        val stamp = (part(0) shr 1 and 7 shl 30) or (part(1) shl 22) or (part(2) shr 1 shl 15) or (part(3) shl 7) or (part(4) shr 1)
        val length = at(body + 4) shl 8 or at(body + 5)
        return Head(video, stamp, whole, if (length == 0) UNKNOWN else length + 6)
    }

    companion object {
        const val PACKET = 188
        const val SYNC: Byte = 0x47
        /** The clock of the stamps, and where it begins again. */
        private const val SECOND = 90_000L
        private const val WRAP = 1L shl 33
        /** Further away than this, it isn't the same clock any more. */
        private const val ELSEWHERE = 20 * SECOND
        /** Pictures this close follow each other, so nothing is missing between them. */
        private const val NEXT = SECOND / 5
        /** Waiting longer for a picture that needs no other one is worse than a broken picture for a moment. */
        private const val PATIENCE = 3 * SECOND
        private const val STRANGERS = 20
        private const val UNKNOWN = Int.MAX_VALUE

        /** How far [stamp] is after [other], on a clock that begins again every 26 hours. */
        private fun since(stamp: Long, other: Long) = (stamp - other + WRAP / 2).mod(WRAP) - WRAP / 2
    }
}
