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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotateRad
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.nuvio.app.foldable.glass.FoldAmbienceLight
import com.nuvio.app.foldable.glass.LocalFoldAmbience
import com.nuvio.app.foldable.home.FoldAmbientState
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** What a theme's pages have behind them. FoldPageGlass draws it under the page and again under pinned headers, as one picture. */
internal enum class SkinScene { Waves, Stars, Motes, Orbs, Ribbons, TwoRibbons, Discs, Shapes, Beams, Silk, Dots, Hills }

/** The colours of a scene: deep between its lights, so that the page is clear and text stands on calm ground. */
@Immutable
internal data class SkinSceneColors(val top: Color, val bottom: Color, val accent: Color, val other: Color, val lights: List<FoldAmbienceLight> = emptyList())

/** The scene of the theme in use, or the ribbons in the user's own colours for a theme without one. */
@Composable
internal fun rememberScenePainting(): Pair<SkinScene, SkinSceneColors> {
    val choice = LocalSkin.current
    val scheme = MaterialTheme.colorScheme
    return remember(choice, scheme.background, scheme.primary, scheme.secondary) {
        val palette = choice.palette
        val colors = if (palette != null) SkinSceneColors(palette.background, palette.backgroundEnd, palette.accent, palette.accentAlt, choice.skin.lights.orEmpty())
        else SkinSceneColors(scheme.background, scheme.background, scheme.primary, scheme.secondary)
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

/**
 * The water of [SkinScene.Waves] worked out for each pixel of the screen, however many it has: four waves with a bright crest
 * and light that sinks into them. The numbers are those of [SkinScenePainter]'s outlines.
 */
internal const val WaterShader = """
uniform float2 window;
uniform float density;
uniform float time;
uniform float tilt;
uniform float2 touched;
uniform float ripple;
uniform float since;
uniform float3 color;

half4 main(float2 p) {
    float across = p.x / window.x;
    float away = abs(p.x - touched.x);
    float push = 22.0 * density * (1.0 - ripple) * exp(-1.8 * since - away / (220.0 * density)) * sin(9.0 * since - away / (60.0 * density));
    float3 light = float3(0.0);
    float cover = 0.0;
    float way = 1.0;
    for (int i = 0; i < 4; i++) {
        float n = float(i);
        float top = window.y * (0.34 + 0.15 * n);
        float high = window.y * (0.020 + 0.007 * n);
        float t = time * (0.34 + 0.09 * n) * way;
        float y = top + high * sin(across * (4.2 + n * 0.9) + t * 2.0 + n * 1.4)
            + high * 0.6 * sin(across * (9.0 - n) - t * 1.3 + n)
            + tilt * (across - 0.5) * window.y * (0.10 + 0.02 * n) + push;
        float under = p.y - y;
        float inside = smoothstep(-0.7, 0.7, under);
        float body = mix(0.13, 0.015, clamp((p.y - top + 0.06 * window.y) / (0.40 * window.y), 0.0, 1.0));
        float sheen = 0.10 * exp(-max(under, 0.0) / (22.0 * density));
        float crest = 0.42 * (1.0 - smoothstep(0.3 * density, 1.3 * density, abs(under)));
        float one = inside * (body + sheen);
        light = light * (1.0 - one) + color * one;
        cover += one * (1.0 - cover);
        light = light * (1.0 - crest) + mix(color, float3(1.0), 0.6) * crest;
        cover += crest * (1.0 - cover);
        way = -way;
    }
    // A grain finer than one step of colour, or a wide, dark gradient shows bands.
    float grain = fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715)))) - 0.5;
    cover = clamp(cover, 0.0, 1.0);
    return half4(half3(clamp(light + grain / 255.0, 0.0, cover)), half(cover));
}
"""

internal interface WaterBrush {
    val brush: Brush
    fun set(window: Size, density: Float, live: SkinLive, color: Color)
}

/** Null where the system has no shaders of this kind. */
internal expect fun waterShader(): WaterBrush?

/** Draws [scene] over [window]; made once per size, so that a frame allocates next to nothing. */
internal class SkinScenePainter(private val scene: SkinScene, private val colors: SkinSceneColors, private val window: Size, density: Density) {
    private val base = Brush.verticalGradient(listOf(colors.top, colors.top, colors.bottom), 0f, window.height)
    private val line = Stroke(with(density) { 1.2.dp.toPx() })
    private val shader = if (scene == SkinScene.Waves) waterShader() else null

    /** Where there are no shaders, the same waves as outlines. */
    private val waves = if (scene == SkinScene.Waves && shader == null) List(WaveCount) { Path() to Path() } else emptyList()
    private val fills = waves.indices.map { index ->
        val top = window.height * waveTop(index)
        Brush.verticalGradient(listOf(colors.accent.copy(alpha = 0.13f), colors.accent.copy(alpha = 0.015f)), top - window.height * 0.06f, top + window.height * 0.34f)
    }
    private val stars = if (scene == SkinScene.Stars) {
        val random = Random(7)
        List(90) { Star(Offset(random.nextFloat() * window.width, random.nextFloat() * window.height * 0.85f), random.nextFloat(), random.nextFloat()) }
    } else {
        emptyList()
    }

    private val spots = colors.lights.map { spot ->
        val radius = spot.radius * window.maxDimension
        val centre = Offset(spot.center.x * window.width, spot.center.y * window.height)
        Triple(Brush.radialGradient(listOf(spot.color, spot.color.copy(alpha = 0f)), centre, radius), centre, radius)
    }
    private val cookies = if (scene == SkinScene.Shapes) {
        listOf(Triple(9, Offset(0.96f, 0.10f), 0.42f), Triple(4, Offset(0.02f, 0.46f), 0.34f), Triple(12, Offset(0.88f, 0.86f), 0.46f)).map { (bumps, at, size) ->
            val radius = size * window.minDimension
            Triple(cookie(bumps, radius), Offset(at.x * window.width, at.y * window.height), radius)
        }
    } else {
        emptyList()
    }
    private val beams = if (scene == SkinScene.Beams) {
        List(3) { index ->
            val foot = Offset(window.width * (0.5f + 0.34f * (index - 1)), window.height * 1.04f)
            val far = window.height * 1.3f
            val path = Path().apply {
                moveTo(foot.x - far * 0.006f, foot.y)
                lineTo(foot.x - far * 0.085f, foot.y - far)
                lineTo(foot.x + far * 0.085f, foot.y - far)
                lineTo(foot.x + far * 0.006f, foot.y)
                close()
            }
            val color = if (index == 1) colors.accent else colors.other
            Triple(path, Brush.verticalGradient(listOf(color.copy(alpha = 0.03f), color.copy(alpha = 0.20f)), foot.y - far, foot.y), foot)
        }
    } else {
        emptyList()
    }
    private val silkBody = Path()
    private val silkThreads = if (scene == SkinScene.Silk) List(11) { Path() } else emptyList()
    private val silkFill = Brush.verticalGradient(listOf(colors.accent.copy(alpha = 0.20f), colors.other.copy(alpha = 0.10f)), window.height * 0.35f, window.height * 0.75f)
    private val hills = if (scene == SkinScene.Hills) {
        List(4) { index ->
            // Each range is lower, nearer and darker than the one behind it. It is wider than the page, so that it can move.
            val path = Path().apply {
                val top = window.height * (0.40f + 0.13f * index)
                val high = window.height * (0.085f - 0.012f * index)
                val from = -window.width * 0.2f
                val wide = window.width * 1.4f
                moveTo(from, window.height * 1.2f)
                for (step in 0..60) {
                    val x = step / 60f
                    val rise = sin(x * (5.1f + index * 1.7f) + index * 2.3f) + 0.45f * sin(x * (12.7f + index * 3.1f) + index) + 0.16f * sin(x * 31f + index * 4f)
                    lineTo(from + wide * x, top - high * rise)
                }
                lineTo(from + wide, window.height * 1.2f)
                close()
            }
            val near = (index + 1) / 4f
            val crest = lerp(lerp(colors.top, colors.other, 0.34f), colors.bottom, near)
            path to Brush.verticalGradient(listOf(crest, lerp(crest, colors.bottom, 0.55f)), window.height * (0.32f + 0.13f * index), window.height * (0.72f + 0.13f * index))
        }
    } else {
        emptyList()
    }
    private val glow = Brush.radialGradient(listOf(colors.other.copy(alpha = 0.42f), colors.other.copy(alpha = 0.14f), Color.Transparent), Offset(window.width * 0.68f, window.height * 0.33f), window.maxDimension * 0.44f)
    private val threads = List(RibbonCount * 2) { Path() }

    private class Star(val at: Offset, val big: Float, val bright: Float)

    fun DrawScope.draw(live: SkinLive, art: FoldAmbientState?) {
        drawRect(base, size = window)
        spots.forEachIndexed { index, (brush, centre, radius) ->
            val reach = window.minDimension * 0.10f
            translate(
                reach * (live.wave(29f + index * 6f, index * 2f) + live.tiltX * 0.8f),
                reach * (live.wave(37f - index * 5f, index * 3f) - live.tiltY * 0.8f),
            ) { drawRect(brush, centre - Offset(radius, radius), Size(radius * 2, radius * 2)) }
        }
        if (art != null) {
            drifting(live, window) { with(art) { draw(window) } }
            // Only a tint of it: that picture is out of focus, and at full strength the page would look foggy.
            if (art.lit) drawRect(base, size = window, alpha = 0.66f)
        }
        when (scene) {
            SkinScene.Waves -> {
                shader?.set(window, density, live, colors.accent)
                if (shader != null) drawRect(shader.brush, size = window) else water(live)
            }
            SkinScene.Stars -> sky(live)
            SkinScene.Motes -> {
                ribbons(live, colors.accent, 0f)
                motes(live, Color.White, window)
            }
            SkinScene.Orbs -> orbs(live)
            SkinScene.Ribbons -> ribbons(live, colors.accent, 0f)
            SkinScene.TwoRibbons -> {
                ribbons(live, colors.other, 0f)
                ribbons(live, colors.accent, 2.4f)
            }
            SkinScene.Discs -> discs(live, colors.other.copy(alpha = 0.16f), window)
            SkinScene.Beams -> beams(live)
            SkinScene.Silk -> silk(live)
            SkinScene.Dots -> dots(live)
            SkinScene.Hills -> hills(live)
            SkinScene.Shapes -> cookies.forEachIndexed { index, (path, at, radius) ->
                translate(at.x + live.tiltX * radius * 0.16f, at.y - live.tiltY * radius * 0.16f + live.wave(19f + index * 6f, index * 2f) * 10.dp.toPx()) {
                    rotateRad(live.seconds * (if (index % 2 == 0) 0.042f else -0.031f), Offset.Zero) { drawPath(path, colors.other.copy(alpha = 0.34f)) }
                }
            }
        }
        fingerLight(live)
    }

    /** Water that stays level when the device is tilted; a touch sends a wave through it. */
    private fun DrawScope.water(live: SkinLive) = waves.forEachIndexed { index, (body, crest) ->
        crest.rewind()
        val high = window.height * (0.020f + 0.007f * index)
        val time = live.seconds * (0.34f + 0.09f * index) * if (index % 2 == 0) 1f else -1f
        val ripple = live.ripple
        val tilt = live.tiltX
        val touched = live.touched.x
        val since = ripple * SkinLive.RippleSeconds
        for (step in 0..WaveSteps) {
            val across = step / WaveSteps.toFloat()
            val x = window.width * across
            var y = window.height * waveTop(index) +
                high * sin(across * (4.2f + index * 0.9f) + time * 2f + index * 1.4f) +
                high * 0.6f * sin(across * (9f - index) - time * 1.3f + index) +
                tilt * (across - 0.5f) * window.height * (0.10f + 0.02f * index)
            if (ripple < 1f) {
                val distance = abs(x - touched)
                y += 22.dp.toPx() * (1f - ripple) * exp(-1.8f * since) * exp(-distance / 220.dp.toPx()) * sin(9f * since - distance / 60.dp.toPx())
            }
            if (step == 0) crest.moveTo(x, y) else crest.lineTo(x, y)
        }
        body.rewind()
        body.addPath(crest)
        body.lineTo(window.width, window.height)
        body.lineTo(0f, window.height)
        body.close()
        drawPath(body, fills[index])
        drawPath(crest, lerp(colors.accent, Color.White, 0.6f).copy(alpha = 0.42f), style = line)
    }

    /** Stars that twinkle and lean with the device, and now and then one falls. */
    private fun DrawScope.sky(live: SkinLive) {
        val lean = Offset(live.tiltX, -live.tiltY) * 14.dp.toPx()
        stars.forEachIndexed { index, star ->
            val twinkle = 0.6f + 0.4f * live.wave(3f + star.bright * 5f, index.toFloat())
            drawCircle(Color.White, (0.5f + star.big * 1.1f).dp.toPx(), star.at + lean * (0.3f + star.big), alpha = (0.10f + star.bright * 0.42f) * twinkle)
        }
        val part = (live.seconds % FallEvery) / 0.9f
        if (part >= 1f || part <= 0f) return
        val random = Random((live.seconds / FallEvery).toInt())
        val from = Offset(window.width * (0.25f + random.nextFloat() * 0.7f), window.height * random.nextFloat() * 0.35f)
        val way = Offset(-window.minDimension * 0.42f, window.minDimension * 0.20f)
        val head = from + way * part
        val tail = from + way * (part - 0.22f).coerceAtLeast(0f)
        drawLine(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.75f * (1f - part))), tail, head), tail, head, 1.8.dp.toPx(), StrokeCap.Round)
    }

    /** One broad ribbon of thin silk across the page: many faint threads that follow each other, with a soft body between them. */
    private fun DrawScope.silk(live: SkinLive) {
        val time = live.seconds
        val tilt = live.tiltX
        val touched = live.touched.x
        val ripple = live.ripple
        val pull = if (ripple < 1f) 20.dp.toPx() * (1f - ripple) * sin(9f * ripple * SkinLive.RippleSeconds) else 0f
        val reach = 200.dp.toPx()
        fun y(across: Float, thread: Float): Float {
            val x = window.width * across
            val turn = 0.5f + 0.5f * sin(across * 2.6f + time * 0.16f)
            return window.height * (
                0.52f + 0.085f * sin(across * 3.4f + time * 0.27f) + 0.035f * sin(across * 7.3f - time * 0.21f) +
                    (thread - 0.5f) * (0.05f + 0.20f * turn) * sin(across * 2.1f - time * 0.13f + 0.9f)
                ) + tilt * (across - 0.5f) * window.height * 0.10f + if (pull != 0f) pull * exp(-abs(x - touched) / reach) else 0f
        }
        silkBody.rewind()
        for (step in 0..WaveSteps) (step / WaveSteps.toFloat()).let { across -> if (step == 0) silkBody.moveTo(0f, y(0f, 0f)) else silkBody.lineTo(window.width * across, y(across, 0f)) }
        for (step in WaveSteps downTo 0) (step / WaveSteps.toFloat()).let { across -> silkBody.lineTo(window.width * across, y(across, 1f)) }
        silkBody.close()
        drawPath(silkBody, silkFill)
        for (thread in silkThreads.indices) {
            val path = silkThreads[thread]
            path.rewind()
            val place = thread / silkThreads.lastIndex.toFloat()
            for (step in 0..WaveSteps) (step / WaveSteps.toFloat()).let { across -> if (step == 0) path.moveTo(0f, y(0f, place)) else path.lineTo(window.width * across, y(across, place)) }
            val edge = thread == 0 || thread == silkThreads.lastIndex
            drawPath(path, Color.White, alpha = if (edge) 0.22f else 0.07f, style = line)
        }
        motes(live, Color.White, window)
    }

    /** Ranges of hills under a low sun. The near ones follow the tilt further than the far ones, and mist drifts between them. */
    private fun DrawScope.hills(live: SkinLive) {
        val sun = Offset(window.width * 0.68f + live.tiltX * 6.dp.toPx(), window.height * 0.33f)
        drawRect(glow, size = window)
        drawCircle(lerp(colors.other, Color.White, 0.55f), 26.dp.toPx() * (1f + 0.02f * live.wave(11f)), sun, alpha = 0.26f)
        hills.forEachIndexed { index, (path, brush) ->
            translate(live.tiltX * window.width * 0.018f * (index + 1), -live.tiltY * window.height * 0.006f * (index + 1)) { drawPath(path, brush) }
            if (index < hills.lastIndex) {
                val middle = Offset(window.width * (0.5f + 0.55f * live.wave(70f + index * 23f, index * 2.4f)), window.height * (0.53f + 0.13f * index))
                val far = window.width * 0.75f
                scale(1f, 0.10f, middle) { drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.09f), Color.Transparent), middle, far), far, middle) }
            }
        }
        motes(live, Color.White, window)
    }

    /** A field of small dots that swell where a slow wave passes, and around a touch. */
    private fun DrawScope.dots(live: SkinLive) {
        val gap = 34.dp.toPx()
        val small = 1.3.dp.toPx()
        val large = 3.6.dp.toPx()
        val time = live.seconds
        val ripple = live.ripple
        val touched = live.touched
        val since = ripple * SkinLive.RippleSeconds * 420.dp.toPx()
        val lean = Offset(live.tiltX, -live.tiltY) * 8.dp.toPx()
        var row = 0
        var y = -gap / 2
        while (y < window.height + gap) {
            var x = if (row % 2 == 0) -gap / 2 else 0f
            while (x < window.width + gap) {
                var swell = (0.5f + 0.5f * sin(x / window.width * 5f + y / window.height * 7f - time * 0.55f)).let { it * it * it }
                if (ripple < 1f) {
                    val away = abs((Offset(x, y) - touched).getDistance() - since) / 46.dp.toPx()
                    if (away < 3f) swell = (swell + (1f - ripple) * exp(-away * away)).coerceAtMost(1.4f)
                }
                drawCircle(colors.accent, small + large * swell, Offset(x, y) + lean, alpha = 0.10f + 0.16f * swell)
                x += gap
            }
            y += gap
            row++
        }
    }

    /** Searchlights that swing across the sky from below the page. */
    private fun DrawScope.beams(live: SkinLive) = beams.forEachIndexed { index, (path, brush, foot) ->
        rotateRad(0.42f * live.wave(23f + index * 7f, index * 2.1f) + (index - 1) * 0.30f + live.tiltX * 0.12f, foot) { drawPath(path, brush) }
    }

    /** Large balls of soft light that circle each other. */
    private fun DrawScope.orbs(live: SkinLive) = repeat(5) { index ->
        val radius = window.minDimension * (0.24f + 0.07f * (index * 3 % 5))
        val centre = Offset(
            window.width * (0.5f + 0.46f * live.wave(31f + index * 7f, index * 1.7f)) + live.tiltX * radius * 0.20f,
            window.height * (0.5f + 0.44f * live.wave(37f - index * 4f, index * 2.6f)) - live.tiltY * radius * 0.20f,
        )
        val color = if (index % 2 == 0) colors.other else colors.accent
        drawCircle(color.copy(alpha = 0.26f), radius, centre, style = line)
        drawCircle(Brush.radialGradient(0f to color.copy(alpha = 0.02f), 0.7f to color.copy(alpha = 0.05f), 1f to color.copy(alpha = 0.17f), center = centre, radius = radius), radius, centre)
    }

    /** Fine threads of light that cross behind the header, sharp at any resolution, over a low glow in the same colour. */
    private fun DrawScope.ribbons(live: SkinLive, color: Color, phase: Float) {
        glow(live, color.copy(alpha = 0.13f), window, phase)
        // Read once: every read of the live values is a snapshot lookup, too slow for each point of each frame.
        val time = live.seconds
        val lean = live.tiltX * window.height * 0.06f
        val ripple = live.ripple
        val touched = live.touched.x
        val push = if (ripple < 1f) 18.dp.toPx() * (1f - ripple) * sin(9f * ripple * SkinLive.RippleSeconds) else 0f
        val reach = 160.dp.toPx()
        val first = if (phase == 0f) 0 else RibbonCount
        for (index in 0 until RibbonCount) {
            val thread = threads[first + index]
            thread.rewind()
            val high = window.height * (0.030f + 0.010f * index)
            for (step in 0..WaveSteps) {
                val across = step / WaveSteps.toFloat()
                val x = window.width * across
                val pull = if (push != 0f) push * exp(-abs(x - touched) / reach) else 0f
                val y = window.height * (0.10f + 0.022f * index) +
                    high * sin(across * (3.1f + 0.5f * index) + time * (0.22f + 0.05f * index) + phase + index) +
                    high * 0.5f * sin(across * 7f - time * 0.31f + index * 2f + phase) +
                    lean * (across - 0.5f) + pull
                if (step == 0) thread.moveTo(x, y) else thread.lineTo(x, y)
            }
            // Faint, because words and cards lie over them.
            drawPath(thread, color.copy(alpha = 0.20f - 0.05f * index), style = line)
        }
    }

    private companion object {
        const val RibbonCount = 3
        const val WaveCount = 4
        const val WaveSteps = 36
        const val FallEvery = 11f
        fun waveTop(index: Int) = 0.34f + 0.15f * index
    }
}

/** A light that wanders along the top of the page, behind the header and the status bar. */
private fun DrawScope.glow(live: SkinLive, color: Color, window: Size, phase: Float) {
    val centre = Offset(window.width * (0.5f + 0.40f * live.wave(17f, phase) + 0.12f * live.tiltX), window.height * (0.03f + 0.03f * live.wave(23f, phase)))
    val radius = window.maxDimension * (0.46f + 0.05f * live.wave(7f, phase))
    drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), centre, radius), radius, centre)
}

internal fun DrawScope.motes(live: SkinLive, color: Color, window: Size) = repeat(26) { index ->
    val random = Random(index * 17 + 3)
    val near = random.nextFloat()
    val y = window.height - (random.nextFloat() * window.height + live.seconds * (5f + near * 12f).dp.toPx()) % window.height
    val x = random.nextFloat() * window.width + (live.wave(7f + near * 6f, index.toFloat()) * 10f + live.tiltX * 26f * near).dp.toPx()
    drawCircle(color, (0.8f + near * 1.8f).dp.toPx(), Offset(x, y), alpha = (0.16f + 0.34f * near) * (0.6f + 0.4f * live.wave(2.4f + near * 3f, index * 2f)))
}

internal fun DrawScope.discs(live: SkinLive, color: Color, window: Size) = repeat(9) { index ->
    val random = Random(index * 31 + 5)
    val radius = window.minDimension * (0.05f + random.nextFloat() * 0.13f)
    val climb = window.height + radius * 2
    val y = climb - (random.nextFloat() * climb + live.seconds * (6f + random.nextFloat() * 9f).dp.toPx()) % climb - radius
    val x = random.nextFloat() * window.width + live.wave(9f + index, index.toFloat()) * 12.dp.toPx() + live.tiltX * radius * 0.4f
    drawCircle(color, radius, Offset(x, y))
}

/** Draws a light as large as [window] a little larger, so that it can wander and lean without showing an edge. */
internal inline fun DrawScope.drifting(live: SkinLive, window: Size, light: DrawScope.() -> Unit) = withTransform(
    {
        translate(
            window.width * 0.045f * (0.7f * live.wave(31f) + 0.3f * live.tiltX),
            window.height * 0.045f * (0.7f * live.wave(43f, 1f) - 0.3f * live.tiltY),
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
