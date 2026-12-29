package com.nuvio.app.features.player.motion

import android.graphics.Matrix
import androidx.annotation.OptIn
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MatrixTransformation
import kotlin.math.roundToInt

/** More pixels than this can't be filled in between in time, and take too much memory. */
private const val MOST_PIXELS = 2560L * 1440

/**
 * The size in which pictures are filled in for a video of [width] × [height]. A larger one, such as 4K, is made as small as
 * the screen first, whose sides are [long] and [short]. Null when even that is too large.
 */
internal fun motionSize(width: Int, height: Int, long: Int, short: Int): Pair<Int, Int>? {
    if (width <= 0 || height <= 0) return null
    if (width.toLong() * height <= MOST_PIXELS) return width to height
    val scale = minOf(1f, long / maxOf(width, height).toFloat(), short / minOf(width, height).toFloat())
    val size = (width * scale).roundToInt() to (height * scale).roundToInt()
    return size.takeIf { (w, h) -> w > 0 && h > 0 && w.toLong() * h <= MOST_PIXELS }
}

/** Makes a video as small as [motionSize] says. */
@OptIn(UnstableApi::class)
internal class MotionShrink(private val long: Int, private val short: Int) : MatrixTransformation {
    private val same = Matrix()

    override fun configure(inputWidth: Int, inputHeight: Int): Size =
        motionSize(inputWidth, inputHeight, long, short)?.let { (width, height) -> Size(width, height) } ?: Size(inputWidth, inputHeight)

    override fun getMatrix(presentationTimeUs: Long): Matrix = same

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = configure(inputWidth, inputHeight) == Size(inputWidth, inputHeight)
}
