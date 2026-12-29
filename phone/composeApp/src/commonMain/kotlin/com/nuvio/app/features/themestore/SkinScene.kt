package com.nuvio.app.features.themestore

import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.nuvio.app.foldable.glass.FoldAmbienceLight
import com.nuvio.app.foldable.glass.LocalFoldAmbience
import com.nuvio.app.foldable.home.FoldAmbientState
import com.nuvio.app.foldable.home.PlainTintShare
import com.nuvio.app.foldable.home.ThemedTintShare

/**
 * How the soft light lies behind a theme's pages: which way it runs, how much of it fits on the page ([size]) and where it
 * [start]s. FoldPageGlass draws it under the page and again under pinned headers, as one picture.
 */
internal enum class SkinScene(val across: Float, val down: Float, val size: Float, val start: Float) {
    Waves(0.3f, 3.0f, 0.9f, 0f),
    Stars(1.6f, 1.8f, 0.8f, 1.3f),
    Motes(3.0f, 0.5f, 0.9f, 2.1f),
    Orbs(2.2f, 2.0f, 1.1f, 3.4f),
    Ribbons(0.9f, 2.7f, 1.0f, 4.2f),
    TwoRibbons(-0.9f, 2.7f, 1.0f, 5.5f),
    Discs(1.8f, 2.4f, 1.1f, 6.1f),
    Shapes(2.4f, -1.6f, 0.9f, 7.7f),
    Beams(3.2f, 1.0f, 0.9f, 8.3f),
    Silk(1.4f, 2.6f, 1.2f, 9.6f),
    Dots(2.0f, 2.0f, 1.0f, 10.4f),
    Hills(0.2f, 3.2f, 0.8f, 11.9f),
}

/** The colours of a scene: deep between its lights, so that the page is clear and text stands on calm ground. */
@Immutable
internal data class SkinSceneColors(
    val top: Color,
    val bottom: Color,
    val accent: Color,
    val other: Color,
    val lights: List<FoldAmbienceLight> = emptyList(),
    /** How far the art in view may pull [accent] and [other] towards its own colours. */
    val tintShare: Float = ThemedTintShare,
)

/** The scene of the theme in use, or the ribbons in the user's own colours for a theme without one. */
@Composable
internal fun rememberScenePainting(): Pair<SkinScene, SkinSceneColors> {
    val choice = LocalSkin.current
    val scheme = MaterialTheme.colorScheme
    return remember(choice, scheme.background, scheme.primary, scheme.secondary) {
        val palette = choice.palette
        val colors = if (palette != null) SkinSceneColors(palette.background, palette.backgroundEnd, palette.accent, palette.accentAlt, choice.skin.lights.orEmpty())
        else SkinSceneColors(scheme.background, scheme.background, scheme.primary, scheme.secondary, tintShare = PlainTintShare)
        (choice.scene ?: SkinScene.Ribbons) to colors
    }
}

/** The scene behind every page; a light version has none, as text over a scene is white. */
internal val SkinChoice.scene: SkinScene? get() = skin.scene.takeIf { palette != null && !palette.light }

/** The page colour of a Home, left out where the theme's scene is behind it. */
@Composable
internal fun Modifier.skinPage(brush: Brush): Modifier = if (LocalFoldAmbience.current && LocalSkin.current.scene != null) this else background(brush)

@Composable
internal fun Modifier.skinPage(color: Color): Modifier = if (LocalFoldAmbience.current && LocalSkin.current.scene != null) this else background(color)

/** Draws the light of [scene] over [window]; made once per size, so that a frame allocates next to nothing. */
internal class SkinScenePainter(private val scene: SkinScene, private val colors: SkinSceneColors, private val window: Size, density: Density) {
    private val density = density.density
    private val base = Brush.verticalGradient(listOf(colors.top, colors.top, colors.bottom), 0f, window.height)
    private val hasWindow = window.width > 0f && window.height > 0f
    private val wallpaper = if (hasWindow) wallpaperBrush(scene) else null
    private val spots = if (!hasWindow) emptyList() else colors.lights.map { spot ->
        val radius = spot.radius * window.maxDimension
        val centre = Offset(spot.center.x * window.width, spot.center.y * window.height)
        Triple(Brush.radialGradient(listOf(spot.color.copy(alpha = spot.color.alpha * 0.7f), spot.color.copy(alpha = 0f)), centre, radius), centre, radius)
    }

    fun DrawScope.draw(live: SkinLive, art: FoldAmbientState?) {
        // Window information can be empty while a fold or a dialog moves to another surface.
        if (!hasWindow || size.width <= 0f || size.height <= 0f) return
        drawRect(base, size = window)
        spots.forEachIndexed { index, (brush, centre, radius) ->
            val reach = window.minDimension * 0.10f
            translate(
                reach * (live.wave(29f + index * 6f, index * 2f) + live.tiltX * 0.8f),
                reach * (live.wave(37f - index * 5f, index * 3f) - live.tiltY * 0.8f),
            ) { drawRect(brush, centre - Offset(radius, radius), Size(radius * 2, radius * 2)) }
        }
        // A skin with lights of its own keeps them, whatever art the page shows.
        if (art != null && colors.lights.isEmpty()) {
            drifting(live, window) { with(art) { draw(window) } }
            // Only a tint of it: that picture is out of focus, and at full strength the page would look foggy.
            if (art.lit) drawRect(base, size = window, alpha = 0.60f)
        }
        val accent = art?.tinted(colors.accent, second = false, colors.tintShare) ?: colors.accent
        val other = art?.tinted(colors.other, second = true, colors.tintShare) ?: colors.other
        if (wallpaper != null && wallpaper.canDrawOn(drawContext.canvas)) {
            wallpaper.set(window, density, live, accent, other)
            drawRect(wallpaper.brush, size = window)
        } else {
            softLights(live, accent, other, window, scene.start)
        }
        fingerLight(live)
    }
}

/** Three large lights that wander past each other, the near ones further with the tilt. */
internal fun DrawScope.softLights(live: SkinLive, accent: Color, other: Color, window: Size, start: Float = 0f, strength: Float = 0.17f) {
    if (window.width <= 0f || window.height <= 0f) return
    repeat(3) { index ->
        val radius = window.maxDimension * (0.50f - 0.06f * index)
        val lean = window.minDimension * 0.04f * (index + 1)
        val centre = Offset(
            window.width * (0.5f + 0.48f * live.wave(23f + index * 7f, start + index * 2.1f)) + live.tiltX * lean,
            window.height * (0.30f + 0.26f * live.wave(29f - index * 4f, start + index * 1.3f)) - live.tiltY * lean,
        )
        val color = if (index == 1) other else accent
        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = strength), color.copy(alpha = strength * 0.4f), color.copy(alpha = 0f)), centre, radius), radius, centre)
    }
}

/** Draws a light as large as [window] a little larger, so that it can wander and lean without showing an edge. */
internal inline fun DrawScope.drifting(live: SkinLive, window: Size, light: DrawScope.() -> Unit) = withTransform(
    {
        translate(
            window.width * 0.055f * (0.7f * live.wave(19f) + 0.3f * live.tiltX),
            window.height * 0.055f * (0.7f * live.wave(27f, 1f) - 0.3f * live.tiltY),
        )
        scale(1.12f, 1.12f, Offset(window.width / 2, window.height / 2))
    },
    light,
)

/** Light that spreads from where a finger came down. */
internal fun DrawScope.fingerLight(live: SkinLive) {
    val ripple = live.ripple
    if (ripple >= 1f) return
    val radius = (60f + 200f * ripple).dp.toPx()
    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.12f * (1f - ripple)), Color.Transparent), live.touched, radius), radius, live.touched)
}
