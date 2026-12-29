package com.nuvio.app.features.player

import kotlin.math.abs

/**
 * Finds the black bars that are part of a film's own picture, from small copies of it. On a screen wider than the picture
 * such a film has black on all four sides, although it would fit much larger.
 */
internal class BuiltInBars {
    /** The height of the bar above and of the one below, as a part of the picture's; null while it isn't sure. */
    var steady: Float? = null
        private set
    private var changesShape = false
    private val last = ArrayDeque<Float>()

    /** [bar] is what [measure] found in a copy, null when that was too dark to tell. */
    fun onSample(bar: Float?) {
        if (bar == null || changesShape) return
        val known = steady
        if (known != null && known > 0f && bar < known - Tolerance) {
            // Some films use the whole picture for some scenes. Going back and forth would be worse than bars.
            steady = null
            changesShape = true
            return
        }
        last.addLast(bar)
        if (last.size > SamplesNeeded) last.removeFirst()
        if (last.size == SamplesNeeded && last.max() - last.min() <= Tolerance) steady = last.min()
    }

    /** Whether a window of [windowAspect] can be filled from side to side with only bars cut from a picture of [pictureAspect]. */
    fun fill(windowAspect: Float, pictureAspect: Float): Boolean {
        val cut = cutToFill(windowAspect, pictureAspect)
        return cut > 0f && (steady ?: 0f) + Tolerance >= cut
    }

    companion object {
        const val SampleWidth = 32
        const val SampleHeight = 180
        private const val SamplesNeeded = 4
        private const val Tolerance = 0.008f
        private const val WorthIt = 0.02f
        private const val BlackLuma = 22

        /** The part above, and as much below, that is lost when the picture fills the window's width; 0 when that gains little. */
        fun cutToFill(windowAspect: Float, pictureAspect: Float): Float {
            if (windowAspect <= 0f || pictureAspect <= 0f) return 0f
            return ((1f - pictureAspect / windowAspect) / 2f).takeIf { it >= WorthIt } ?: 0f
        }

        /** The height of the bars in a copy of [width] by [height], 0 without any and null for a black picture. */
        fun measure(pixels: IntArray, width: Int, height: Int): Float? {
            fun black(row: Int) = (0 until width).all { luma(pixels[row * width + it]) <= BlackLuma }
            val above = (0 until height).firstOrNull { !black(it) } ?: return null
            val below = height - 1 - (height - 1 downTo 0).first { !black(it) }
            // Bars are as high above as below. Anything else is a dark scene.
            return if (abs(above - below) > 2) 0f else minOf(above, below).toFloat() / height
        }

        private fun luma(color: Int): Int =
            ((color shr 16 and 0xFF) * 299 + (color shr 8 and 0xFF) * 587 + (color and 0xFF) * 114) / 1000
    }
}
