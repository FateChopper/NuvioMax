package com.nuvio.app.features.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HlsParameterSetInitDataSourceTest {
    /** Gives [bytes] a few at a time and counts how many were taken. */
    private class Served(private val bytes: ByteArray) : BaseDataSource(true) {
        var taken = 0
        private var from: Uri? = null

        override fun open(dataSpec: DataSpec): Long {
            from = dataSpec.uri
            return bytes.size.toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (taken == bytes.size) return C.RESULT_END_OF_INPUT
            val count = minOf(length, 7, bytes.size - taken)
            bytes.copyInto(buffer, offset, taken, taken + count)
            taken += count
            return count
        }

        override fun getUri() = from
        override fun close() = Unit
    }

    private val address = DataSpec(Uri.parse("https://a.test/list.m3u8"))

    private fun DataSource.rest(): ByteArray {
        val all = mutableListOf<Byte>()
        val buffer = ByteArray(50)
        while (true) {
            val count = read(buffer, 0, buffer.size)
            if (count == C.RESULT_END_OF_INPUT) return all.toByteArray()
            all += buffer.take(count)
        }
    }

    @Test
    fun aVideoBehindAPlaylistAddressIsNotReadIntoMemory() {
        val film = ByteArray(5_000) { (it * 31).toByte() }
        val served = Served(film)
        val source = HlsParameterSetInitDataSource(served) { error("nothing else is asked for") }
        assertEquals(film.size.toLong(), source.open(address))
        assertTrue(served.taken <= 64, "read ${served.taken} bytes before anyone asked")
        assertContentEquals(film, source.rest())
    }

    @Test
    fun aPlaylistArrivesWhole() {
        val list = "\uFEFF#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXT-X-ENDLIST\n".toByteArray()
        val source = HlsParameterSetInitDataSource(Served(list)) { error("it has no pieces") }
        assertEquals(list.size.toLong(), source.open(address))
        assertContentEquals(list, source.rest())
    }

    @Test
    fun anAnswerShorterThanAHeaderIsPassedOn() {
        val source = HlsParameterSetInitDataSource(Served("no".toByteArray())) { error("nothing else is asked for") }
        source.open(address)
        assertContentEquals("no".toByteArray(), source.rest())
    }
}
