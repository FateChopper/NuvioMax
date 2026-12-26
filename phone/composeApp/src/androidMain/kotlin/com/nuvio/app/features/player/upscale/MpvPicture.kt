package com.nuvio.app.features.player.upscale

import android.os.SystemClock

/**
 * How libmpv finishes its picture. Its "fast" profile rounds colors off, which shows as rings in a dark sky, and skips
 * pixels when a film is larger than the screen. The [Fine] settings dither, smooth out the rings and scale down with
 * every pixel counted. A device that drops frames with them goes back to [Plain] until the player closes.
 */
internal class MpvPicture(private val clock: () -> Long = SystemClock::elapsedRealtime) {
    private var plain = false
    private var droppedSoFar = 0
    private val droppedFrames = DroppedFrameWatch()

    /** Call about once a second. [upscaling] has lighter models to go to first. */
    fun update(mpv: MpvProperties, upscaling: Boolean) {
        if (plain) return
        val dropped = mpv.get("frame-drop-count")?.toIntOrNull() ?: 0
        // The count starts over with every file.
        val added = (dropped - droppedSoFar).coerceAtLeast(0)
        droppedSoFar = dropped
        if (upscaling || added == 0 || !droppedFrames.onDropped(added, clock())) return
        plain = true
        Plain.forEach { (name, value) -> mpv.set(name, value) }
    }

    companion object {
        val Fine = mapOf(
            "dither-depth" to "auto",
            "deband" to "yes",
            "deband-iterations" to "1",
            "deband-threshold" to "32",
            "deband-range" to "16",
            "deband-grain" to "8",
            "dscale" to "hermite",
            "correct-downscaling" to "yes",
        )
        val Plain = mapOf("dither-depth" to "no", "deband" to "no", "dscale" to "bilinear", "correct-downscaling" to "no")
    }
}
