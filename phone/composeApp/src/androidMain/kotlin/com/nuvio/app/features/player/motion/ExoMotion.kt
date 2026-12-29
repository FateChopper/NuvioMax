package com.nuvio.app.features.player.motion

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.Surface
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
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import com.nuvio.app.features.player.upscale.DroppedFrameWatch
import com.nuvio.app.features.player.upscale.MotionState
import com.nuvio.app.features.player.upscale.LocalUpscaleContent
import com.nuvio.app.features.player.upscale.UpscaleSettings
import com.nuvio.app.features.player.upscale.UpscaleVideo
import com.nuvio.app.features.player.upscale.needsRestFromUpscaling

/** What dropped frames led to. */
internal enum class MotionStep { None, FewerPictures, Off }

/**
 * What the player is built with to fill in pictures: the screen shows [refreshRate] a second, the viewer
 * wants [wanted]. An [hdr] film stays one.
 */
internal data class MotionRequest(val refreshRate: Float, val wanted: Int, val hdr: Boolean = false)

/** The screen's sides in pixels. */
internal data class MotionScreen(val long: Int, val short: Int)

/**
 * Decides whether ExoPlayer fills in pictures for one title, up to [wanted] a second. As with upscaling, the player opens the
 * title without effects first, and [request] changing asks for a new one.
 *
 * With [model], the file of the AI model, that finds how things move. It steps down by itself: [MotionVideoEffect] measures
 * what the GPU manages, and dropped frames first cost the AI model, and then half of the pictures.
 */
@OptIn(UnstableApi::class)
internal class ExoMotion(
    private val refreshRate: Float,
    private val wanted: Int,
    private val screen: MotionScreen,
    @Volatile private var model: File? = null,
    private val needsRest: () -> Boolean,
) {
    var request by mutableStateOf<MotionRequest?>(null)
        private set
    private var gaveUp = false

    /** What the first video that was looked at is not made for. */
    private var whyNot: MotionState? = null

    /** Whether the AI model finds how things move. */
    @Volatile
    private var thinks = false

    /** For the viewer. Null as long as nothing is decided. */
    val state: MotionState?
        get() = when {
            request == null -> if (gaveUp && whyNot == null) MotionState.TooSlow else whyNot
            measured && filled <= 0f -> MotionState.TooSlow
            filled <= 0f -> null
            else -> MotionState.Filled(filled.roundToInt(), byAi = thinks)
        }

    /** Set once the GPU has shown what it manages. */
    @Volatile
    private var measured = false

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
        whyNot = videos.firstNotNullOfOrNull(::whyNot)
        val fit = whyNot == null
        val wantedNow = MotionRequest(refreshRate, wanted, hdr = videos.any { it.hdr })
        request?.let { before ->
            // Another version was picked that is too large.
            if (!fit) return stop()
            if (before == wantedNow) return false
            request = wantedNow
            return true
        }
        if (!fit) return false
        if (needsRest()) {
            whyNot = MotionState.Resting
            return false
        }
        request = wantedNow
        return true
    }

    private fun whyNot(video: UpscaleVideo): MotionState? = when {
        video.hdr && !video.keepsHdr -> MotionState.Hdr
        motionSize(video.width, video.height, screen.long, screen.short) == null -> MotionState.TooLarge
        video.frameRate * LEAST_GAIN > rate(refreshRate) -> MotionState.Enough
        else -> null
    }

    fun effects(): List<Effect> {
        if (request == null) return emptyList()
        val fill = MotionVideoEffect(
            rate = { rate(shownRate) },
            speed = { speed },
            onFilled = {
                filled = it
                measured = true
            },
            model = { model },
            onModel = { thinks = it },
        )
        return listOf(MotionShrink(screen.long, screen.short), fill)
    }

    /** How many pictures a second [video] has once the gaps are filled. */
    fun filled(video: UpscaleVideo): UpscaleVideo {
        val rate = rate(refreshRate)
        // Many files don't say how many pictures they have, and those are filled in as well.
        return if (request == null || video.frameRate * LEAST_GAIN > rate) video else video.copy(frameRate = rate, filledIn = true)
    }

    fun stopIfRestNeeded(): Boolean {
        if (!needsRest() || !stop()) return false
        whyNot = MotionState.Resting
        return true
    }

    /** Returns true when the player must be rebuilt without this. */
    fun stop(): Boolean {
        if (request == null) return false
        gaveUp = true
        request = null
        filled = 0f
        return true
    }

    /** Without the AI model when this device can't keep up, then fewer pictures, then none. After [MotionStep.Off] the player must be rebuilt. */
    fun onDroppedFrames(count: Int): MotionStep {
        // Faster playback leaves frames out by itself.
        if (request == null || speed != 1f) return MotionStep.None
        if (!droppedFrames.onDropped(count, SystemClock.elapsedRealtime())) return MotionStep.None
        if (thinks) {
            model = null
            return MotionStep.FewerPictures
        }
        if (rate(shownRate) / 2 < LeastRate) {
            stop()
            return MotionStep.Off
        }
        share /= 2
        return MotionStep.FewerPictures
    }

    private companion object {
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
        else {
            val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
            val model = if (UpscaleSettings.motionAi) MotionModel.file(context).also { if (it == null) MotionModel.load(context) } else null
            ExoMotion(display.refreshRateFor(wanted), wanted, display.size(), model, context::needsRestFromUpscaling)
        }
    }
}

/** Keeps the screen at the rate the filled-in film needs. Left alone, it would slow down to that of the film itself. */
@OptIn(UnstableApi::class)
@Composable
internal fun MotionScreenRate(player: ExoPlayer, motion: ExoMotion?, surface: () -> Surface?) {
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
    LaunchedEffect(player, request, view) {
        while (true) {
            // Android counts on the video alone when it chooses, whatever the window asks for. Again after the surface changed.
            surface()?.showAt(request.refreshRate)
            delay(3_000)
            view.display?.refreshRate?.let { motion.shownRate = it }
        }
    }
}

private fun Surface.showAt(rate: Float) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !isValid) return
    try {
        setFrameRate(rate, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
    } catch (error: IllegalStateException) {
        Log.w("SmoothMotion", "The surface went away", error)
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
private fun Display?.refreshRateFor(wanted: Int): Float {
    val now = this?.mode ?: return 60f
    val rates = supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }.map { it.refreshRate }
    return rates.filter { it > wanted - 1 }.minOrNull() ?: rates.maxOrNull() ?: now.refreshRate
}

private fun Display?.size(): MotionScreen = this?.mode?.run {
    MotionScreen(maxOf(physicalWidth, physicalHeight), minOf(physicalWidth, physicalHeight))
} ?: MotionScreen(1920, 1080)
