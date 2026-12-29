package com.nuvio.app.features.player

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.SurfaceView
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntSize
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine

private const val FirstLooksMs = 1_500L
private const val LaterLooksMs = 5_000L
private const val GrowMs = 700L

/** [PlayerResizeMode.Zoom] while a film in [view] can fill a window of [window] by losing nothing but its own black bars, else [chosen]. */
@OptIn(UnstableApi::class)
@Composable
internal fun wideFilmMode(chosen: PlayerResizeMode, view: PlayerView?, player: Player, source: Any, window: IntSize, enabled: Boolean): PlayerResizeMode {
    val bars = remember(source) { BuiltInBars() }
    var fills by remember(source) { mutableStateOf(false) }
    val windowAspect = if (window.height > 0) window.width.toFloat() / window.height else 0f
    val asked = enabled && chosen == PlayerResizeMode.Fit && view != null
    LaunchedEffect(bars, view, windowAspect, asked) {
        val surface = view?.videoSurfaceView as? SurfaceView
        if (!asked || surface == null) {
            fills = false
            return@LaunchedEffect
        }
        fills = bars.fill(windowAspect, player.pictureAspect())
        while (true) {
            delay(if (bars.steady == null) FirstLooksMs else LaterLooksMs)
            val picture = player.pictureAspect()
            if (!player.isPlaying || BuiltInBars.cutToFill(windowAspect, picture) == 0f) continue
            bars.onSample(surface.smallCopy()?.let { BuiltInBars.measure(it, BuiltInBars.SampleWidth, BuiltInBars.SampleHeight) })
            val next = bars.fill(windowAspect, picture)
            if (next == fills) continue
            fills = next
            view.findViewById<View>(androidx.media3.ui.R.id.exo_content_frame)?.growFrom(if (next) picture / windowAspect else windowAspect / picture)
        }
    }
    return if (asked && fills) PlayerResizeMode.Zoom else chosen
}

private fun Player.pictureAspect(): Float =
    with(videoSize) { if (height > 0) width * pixelWidthHeightRatio / height else 0f }

private fun View.growFrom(scale: Float) {
    scaleX = scale
    scaleY = scale
    animate().scaleX(1f).scaleY(1f).setDuration(GrowMs).setInterpolator(DecelerateInterpolator(2f)).start()
}

/** Null when the video is protected or the surface is gone. */
private suspend fun SurfaceView.smallCopy(): IntArray? = suspendCancellableCoroutine { answer ->
    val copy = Bitmap.createBitmap(BuiltInBars.SampleWidth, BuiltInBars.SampleHeight, Bitmap.Config.ARGB_8888)
    try {
        android.view.PixelCopy.request(holder.surface, copy, { result ->
            val pixels = if (result == android.view.PixelCopy.SUCCESS) {
                IntArray(copy.width * copy.height).also { copy.getPixels(it, 0, copy.width, 0, 0, copy.width, copy.height) }
            } else {
                null
            }
            answer.resume(pixels)
        }, Handler(Looper.getMainLooper()))
    } catch (_: IllegalArgumentException) {
        answer.resume(null)
    }
}
