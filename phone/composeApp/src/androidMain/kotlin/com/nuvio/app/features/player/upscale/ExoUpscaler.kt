package com.nuvio.app.features.player.upscale

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * Decides whether ExoPlayer upscales one title, and with which model.
 *
 * ExoPlayer only accepts video effects before it opens a decoder, and the video's format is known
 * after that. So a player without effects opens the title first, and [request] changing asks for a
 * new player. Titles that don't benefit keep the direct path to the screen.
 */
internal class ExoUpscaler(
    private val mode: UpscaleMode,
    private val anime: Boolean,
    private val needsRest: () -> Boolean,
    device: UpscaleDevice? = null,
    private val always: String = "",
) {
    var device by mutableStateOf(device)
        private set

    /** Non-null when the player must be built with [effect]. */
    var request by mutableStateOf<UpscaleRequest?>(null)
        private set

    /** Shown in Stream info. Also written from the player's GL thread. */
    @Volatile
    var choice: UpscaleChoice? = null
        private set

    @Volatile
    private var video: UpscaleVideo? = null
    private var frameRate = 0f
    private var gaveUp = false
    private val droppedFrames = DroppedFrameWatch()

    suspend fun measureDevice(context: Context) {
        device = UpscaleSpeedTest.device(context, always)
    }

    /** Returns true when the player must be rebuilt to upscale one of the selected [videos]. */
    fun onVideoSelected(videos: List<UpscaleVideo>, outputWidth: Int, outputHeight: Int): Boolean {
        val device = device ?: return false
        request?.let { before ->
            val hdr = videos.any { it.hdr }
            if (videos.isEmpty() || hdr == before.hdr && videos.none { it.hdr && !it.keepsHdr }) return false
            // Another version was picked, with other colours.
            request = if (videos.any { it.hdr && !it.keepsHdr }) null else before.copy(hdr = hdr)
            if (request == null) choice = UpscaleChoice.Hdr
            return true
        }
        if (gaveUp || videos.isEmpty() || outputWidth <= 0 || outputHeight <= 0) return false
        if (needsRest()) {
            choice = UpscaleChoice.Resting
            return false
        }
        val candidate = UpscaleRequest(mode, anime, outputWidth, outputHeight, device, always = always, sharesGpu = videos.any { it.filledIn }, hdr = videos.any { it.hdr })
        val choices = videos.map(candidate::choose)
        choice = choices.firstOrNull { it is UpscaleChoice.Use } ?: choices.first()
        if (choice !is UpscaleChoice.Use) return false
        frameRate = videos.maxOf { it.frameRate }
        request = candidate
        return true
    }

    fun effect(): UpscaleVideoEffect? {
        val request = request ?: return null
        return UpscaleVideoEffect { width, height, hdr ->
            val video = UpscaleVideo(width, height, frameRate, hdr, keepsHdr = true)
            val choice = request.choose(video)
            this.video = video
            this.choice = choice
            (choice as? UpscaleChoice.Use)?.plan
        }
    }

    /** Call now and then during playback. Returns true when the player must be rebuilt without upscaling. */
    fun stopIfRestNeeded(): Boolean {
        if (!needsRest()) return false
        return stop(UpscaleChoice.Resting)
    }

    /** The GPU failed while upscaling. Returns true when the player must be rebuilt without it. */
    fun giveUp(): Boolean = stop(UpscaleChoice.TooSlow)

    private fun stop(reason: UpscaleChoice): Boolean {
        if (request == null) return false
        gaveUp = true
        choice = reason
        request = null
        return true
    }

    /** Something else that was too heavy got lighter, so what was dropped until now says nothing about the model. */
    fun forgetDroppedFrames() = droppedFrames.reset()

    /** Returns true when the player must be rebuilt with a lighter model, or without one. */
    fun onDroppedFrames(count: Int): Boolean {
        val request = request ?: return false
        val slow = (choice as? UpscaleChoice.Use)?.plan ?: return false
        val video = video ?: return false
        if (!droppedFrames.onDropped(count, SystemClock.elapsedRealtime())) return false
        val lighter = request.copy(tooSlow = request.tooSlow + slow)
        val next = lighter.choose(video)
        // The viewer wants this one, even if it drops frames.
        if ((next as? UpscaleChoice.Use)?.plan == slow) return false
        val hasLighter = next is UpscaleChoice.Use
        gaveUp = !hasLighter
        if (gaveUp) choice = UpscaleChoice.TooSlow
        this.request = lighter.takeIf { hasLighter }
        return true
    }
}

/** Null when upscaling is off, or [supported] is false, or this surface isn't the main player. */
@Composable
internal fun rememberExoUpscaler(sourceKey: Any, supported: Boolean): ExoUpscaler? {
    val content = LocalUpscaleContent.current
    val context = LocalContext.current.applicationContext
    val upscaler = remember(sourceKey) {
        val mode = UpscaleSettings.mode
        if (content == null || mode == UpscaleMode.Off || !supported) null else ExoUpscaler(mode, content.anime, context::needsRestFromUpscaling, always = UpscaleSettings.model)
    }
    LaunchedEffect(upscaler) { upscaler?.measureDevice(context) }
    return upscaler
}
