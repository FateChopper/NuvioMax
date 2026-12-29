package com.nuvio.app.features.player

import android.app.Application
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.ParsableBitArray
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.extractor.Ac3Util
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DolbySinkTest {
    private val formats = mutableListOf<Format>()
    private val frames = mutableListOf<Pair<Long, ByteArray>>()
    private var asked = 0

    /** Refuses every third buffer once, as a full sink does. */
    private val sink = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(AudioSink::class.java)) { _, method, arguments ->
        when (method.name) {
            "configure" -> formats += arguments[0] as Format
            "handleBuffer" -> if (++asked % 3 == 0) return@newProxyInstance false else {
                val buffer = arguments[0] as ByteBuffer
                // As the real sink insists.
                assertEquals(ByteOrder.LITTLE_ENDIAN, buffer.order())
                frames += (arguments[1] as Long) to ByteArray(buffer.remaining()).also(buffer::get)
            }
        }
        when (method.returnType) {
            Boolean::class.java -> true
            Long::class.java -> 0L
            Int::class.java -> 0
            else -> null
        }
    } as AudioSink

    private fun DolbySink.play(channels: Int, buffers: Int, from: Int = 0) {
        val samples = 1024
        for (number in from until from + buffers) {
            val buffer = ByteBuffer.allocateDirect(samples * channels * 2).order(ByteOrder.nativeOrder())
            for (sample in 0 until samples) for (channel in 0 until channels) {
                buffer.putShort((8000 * sin(2 * PI * 300 * (channel + 1) * (number * samples + sample) / 48_000)).toInt().toShort())
            }
            buffer.flip()
            while (!handleBuffer(buffer, number * samples * 1_000_000L / 48_000, 1)) Unit
        }
    }

    private fun pcm(channels: Int) = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setSampleRate(48_000)
        .setChannelCount(channels).setPcmEncoding(C.ENCODING_PCM_16BIT).build()

    @Test
    fun `surround is packed into frames that follow each other`() {
        for (channels in listOf(3, 6, 8)) {
            formats.clear()
            frames.clear()
            val dolby = DolbySink(sink, { SpeakerLayout.Dolby51 }, listOf(DownmixProcessor({ SpeakerLayout.Surround51 })))
            dolby.configure(pcm(channels), 0, null)
            dolby.play(channels, buffers = 60)
            assertEquals(listOf(MimeTypes.AUDIO_AC3), formats.map { it.sampleMimeType })
            assertEquals(40, frames.size)
            for ((time, frame) in frames) {
                val info = Ac3Util.parseAc3SyncframeInfo(ParsableBitArray(frame))
                assertEquals(listOf(6, 48_000, 2560, 1536), listOf(info.channelCount, info.sampleRate, info.frameSize, info.sampleCount))
                assertEquals(2560, frame.size)
                val expected = frames[0].first + frames.indexOfFirst { it.first == time } * 32_000L
                assertTrue(abs(time - expected) <= 2, "$time instead of $expected")
            }
        }
    }

    @Test
    fun `another speed plays without packing and normal speed packs again`() {
        val dolby = DolbySink(sink, { SpeakerLayout.Dolby51 }, emptyList())
        dolby.configure(pcm(6), 0, null)
        dolby.play(6, buffers = 6)
        dolby.setPlaybackParameters(PlaybackParameters(1.5f))
        dolby.play(6, buffers = 6, from = 6)
        dolby.setPlaybackParameters(PlaybackParameters.DEFAULT)
        dolby.play(6, buffers = 6, from = 12)
        assertEquals(listOf(MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_RAW, MimeTypes.AUDIO_AC3), formats.map { it.sampleMimeType })
    }

    @Test
    fun `other outputs and other sound are left alone`() {
        val stereo = DolbySink(sink, { SpeakerLayout.Stereo }, emptyList())
        stereo.configure(pcm(6), 0, null)
        stereo.play(6, buffers = 1)
        DolbySink(sink, { SpeakerLayout.Dolby51 }, emptyList()).configure(pcm(2), 0, null)
        assertEquals(listOf(6, 2), formats.map { it.channelCount })
        assertContentEquals(listOf(1024 * 6 * 2), frames.map { it.second.size })
    }
}
