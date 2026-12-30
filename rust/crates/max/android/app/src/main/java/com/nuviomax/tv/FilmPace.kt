package com.nuviomax.tv

import android.app.Activity
import android.view.Display
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererConfiguration
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import kotlin.math.abs
import kotlin.math.roundToInt

/** The TV's modes with the size it has now. Another size would change how sharp everything is. */
internal fun Display.sameSize(): List<Display.Mode> =
    supportedModes.filter { it.physicalWidth == mode.physicalWidth && it.physicalHeight == mode.physicalHeight }

/** Keeps the mode that the page before this one had, because a TV turns black for a moment when it changes. */
internal fun Activity.keepMode() {
    @Suppress("DEPRECATION")
    ask(windowManager.defaultDisplay.mode)
}

/** Asks the TV for this mode while the page is in front. */
internal fun Activity.ask(mode: Display.Mode) {
    if (window.attributes.preferredDisplayModeId == mode.modeId) return
    window.attributes = window.attributes.apply { preferredDisplayModeId = mode.modeId }
}

/** Whether a screen with this rate shows each picture of the [film] equally long. */
internal fun Display.Mode.suits(film: Float): Boolean = refreshRate / film > 0.99f && misses(film) < 0.002f

/** Whether it does so all the time. 24 shows every thousandth picture of 23.976 twice. */
internal fun Display.Mode.isExactFor(film: Float): Boolean = misses(film) < 0.0005f

private fun Display.Mode.misses(film: Float): Float = (refreshRate / film).let { abs(it - it.roundToInt()) / it }

/** Finds how many pictures a second a film has from their times. MKV files, which most films are, don't say it themselves. */
internal class PaceFinder(private val found: (Float) -> Unit) {
    private val times = ArrayList<Long>(ENOUGH)
    private var over = false

    /** The next picture's time in microseconds. They come in the order in which they are stored. */
    fun add(time: Long) {
        if (over) return
        times += time
        if (times.size < ENOUGH) return
        over = true
        pace(times)?.let(found)
    }

    companion object {
        private const val ENOUGH = 24

        /** The slower one of 23.976 and 24 comes first, because it is much more common and too near to tell apart. */
        private val KNOWN = floatArrayOf(23.976f, 25f, 29.97f, 50f, 59.94f)

        /** Null where the pictures don't follow each other evenly. */
        fun pace(times: List<Long>): Float? {
            // The last ones can still wait for some that are stored behind them.
            val shown = times.sorted().dropLast(ENOUGH / 3)
            val steps = shown.zipWithNext { one, next -> next - one }.sorted()
            val usual = steps.getOrNull(steps.size / 2)?.takeIf { it > 0 } ?: return null
            if (steps.any { abs(it - usual) > 1500 }) return null
            val pace = 1_000_000f * steps.size / steps.sum()
            return KNOWN.minBy { abs(it - pace) }.takeIf { abs(it - pace) < 0.012f * it }
        }
    }
}

/** Shows the video as [renderer] does, and tells [found] how many pictures a second it has. */
@OptIn(UnstableApi::class)
internal class PacedRenderer(renderer: Renderer, private val found: (Float) -> Unit) : ForwardingRenderer(renderer) {
    override fun enable(
        configuration: RendererConfiguration,
        formats: Array<out Format>,
        stream: SampleStream,
        positionUs: Long,
        joining: Boolean,
        mayRenderStartOfStream: Boolean,
        startPositionUs: Long,
        offsetUs: Long,
        mediaPeriodId: MediaSource.MediaPeriodId,
    ) = super.enable(configuration, formats, watched(formats, stream), positionUs, joining, mayRenderStartOfStream, startPositionUs, offsetUs, mediaPeriodId)

    override fun replaceStream(formats: Array<out Format>, stream: SampleStream, startPositionUs: Long, offsetUs: Long, mediaPeriodId: MediaSource.MediaPeriodId) =
        super.replaceStream(formats, watched(formats, stream), startPositionUs, offsetUs, mediaPeriodId)

    private fun watched(formats: Array<out Format>, stream: SampleStream): SampleStream {
        if (formats.any { it.frameRate > 0 }) return stream
        return WatchedStream(stream, PaceFinder(found))
    }

    /** The player knows which film a renderer reads by the stream that it gave it. */
    override fun getStream(): SampleStream? = super.getStream().let { if (it is WatchedStream) it.own else it }
}

@OptIn(UnstableApi::class)
private class WatchedStream(val own: SampleStream, private val finder: PaceFinder) : SampleStream by own {
    override fun readData(holder: FormatHolder, buffer: DecoderInputBuffer, flags: Int): Int {
        val result = own.readData(holder, buffer, flags)
        val taken = result == C.RESULT_BUFFER_READ && flags and SampleStream.FLAG_PEEK == 0
        if (taken && !buffer.isEndOfStream) finder.add(buffer.timeUs)
        return result
    }

    // Kotlin leaves functions with a body of their own to the interface.
    override fun getFlags() = own.flags
}
