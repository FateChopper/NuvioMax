package com.nuvio.app.features.player

import android.app.Application
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.test.core.app.ApplicationProvider
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.shadows.AudioProfileBuilder
import org.robolectric.shadows.ShadowAudioTrack
import org.robolectric.shadows.ShadowSystemClock
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DownmixTest {

    @Test
    fun `no channel of any format gets lost`() {
        for (layout in SpeakerLayout.entries) for (channels in 3..8) for (encoding in ENCODINGS) {
            if (channels <= layout.speakers.size) continue
            for (channel in 0 until channels) {
                val frame = FloatArray(channels).also { it[channel] = 0.5f }
                val out = process(DownmixProcessor({ layout }), channels, frame.repeated(100), encoding)
                val power = out.takeLast(layout.speakers.size).sumOf { (it / 0.5f).toDouble() * it / 0.5f }
                val isSubwoofer = Downmix.speakersOf(channels)!![channel] == Speaker.Subwoofer && layout == SpeakerLayout.Stereo
                val expected = when {
                    isSubwoofer -> 0.5
                    // A surround on one side at -3 dB.
                    layout == SpeakerLayout.Stereo && channel >= 3 -> 0.5
                    else -> 1.0
                }
                assertEquals(expected, power, 0.01, "channel $channel of $channels to $layout")
            }
        }
    }

    @Test
    fun `sides stay on their side and the center in the middle`() {
        val stereo = Downmix.matrix(8, SpeakerLayout.Stereo)!!
        assertEquals(listOf(1f, 0f, 0.707f, 0.5f, 0.707f, 0f, 0.707f, 0f), stereo[0].map { (it * 1000).toInt() / 1000f })
        assertEquals(listOf(0f, 1f, 0.707f, 0.5f, 0f, 0.707f, 0f, 0.707f), stereo[1].map { (it * 1000).toInt() / 1000f })
    }

    @Test
    fun `the loudest moment of every format does not distort`() {
        for (channels in 3..8) {
            val full = process(DownmixProcessor({ SpeakerLayout.Stereo }), channels, FloatArray(channels) { 1f }.repeated(4_800))
            assertTrue(full.maxOf(::abs) <= 0.892f, "$channels channels: ${full.maxOf(::abs)}")
            val quieter = process(DownmixProcessor({ SpeakerLayout.Stereo }, isQuieter = true), channels, FloatArray(channels) { 0.8f }.repeated(100))
            assertEquals(0.8f, quieter.last(), 0.001f)
        }
    }

    @Test
    fun `sound that already fits is left alone`() {
        for ((channels, layout) in listOf(1 to SpeakerLayout.Stereo, 2 to SpeakerLayout.Stereo, 2 to SpeakerLayout.Surround51, 6 to SpeakerLayout.Surround51, 8 to null)) {
            val processor = DownmixProcessor({ layout })
            processor.configure(AudioProcessor.AudioFormat(48_000, channels, C.ENCODING_PCM_16BIT))
            assertTrue(!processor.isActive, "$channels to $layout")
        }
    }

    @Test
    fun `the center follows the viewer's level while it plays`() {
        var centerDb = 0
        val processor = DownmixProcessor({ SpeakerLayout.Stereo }, centerDb = { centerDb })
        val center = floatArrayOf(0f, 0f, 0.2f, 0f, 0f, 0f).repeated(10)
        assertEquals(0.1414f, process(processor, 6, center).last(), 0.001f)
        assertTrue(processor.mixesCenter)
        centerDb = 6
        assertEquals(0.2822f, read(processor, center, C.ENCODING_PCM_FLOAT).last(), 0.001f)
    }

    @Test
    fun `each output gets what it can play`() {
        fun layout(type: Int, reported: Int? = null, isTv: Boolean = false) =
            outputChannels(type, reported, isTv)?.let { SpeakerLayout.forOutput(it) }
        assertEquals(SpeakerLayout.Stereo, layout(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
        assertNull(layout(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, isTv = true))
        assertEquals(SpeakerLayout.Stereo, layout(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, reported = 8))
        assertEquals(SpeakerLayout.Stereo, layout(AudioDeviceInfo.TYPE_HDMI, reported = 2, isTv = true))
        assertEquals(SpeakerLayout.Surround51, layout(AudioDeviceInfo.TYPE_HDMI, reported = 6, isTv = true))
        assertNull(layout(AudioDeviceInfo.TYPE_HDMI, reported = 8, isTv = true))
        assertNull(layout(AudioDeviceInfo.TYPE_HDMI, isTv = true))
    }

    @Test
    fun `a receiver gets the original channels it can play`() {
        val pcm16 = AudioFormat.ENCODING_PCM_16BIT
        val pcm24 = AudioFormat.ENCODING_PCM_24BIT_PACKED
        val stereo = AudioFormat.CHANNEL_OUT_STEREO
        val six = AudioFormat.CHANNEL_OUT_5POINT1
        val eight = AudioFormat.CHANNEL_OUT_7POINT1_SURROUND
        val dolby = AudioFormat.ENCODING_AC3
        for (type in listOf(AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_HDMI_EARC, AudioDeviceInfo.TYPE_DOCK, AudioDeviceInfo.TYPE_USB_DEVICE)) {
            fun mixFor(channels: Int, vararg profiles: Pair<Int, Int>): SpeakerLayout? {
                val device = AudioDeviceInfoBuilder.newBuilder().setType(type)
                    .setProfiles(profiles.map { (format, mask) ->
                        AudioProfileBuilder.newBuilder().setFormat(format).setChannelMasks(intArrayOf(mask))
                            .setChannelIndexMasks(intArrayOf()).setSamplingRates(intArrayOf(48_000)).build()
                    })
                    .build()
                val layout = outputChannels(device.type, device.pcmChannels(), isTv = false)?.let(SpeakerLayout::forOutput)
                return layout?.takeIf { Downmix.matrix(channels, it) != null }
            }
            assertNull(mixFor(8, pcm16 to stereo, pcm16 to eight), "7.1 on 7.1, type $type")
            assertNull(mixFor(8, pcm16 to stereo, pcm24 to eight), "7.1 only in 24 bits, type $type")
            assertNull(mixFor(6, pcm16 to six), "5.1 on 5.1, type $type")
            assertEquals(SpeakerLayout.Surround51, mixFor(8, pcm16 to six), "7.1 on 5.1, type $type")
            assertEquals(SpeakerLayout.Stereo, mixFor(6, pcm16 to stereo, dolby to six), "5.1 on stereo, type $type")
            assertNull(outputChannels(type, reported = null, isTv = false), "an output that says nothing, type $type")
        }
    }

    @Test
    fun `the volume is measured from what is heard after the downmix`() {
        val rate = 48_000
        val seconds = 8
        for (layout in SpeakerLayout.entries) for (channels in 6..8) for (peakDb in listOf(-22, -8)) {
            if (channels <= layout.speakers.size) continue
            // A 1 kHz tone where films have their voices.
            val peak = 10f.pow(peakDb / 20f)
            val film = FloatArray(rate * seconds * channels) {
                if (it % channels == 2) (peak * sin(2 * PI * 1_000 * (it / channels) / rate)).toFloat() else 0f
            }
            val mixed = process(DownmixProcessor({ layout }), channels, film)
            val heard = layout.speakers.size
            val leveler = VolumeNormalizationProcessor(LoudnessLeveler.Pace.VIDEO) { true }
            leveler.configure(AudioProcessor.AudioFormat(rate, heard, C.ENCODING_PCM_FLOAT))
            leveler.flush()
            val last = read(leveler, mixed, C.ENCODING_PCM_FLOAT).takeLast(rate * heard)
            val loudness = 10 * log10(last.sumOf { it.toDouble() * it } / rate)
            assertEquals(LoudnessLeveler.TARGET_LUFS, loudness.toFloat(), 0.5f, "$channels channels at $peakDb dB to $layout")
        }
    }

    @Test
    fun `every format follows every other, and the output may change in the middle`() {
        var output: SpeakerLayout? = SpeakerLayout.Stereo
        var clock = 0L
        val current = OutputLayout()
        val heard = mutableListOf<Pair<Int, Int>>()
        ShadowAudioTrack.addAudioDataListener { _, data, format -> heard += format.channelCount to data.size / 2 / format.channelCount }
        val inner = DefaultAudioSink.Builder(ApplicationProvider.getApplicationContext())
            .setAudioProcessors(arrayOf(DownmixProcessor(current::layout)))
            .build()
        val sink = SpeakerSink(inner, current, now = { clock }) { output }
        sink.play()
        var at = 0L
        fun play(blocks: Int, channels: Int) = repeat(blocks) {
            val buffer = ByteBuffer.allocateDirect(FRAMES * channels * 2).order(ByteOrder.nativeOrder())
            repeat(FRAMES * channels) { buffer.putShort(1_000) }
            buffer.flip()
            val until = System.nanoTime() + 5_000_000_000L
            while (!sink.handleBuffer(buffer, at, 1)) {
                assertTrue(System.nanoTime() < until, "the sink is stuck at $channels channels, block ${at / 21_333}")
                // Robolectric's time stands still, and the sink waits for the old sound to play out by it.
                ShadowSystemClock.advanceBy(10, TimeUnit.MILLISECONDS)
            }
            at += FRAMES * 1_000_000L / 48_000
        }
        val order = (1..8).flatMap { from -> (1..8).flatMap { to -> listOf(from, to) } }
        for (channels in order) {
            sink.configure(pcm(channels), 0, null)
            play(2, channels)
        }
        assertEquals(setOf(1, 2), heard.map { it.first }.toSet())
        assertEquals(order.size * 2 * FRAMES, heard.sumOf { it.second }, "frames")

        heard.clear()
        sink.configure(pcm(8), 0, null)
        play(2, 8)
        for (next in listOf(null, SpeakerLayout.Surround51, SpeakerLayout.Stereo)) {
            output = next
            clock += 2_000_000_000L
            play(2, 8)
        }
        assertEquals(listOf(2, 8, 6, 2), heard.map { it.first }.fold(emptyList<Int>()) { all, one -> if (all.lastOrNull() == one) all else all + one })
        assertEquals(8 * FRAMES, heard.sumOf { it.second })
    }

    private fun pcm(channels: Int) = Format.Builder()
        .setSampleMimeType(MimeTypes.AUDIO_RAW)
        .setPcmEncoding(C.ENCODING_PCM_16BIT)
        .setChannelCount(channels)
        .setSampleRate(48_000)
        .build()

    @Test
    fun `mpv mixes with the same levels`() {
        val names = listOf("FL", "FR", "FC", "LFE", "BL", "BR", "SL", "SR")
        val speakers = listOf(Speaker.Left, Speaker.Right, Speaker.Center, Speaker.Subwoofer, Speaker.BackLeft, Speaker.BackRight, Speaker.SideLeft, Speaker.SideRight)
        for (layout in SpeakerLayout.entries - SpeakerLayout.Dolby51) {
            val matrix = assertNotNull(Downmix.matrix(8, layout))
            val rows = mpvAudioFilters(layout, normalizesVolume = false).substringAfter("|").substringBefore(",").split("|")
            assertEquals(layout.speakers.size, rows.size)
            rows.forEachIndexed { row, text ->
                val levels = text.substringAfter("=").split("+").associate { it.substringAfter("*") to (it.substringBefore("*", "1").toFloat()) }
                val channels = assertNotNull(Downmix.speakersOf(8))
                speakers.forEachIndexed { index, speaker ->
                    assertEquals(matrix[row][channels.indexOf(speaker)], levels[names[index]] ?: 0f, 0.001f, "$layout $text $speaker")
                }
            }
        }
        assertEquals("", mpvAudioFilters(null, normalizesVolume = false))
        assertTrue(mpvAudioFilters(SpeakerLayout.Stereo, normalizesVolume = true).endsWith(",$MPV_VOLUME_NORMALIZATION"))
    }

    private fun FloatArray.repeated(times: Int) = FloatArray(size * times) { this[it % size] }

    private fun process(processor: DownmixProcessor, channels: Int, samples: FloatArray, encoding: Int = C.ENCODING_PCM_FLOAT): FloatArray {
        processor.configure(AudioProcessor.AudioFormat(48_000, channels, encoding))
        processor.flush()
        return read(processor, samples, encoding)
    }

    private fun read(processor: AudioProcessor, samples: FloatArray, encoding: Int): FloatArray {
        val isFloat = encoding == C.ENCODING_PCM_FLOAT
        val input = ByteBuffer.allocateDirect(samples.size * 4).order(ByteOrder.nativeOrder())
        for (sample in samples) if (isFloat) input.putFloat(sample) else input.putShort((sample * 32767).toInt().toShort())
        input.flip()
        processor.queueInput(input)
        val out = processor.output.order(ByteOrder.nativeOrder())
        return FloatArray(out.remaining() / if (isFloat) 4 else 2) { if (isFloat) out.float else out.short / 32768f }
    }

    private companion object {
        const val FRAMES = 1_024
        val ENCODINGS = listOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT)
    }
}
