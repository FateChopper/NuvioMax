package com.nuvio.app.features.player.motion

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.view.Display
import android.hardware.display.DisplayManager
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay
import com.nuvio.app.features.player.upscale.DroppedFrameWatch
import com.nuvio.app.features.player.upscale.LocalUpscaleContent
import com.nuvio.app.features.player.upscale.UpscaleSettings
import com.nuvio.app.features.player.upscale.UpscaleVideo
import com.nuvio.app.features.player.upscale.needsRestFromUpscaling

/** What dropped frames led to. */
internal enum class MotionStep { None, FewerPictures, Off }

/** What the player is built with to fill in pictures: the screen shows [refreshRate] a second, the viewer wants [wanted]. */
internal data class MotionRequest(val refreshRate: Float, val wanted: Int)

/**
 * Decides whether ExoPlayer fills in pictures for one title, up to [wanted] a second. As with upscaling, the player opens the
 * title without effects first, and [request] changing asks for a new one.
 *
 * It steps down by itself: [MotionVideoEffect] measures what the GPU manages, and dropped frames halve the pictures.
 */
internal class ExoMotion(private val refreshRate: Float, private val wanted: Int, private val needsRest: () -> Boolean) {
    var request by mutableStateOf<MotionRequest?>(null)
        private set
    private var gaveUp = false

    /** Of playback; told by the player, read for every frame. */
    @Volatile
    var speed = 1f

    /** What the screen shows now, which the phone's own settings can hold below what was asked for. */
    @Volatile
    var shownRate = refreshRate

    /** How many pictures a second there really are, 0 when none are filled in. */
    @Volatile
    var filled = 0f
        private set

    /** The part of the rate that is still asked for after frames were dropped. */
    @Volatile
    private var share = 1f
    private val droppedFrames = DroppedFrameWatch()

    /** Pictures a second on a screen that shows [screen]. */
    private fun rate(screen: Float) = motionRate(minOf(screen, refreshRate), wanted) * share

    /** Returns true when the player must be rebuilt. */
    fun onVideoSelected(videos: List<UpscaleVideo>): Boolean {
        if (gaveUp || videos.isEmpty()) return false
        val fit = videos.all(::fits)
        // Another version was picked that is too large or HDR.
        if (request != null) return !fit && stop()
        if (!fit || needsRest()) return false
        request = MotionRequest(refreshRate, wanted)
        return true
    }

    private fun fits(video: UpscaleVideo): Boolean =
        !video.hdr && video.width > 0 && video.width.toLong() * video.height <= MostPixels &&
            video.frameRate * LEAST_GAIN <= rate(refreshRate)

    fun effect(): MotionVideoEffect? = request?.let { MotionVideoEffect({ rate(shownRate) }, { speed }, { filled = it }) }

    /** How many pictures a second [video] has once the gaps are filled. */
    fun filled(video: UpscaleVideo): UpscaleVideo {
        val rate = rate(refreshRate)
        // Many files don't say how many pictures they have, and those are filled in as well.
        return if (request == null || video.frameRate * LEAST_GAIN > rate) video else video.copy(frameRate = rate, filledIn = true)
    }

    fun stopIfRestNeeded(): Boolean = needsRest() && stop()

    /** Returns true when the player must be rebuilt without this. */
    fun stop(): Boolean {
        if (request == null) return false
        gaveUp = true
        request = null
        filled = 0f
        return true
    }

    /** Fewer pictures when this device can't keep up, then none. After [MotionStep.Off] the player must be rebuilt. */
    fun onDroppedFrames(count: Int): MotionStep {
        // Faster playback leaves frames out by itself.
        if (request == null || speed != 1f) return MotionStep.None
        if (!droppedFrames.onDropped(count, SystemClock.elapsedRealtime())) return MotionStep.None
        if (rate(shownRate) / 2 < LeastRate) {
            stop()
            return MotionStep.Off
        }
        share /= 2
        return MotionStep.FewerPictures
    }

    private companion object {
        const val MostPixels = 1920L * 1200

        /** Fewer pictures than this are no smoother than a film. */
        const val LeastRate = 29f
    }
}

/** Null when it is off, or [supported] is false, or this isn't the main player. */
@Composable
internal fun rememberExoMotion(sourceKey: Any, supported: Boolean): ExoMotion? {
    val content = LocalUpscaleContent.current
    val context = LocalContext.current.applicationContext
    return remember(sourceKey) {
        val wanted = UpscaleSettings.motionRate
        if (content == null || !supported || wanted <= 0) null
        else ExoMotion(context.refreshRateFor(wanted), wanted, context::needsRestFromUpscaling)
    }
}

/** Keeps the screen at the rate the filled-in film needs. Left alone, it would slow down to that of the film itself. */
@OptIn(UnstableApi::class)
@Composable
internal fun MotionScreenRate(player: ExoPlayer, motion: ExoMotion?) {
    val request = motion?.request ?: return
    val window = LocalContext.current.findActivity()?.window
    val view = LocalView.current
    DisposableEffect(player, request, window) {
        val before = player.videoChangeFrameRateStrategy
        player.videoChangeFrameRateStrategy = C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
        window?.apply { attributes = attributes.apply { preferredRefreshRate = request.refreshRate } }
        onDispose {
            player.videoChangeFrameRateStrategy = before
            if (window?.attributes?.preferredRefreshRate == request.refreshRate) {
                window.attributes = window.attributes.apply { preferredRefreshRate = 0f }
            }
        }
    }
    LaunchedEffect(request, view) {
        while (true) {
            delay(3_000)
            view.display?.refreshRate?.let { motion.shownRate = it }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Of what the screen offers at its present size, the slowest that shows [wanted] pictures a second, or the quickest there is.
 * While a film opens it may well be showing fewer.
 */
private fun Context.refreshRateFor(wanted: Int): Float {
    val display = getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY) ?: return 60f
    val now = display.mode
    val rates = display.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }.map { it.refreshRate }
    return rates.filter { it > wanted - 1 }.minOrNull() ?: rates.maxOrNull() ?: now.refreshRate
}
