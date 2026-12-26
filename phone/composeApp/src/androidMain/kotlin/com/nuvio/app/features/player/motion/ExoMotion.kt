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

/** What the player is built with to fill in pictures. */
internal data class MotionRequest(val refreshRate: Float, val mostPerFrame: Int)

/**
 * Decides whether ExoPlayer fills in pictures for one title. As with upscaling, the player opens the title without effects
 * first, and [request] changing asks for a new one.
 */
internal class ExoMotion(private val refreshRate: Float, private val needsRest: () -> Boolean) {
    var request by mutableStateOf<MotionRequest?>(null)
        private set
    private var gaveUp = false
    private var frameRate = 0f

    /** Of playback; told by the player, read for every frame. */
    @Volatile
    var speed = 1f

    /** What the screen shows now, which the phone's own settings can hold below what was asked for. */
    @Volatile
    var shownRate = refreshRate
    private val droppedFrames = DroppedFrameWatch()

    /** Returns true when the player must be rebuilt. */
    fun onVideoSelected(videos: List<UpscaleVideo>): Boolean {
        if (gaveUp || videos.isEmpty()) return false
        val fit = videos.all(::fits)
        // Another version was picked that is too large or HDR.
        if (request != null) return !fit && stop()
        if (!fit || needsRest()) return false
        frameRate = videos.maxOf { it.frameRate }
        request = MotionRequest(refreshRate, MostPerFrame)
        return true
    }

    private fun fits(video: UpscaleVideo): Boolean =
        !video.hdr && video.width > 0 && video.width.toLong() * video.height <= MostPixels &&
            (video.frameRate <= 0f || video.frameRate * 2 <= refreshRate + 1)

    fun effect(): MotionVideoEffect? = request?.let { MotionVideoEffect({ minOf(it.refreshRate, shownRate) }, it.mostPerFrame) { speed } }

    /** How many pictures a second [video] has once the gaps are filled. */
    fun filled(video: UpscaleVideo): UpscaleVideo {
        val most = request?.mostPerFrame ?: return video
        if (video.frameRate <= 0f) return video
        val frameUs = (1_000_000 / video.frameRate).toLong()
        return video.copy(frameRate = video.frameRate * motionPicturesPerFrame(frameUs, refreshRate, most))
    }

    fun stopIfRestNeeded(): Boolean = needsRest() && stop()

    /** Returns true when the player must be rebuilt without this. */
    fun stop(): Boolean {
        if (request == null) return false
        gaveUp = true
        request = null
        return true
    }

    /** Fewer pictures when this device can't keep up, then none. Returns true when the player must be rebuilt. */
    fun onDroppedFrames(count: Int): Boolean {
        val current = request ?: return false
        // Faster playback leaves frames out by itself.
        if (speed != 1f) return false
        if (!droppedFrames.onDropped(count, SystemClock.elapsedRealtime())) return false
        val now = if (frameRate > 0f) motionPicturesPerFrame((1_000_000 / frameRate).toLong(), refreshRate, current.mostPerFrame) else current.mostPerFrame
        if (now <= 2) return stop()
        request = current.copy(mostPerFrame = 2)
        return true
    }

    private companion object {
        const val MostPerFrame = 5
        const val MostPixels = 1920L * 1200
    }
}

/** Null when it is off, or [supported] is false, or this isn't the main player. */
@Composable
internal fun rememberExoMotion(sourceKey: Any, supported: Boolean): ExoMotion? {
    val content = LocalUpscaleContent.current
    val context = LocalContext.current.applicationContext
    return remember(sourceKey) {
        if (content == null || !supported || !UpscaleSettings.smoothMotion) null
        else ExoMotion(context.fastestRefreshRate(), context::needsRestFromUpscaling)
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

/** Of the screen at its present size; while a film opens it may well be showing fewer. */
private fun Context.fastestRefreshRate(): Float {
    val display = getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY) ?: return 60f
    val now = display.mode
    return display.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
        .maxOfOrNull { it.refreshRate } ?: now.refreshRate
}
