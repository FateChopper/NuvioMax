package com.nuvio.app.features.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Levels are of a 1 kHz tone on two channels, where the loudness in LUFS equals the peak in decibels. */
class VolumeNormalizationProcessorTest {

    @Test
    fun `a quiet and a loud film come out equally loud`() {
        val quiet = levelOf(process(film(), tone(-26f, 12)), 10)
        val loud = levelOf(process(film(), tone(-8f, 12)), 10)
        assertEquals(LoudnessLeveler.TARGET_LUFS, quiet, 0.5f)
        assertEquals(LoudnessLeveler.TARGET_LUFS, loud, 0.5f)
    }

    @Test
    fun `the measurement matches the standard at every usual sample rate`() {
        // EBU Tech 3341, case 1: a 1 kHz stereo tone at -23 dBFS reads -23 LUFS.
        listOf(22_050, 44_100, 48_000, 96_000).forEach { rate ->
            val out = process(film(rate = rate), tone(-23f, 10, rate), rate)
            assertEquals(LoudnessLeveler.TARGET_LUFS, levelOf(out, 8, rate), 0.2f, "$rate Hz")
        }
    }

    @Test
    fun `quiet talk is raised by 12 dB at most`() {
        assertEquals(-28f, levelOf(process(film(), tone(-40f, 12)), 10), 0.3f)
    }

    @Test
    fun `a sudden loud scene is held back within a second and never clips`() {
        val out = process(film(), tone(-28f, 10) + tone(-3f, 12))
        assertTrue(out.maxOf(::abs) <= 0.892f, "peak ${out.maxOf(::abs)}")
        assertTrue(levelOf(out, 11) < -3f - 8f, "after a second: ${levelOf(out, 11)}")
        assertEquals(-3f - 12f, levelOf(out, 21), 0.1f, "12 dB is the most it takes away")
    }

    @Test
    fun `room noise in a pause is not pumped up`() {
        val out = process(film(), tone(-20f, 8) + tone(-60f, 10))
        assertEquals(-56f, levelOf(out, 17), 0.5f, "the gain of the talk before it stays")
        assertEquals(-60f, levelOf(process(film(), tone(-60f, 5)), 4), 0.1f)
    }

    @Test
    fun `music keeps its quiet and loud parts further apart than a film`() {
        val sound = tone(-14f, 20) + tone(-24f, 4)
        fun apart(processor: VolumeNormalizationProcessor) = process(processor, sound).let { levelOf(it, 19) - levelOf(it, 23) }
        val song = apart(music())
        assertTrue(song > 6f, "song $song")
        assertTrue(song > apart(film()) + 3f, "song $song, film ${apart(film())}")
    }

    @Test
    fun `the next song is measured by itself`() {
        fun nextSong(told: Boolean): Float {
            val processor = music()
            process(processor, tone(-8f, 30))
            if (told) processor.onNextItem()
            return levelOf(process(processor, tone(-20f, 14)), 13)
        }
        assertEquals(LoudnessLeveler.TARGET_LUFS, nextSong(told = true), 0.5f)
        assertTrue(nextSong(told = false) < -17f)
    }

    @Test
    fun `off copies the sound, and the switch works while it plays`() {
        var on = false
        val processor = film { on }
        assertTrue(processor.isActive)
        val sound = tone(-26f, 6)
        assertContentEquals(sound, process(processor, sound))
        on = true
        assertEquals(LoudnessLeveler.TARGET_LUFS, levelOf(process(processor, sound), 5), 0.5f)
        on = false
        assertContentEquals(sound, process(processor, sound))
    }

    @Test
    fun `a jump within the film keeps the level`() {
        val processor = film()
        process(processor, tone(-26f, 8))
        processor.flush()
        assertEquals(LoudnessLeveler.TARGET_LUFS, levelOf(process(processor, tone(-26f, 1)), 0), 0.5f)
    }

    @Test
    fun `16-bit surround works, and the subwoofer does not count`() {
        val processor = VolumeNormalizationProcessor(LoudnessLeveler.Pace.VIDEO) { true }
        processor.configure(AudioFormat(RATE, 6, C.ENCODING_PCM_16BIT))
        processor.flush()
        val front = tone(-26f, 10)
        val input = ByteBuffer.allocateDirect(front.size / 2 * 12).order(ByteOrder.nativeOrder())
        for (at in front.indices step 2) {
            val sample = (front[at] * 32767).toInt().toShort()
            // Front left and right, center, a loud subwoofer, and two silent ones behind.
            listOf(sample, sample, 0, (sample * 5).toShort(), 0, 0).forEach(input::putShort)
        }
        input.flip()
        processor.queueInput(input)
        val output = processor.output.order(ByteOrder.nativeOrder()).asShortBuffer()
        val left = FloatArray(output.remaining() / 6) { output.get(it * 6) / 32768f }
        assertEquals(LoudnessLeveler.TARGET_LUFS, 20 * log10(left.takeLast(RATE).maxOf(::abs)), 0.5f)
    }

    @Test
    fun `encoded sound for a receiver is left alone`() {
        val processor = VolumeNormalizationProcessor(LoudnessLeveler.Pace.VIDEO) { true }
        processor.configure(AudioFormat(RATE, 2, C.ENCODING_AC3))
        processor.flush()
        assertFalse(processor.isActive)
    }

    private fun film(rate: Int = RATE, isOn: () -> Boolean = { true }) = processor(LoudnessLeveler.Pace.VIDEO, rate, isOn)

    private fun music() = processor(LoudnessLeveler.Pace.MUSIC, RATE) { true }

    private fun processor(pace: LoudnessLeveler.Pace, rate: Int, isOn: () -> Boolean) =
        VolumeNormalizationProcessor(pace, isOn).apply {
            configure(AudioFormat(rate, 2, C.ENCODING_PCM_FLOAT))
            flush()
        }

    private fun tone(peakDb: Float, seconds: Int, rate: Int = RATE): FloatArray {
        val peak = 10f.pow(peakDb / 20)
        return FloatArray(seconds * rate * 2) { (peak * sin(2 * PI * 1000 * (it / 2) / rate)).toFloat() }
    }

    private fun process(processor: VolumeNormalizationProcessor, sound: FloatArray, rate: Int = RATE): FloatArray {
        val out = FloatArray(sound.size)
        var done = 0
        // Buffers as short as a decoder's.
        for (start in sound.indices step rate / 50 * 2) {
            val size = minOf(rate / 50 * 2, sound.size - start)
            val input = ByteBuffer.allocateDirect(size * 4).order(ByteOrder.nativeOrder())
            input.asFloatBuffer().put(sound, start, size)
            processor.queueInput(input)
            processor.output.order(ByteOrder.nativeOrder()).asFloatBuffer().run { get(out, done, remaining()) }
            done += size
        }
        assertEquals(sound.size, done)
        return out
    }

    /** The level during one second of [sound], as the peak of a tone. */
    private fun levelOf(sound: FloatArray, second: Int, rate: Int = RATE): Float {
        val part = sound.copyOfRange(second * rate * 2, (second + 1) * rate * 2)
        return 20 * log10(sqrt(part.sumOf { it.toDouble() * it } / part.size * 2)).toFloat()
    }

    private companion object {
        const val RATE = 48_000
    }
}
