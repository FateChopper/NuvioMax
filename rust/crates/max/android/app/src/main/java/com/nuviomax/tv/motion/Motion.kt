package com.nuviomax.tv.motion

import android.os.SystemClock
import android.view.Display
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import com.nuviomax.tv.sameSize
import com.nuviomax.tv.upscale.DroppedFrameWatch
import com.nuviomax.tv.upscale.UpscaleVideo
import com.nuviomax.tv.upscale.selectedVideos
import java.io.File

/**
 * Decides whether pictures are filled in for one title, up to [wanted] a second. As with `Upscaler`, a player without
 * effects opens the title first, and the functions that return true ask for a new player.
 *
 * With [model], the file of the AI model, that finds how things move. It steps down by itself: `MotionVideoEffect` measures
 * what the GPU manages, and dropped frames first cost the AI model, and then half of the pictures.
 */
@OptIn(UnstableApi::class)
internal class Motion(@Volatile var wanted: Int, @Volatile private var model: File?, private val needsRest: () -> Boolean) {
    /** What the TV shows a second now. */
    @Volatile
    var screen = 60f

    /** What it will show in the [mode] for this. */
    private var fastest = 60f

    /** The TV's sides in pixels. */
    private var long = 0
    private var short = 0

    @Volatile
    var speed = 1f

    /** How many pictures a second there really are, 0 when none are filled in. */
    @Volatile
    var filled = 0f
        private set

    /** Whether the AI model finds how things move. */
    @Volatile
    var thinks = false
        private set

    /** Why this film is left as it is, if it is. */
    var whyNot: String? = null
        private set

    /** The part of the rate that is still asked for after frames were dropped. */
    @Volatile
    private var share = 1f
    private var gaveUp = false
    private val droppedFrames = DroppedFrameWatch()

    /** Whether the film is HDR, which it stays. */
    var hdr = false
        private set

    /** True when a new player should start with [effects]. */
    var on = false
        private set

    private val rate get() = motionRate(screen, wanted) * share

    fun onTracks(tracks: Tracks, display: Display): Boolean {
        fastest = mode(display).refreshRate
        long = display.mode.run { maxOf(physicalWidth, physicalHeight) }
        short = display.mode.run { minOf(physicalWidth, physicalHeight) }
        val videos = tracks.selectedVideos()
        if (gaveUp || videos.isEmpty()) return false
        whyNot = videos.firstNotNullOfOrNull(::whyNot)
        val fits = whyNot == null
        val nowHdr = videos.any { it.hdr }
        val changed = nowHdr != hdr
        hdr = nowHdr
        // Another version was picked, which is too large or has other colours.
        if (on) return if (fits) changed else giveUp()
        on = fits && !needsRest()
        return on
    }

    private fun whyNot(video: UpscaleVideo): String? = when {
        video.hdr && !video.keepsHdr -> "Not available for this kind of HDR on this TV"
        motionSize(video.width, video.height, long, short) == null -> "Not available in 4K on this TV"
        filled(video.frameRate) <= video.frameRate -> "The film has as many pictures already"
        else -> null
    }

    fun effects(): List<Effect> =
        if (on) listOf(MotionShrink(long, short), MotionVideoEffect({ rate }, { speed }, { filled = it }, { model }, { thinks = it }))
        else emptyList()

    /** What the upscaler has to keep up with. */
    fun filled(film: Float): Float = (motionRate(fastest, wanted) * share).takeIf { !gaveUp && it >= film * LEAST_GAIN } ?: film

    /** Of the TV's modes with the same size, the slowest that shows them all, or the quickest there is. */
    fun mode(display: Display): Display.Mode {
        val same = display.sameSize()
        return same.filter { it.refreshRate > wanted - 1 }.minByOrNull { it.refreshRate } ?: same.maxByOrNull { it.refreshRate } ?: display.mode
    }

    /** Call now and then. */
    fun onTick(): Boolean = on && needsRest() && giveUp()

    /** Call when the player fails, because the title may still play without this. */
    fun giveUp(): Boolean {
        gaveUp = true
        filled = 0f
        return on.also { on = false }
    }

    /** The built-in search in place of the AI model, then fewer pictures, then none, then a player without this. */
    fun onDroppedFrames(count: Int): Boolean {
        // Faster playback leaves frames out by itself.
        if (!on || speed != 1f || !droppedFrames.onDropped(count, SystemClock.elapsedRealtime())) return false
        if (thinks) {
            model = null
            return false
        }
        if (filled <= 0f) return giveUp()
        share = if (rate / 2 >= LEAST_RATE) share / 2 else 0f
        return false
    }

    private companion object {
        /** Fewer pictures than this are no smoother than a film. */
        const val LEAST_RATE = 29f
    }
}
