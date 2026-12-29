package com.nuvio.app.foldable.home

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.nuvio.app.core.ui.SampledPixels
import kotlin.math.max
import kotlin.math.min

/** The two colours that art gives to the moving scene behind a page. */
@Immutable
internal data class ArtTints(val accent: Color, val other: Color)

/** How much of a theme's own colour a title takes away: a theme is still seen to be itself. */
internal const val ThemedTintShare = 0.55f

/** The plain look has no colour of its own to keep. */
internal const val PlainTintShare = 0.88f

private const val Hues = 12

/** Less colour than this is grey art, which leaves the theme's colours alone. */
private const val LeastColour = 0.035f

/** The strongest colour of the art and the strongest one that differs from it. Null for art without colour. */
internal fun artTints(art: SampledPixels): ArtTints? {
    // Red, green, blue and weight of each hue.
    val sums = Array(Hues) { FloatArray(4) }
    for (pixel in art.pixels) {
        val r = (pixel shr 16 and 255) / 255f
        val g = (pixel shr 8 and 255) / 255f
        val b = (pixel and 255) / 255f
        val high = max(r, max(g, b))
        val range = high - min(r, min(g, b))
        if (high < 0.08f || range < 0.04f) continue
        val turn = when (high) {
            r -> ((g - b) / range + 6f) % 6f
            g -> (b - r) / range + 2f
            else -> (r - g) / range + 4f
        }
        val weight = range * range / high
        sums[(turn / 6f * Hues).toInt().coerceIn(0, Hues - 1)].let {
            it[0] += r * weight
            it[1] += g * weight
            it[2] += b * weight
            it[3] += weight
        }
    }
    val order = sums.indices.sortedByDescending { sums[it][3] }
    val first = order.first()
    if (sums[first][3] < LeastColour * art.pixels.size) return null
    // Neighbours on the colour wheel are the same colour to the eye.
    val second = order.drop(1).firstOrNull { hue ->
        val away = (hue - first + Hues) % Hues
        min(away, Hues - away) >= 2 && sums[hue][3] > sums[first][3] * 0.06f
    }
    val accent = sums[first].light()
    return ArtTints(accent, second?.let { sums[it].light() } ?: lerp(accent, Color.White, 0.35f))
}

/** The mean colour as a light: as bright as it gets, without becoming white. */
private fun FloatArray.light(): Color {
    val (r, g, b) = this
    val scale = 0.92f / max(r, max(g, b))
    return Color(r * scale, g * scale, b * scale)
}
