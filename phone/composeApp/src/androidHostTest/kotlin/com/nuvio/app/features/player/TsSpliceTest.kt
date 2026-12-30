package com.nuvio.app.features.player

import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TsSpliceTest {
    private fun joined(old: ByteArray, new: ByteArray): ByteArray? {
        val splice = TsSplice()
        val out = ByteArrayOutputStream()
        for (piece in old.pieces(1000)) if (!splice.feed(piece, piece.size, out)) return null
        splice.join()
        for (piece in new.pieces(777)) if (!splice.feed(piece, piece.size, out)) return null
        return out.toByteArray()
    }

    @Test
    fun leavesOutWhatWasThereAndMissesNothing() {
        // The clock begins again in the middle.
        for (clock in listOf(0L, (1L shl 33) - 180_000)) {
            val old = TsChannel.part(0, 100, clock)
            // It breaks off in the middle of a packet.
            val out = joined(old.copyOf(old.size - 250), TsChannel.part(40, 160, clock))!!
            val all = (0..158).toList()
            assertEquals(all, TsChannel.seen(out, TsChannel.VIDEO))
            assertEquals(all, TsChannel.seen(out, TsChannel.SOUND))
        }
    }

    @Test
    fun afterAGapItGoesOnWithAWholePicture() {
        val out = joined(TsChannel.part(0, 50), TsChannel.part(110, 160))!!
        val pictures = TsChannel.seen(out, TsChannel.VIDEO)
        assertEquals(listOf(48, 125, 158), listOf(pictures[48], pictures[49], pictures.last()))
        assertEquals(110, TsChannel.seen(out, TsChannel.SOUND)[49])
    }

    @Test
    fun aWholeSubtitleDoesNotWaitForTheNext() {
        val (splice, out) = TsSplice() to ByteArrayOutputStream()
        // One packet with 14 bytes of extras holds 170 bytes, 6 of them before what the length counts.
        val subtitle = TsChannel.packet(0x102, Triple(0xBD, 3_600L, false), 0, 7, length = 170 - 6 + 10)
        splice.feed(subtitle, subtitle.size, out)
        assertEquals(listOf(7), TsChannel.seen(out.toByteArray(), 0x102))
        val unfinished = TsChannel.packet(0x102, Triple(0xBD, 7_200L, false), 1, 8, length = 300)
        splice.feed(unfinished, unfinished.size, out)
        assertEquals(listOf(7), TsChannel.seen(out.toByteArray(), 0x102))
    }

    @Test
    fun aRareSubtitleIsNotTakenForAnotherClock() {
        fun subtitle(step: Int, counter: Int) = TsChannel.packet(0x102, Triple(0xBD, step * 3_600L, false), counter, step and 0x7F, length = 170 - 6 + 10)
        // The next one comes a minute later, right after the line broke.
        val old = TsChannel.part(0, 5) + subtitle(5, 0) + TsChannel.part(5, 1500)
        val out = joined(old, TsChannel.part(1450, 1505) + subtitle(1505, 9) + TsChannel.part(1505, 1510))!!
        assertEquals(listOf(5, 1505 and 0x7F), TsChannel.seen(out, 0x102))
        assertEquals(1509, TsChannel.seen(out, TsChannel.SOUND).size)
    }

    @Test
    fun aTrackWithItsOwnClockDoesNotBreakTheJoin() {
        fun data(step: Int, counter: Int) = TsChannel.packet(0x102, Triple(0xBD, 90_000_000L + step * 3_600L, false), counter, step and 0x7F, length = 170 - 6 + 10)
        val old = TsChannel.part(0, 50) + data(50, 0) + TsChannel.part(50, 100)
        val out = joined(old, TsChannel.part(60, 90) + data(90, 5) + TsChannel.part(90, 150))!!
        assertEquals((0..148).toList(), TsChannel.seen(out, TsChannel.SOUND))
    }

    @Test
    fun noticesAnotherClock() {
        assertNull(joined(TsChannel.part(0, 50), TsChannel.part(0, 50, 90_000_000)))
    }
}

internal fun ByteArray.pieces(size: Int): List<ByteArray> = (indices step size).map { copyOfRange(it, minOf(it + size, this.size)) }

/** A channel made up for tests: 25 pictures a second of two packets, and sound of one. Every 25th picture needs no other. */
internal object TsChannel {
    const val VIDEO = 0x100
    const val SOUND = 0x101

    fun part(from: Int, to: Int, clock: Long = 0): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(packet(0, null, 0, 0xFF))
        for (step in from until to) {
            val stamp = (clock + step * 3_600L).mod(1L shl 33)
            out.write(packet(VIDEO, Triple(0xE0, stamp, step % 25 == 0), step * 2, step))
            out.write(packet(VIDEO, null, step * 2 + 1, step))
            out.write(packet(SOUND, Triple(0xC0, stamp, false), step, step))
        }
        return out.toByteArray()
    }

    fun packet(id: Int, begins: Triple<Int, Long, Boolean>?, counter: Int, mark: Int, length: Int = 0): ByteArray {
        val packet = ByteArray(TsSplice.PACKET) { mark.toByte() }
        var head = listOf(0x47, id shr 8 or (if (begins != null) 0x40 else 0), id, 0x10 or (counter and 0x0F) or (if (begins != null) 0x20 else 0))
        begins?.let { (kind, stamp, whole) ->
            head = head + listOf(1, if (whole) 0x40 else 0, 0, 0, 1, kind, length shr 8, length, 0x80, 0x80, 5) +
                listOf(0x21L or (stamp shr 30 and 7 shl 1), stamp shr 22, stamp shr 14 or 1, stamp shr 7, stamp shl 1 or 1).map(Long::toInt)
        }
        head.forEachIndexed { at, byte -> packet[at] = byte.toByte() }
        return packet
    }

    /** The marks of the pictures or the sound, checking that the packets are numbered without a gap. */
    fun seen(bytes: ByteArray, id: Int): List<Int> {
        val of = bytes.pieces(TsSplice.PACKET).filter { it.size == TsSplice.PACKET && (it[1].toInt() and 0x1F shl 8 or (it[2].toInt() and 0xFF)) == id }
        assertTrue(of.zipWithNext().all { (one, two) -> one[3] + 1 and 0x0F == two[3].toInt() and 0x0F })
        return of.filter { it[1].toInt() and 0x40 != 0 }.map { it[187].toInt() and 0xFF }
    }
}
