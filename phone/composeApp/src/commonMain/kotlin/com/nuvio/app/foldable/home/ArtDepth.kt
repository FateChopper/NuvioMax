package com.nuvio.app.foldable.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.nuvio.app.core.ui.SampledPixels
import com.nuvio.app.features.themestore.SkinLive
import kotlin.math.abs

private const val DepthSize = 48

/**
 * Moves the near parts of a hero's art further than the far ones, as if one looked around in it, and passes a slow light over
 * it. [placement] is how the art is cropped and [zoom] how much it is enlarged from its centre, as in [foldArtMelt]. It does
 * nothing where the system cannot (Android before 13), and nothing until [light] is known.
 */
@Composable
internal expect fun Modifier.seenWithDepth(live: SkinLive, light: FoldArtLight?, placement: Alignment, zoom: Float): Modifier

/**
 * How near each part of [art] is, guessed from the picture alone: what is low, sharp and stands out is near, and what is high,
 * smooth and like its surroundings is far. It is very soft, so a wrong guess only bends the picture a little. As grey pixels.
 */
internal fun artDepth(art: SampledPixels): SampledPixels {
    val light = FloatArray(DepthSize * DepthSize) { at ->
        val pixel = art.pixels[(at / DepthSize) * art.height / DepthSize * art.width + (at % DepthSize) * art.width / DepthSize]
        (0.30f * (pixel shr 16 and 255) + 0.59f * (pixel shr 8 and 255) + 0.11f * (pixel and 255)) / 255f
    }
    val around = light.softened(8)
    val apart = FloatArray(light.size) { abs(light[it] - around[it]) }.softened(3).softened(3)
    val most = apart.max().coerceAtLeast(0.02f)
    val near = FloatArray(light.size) { at ->
        val down = (at / DepthSize) / (DepthSize - 1f)
        0.10f + 0.55f * apart[at] / most + 0.35f * down * down
    }.softened(2)
    return SampledPixels(IntArray(near.size) { (near[it] * 255f).toInt().coerceIn(0, 255) * 0x010101 or (0xFF shl 24) }, DepthSize, DepthSize)
}

/** The mean of what is within [reach] of each place, first across and then down. */
private fun FloatArray.softened(reach: Int): FloatArray {
    fun FloatArray.along(right: Int, down: Int) = FloatArray(size) { at ->
        var sum = 0f
        for (step in -reach..reach) {
            val x = (at % DepthSize + step * right).coerceIn(0, DepthSize - 1)
            val y = (at / DepthSize + step * down).coerceIn(0, DepthSize - 1)
            sum += this[y * DepthSize + x]
        }
        sum / (2 * reach + 1)
    }
    return along(1, 0).along(0, 1)
}
