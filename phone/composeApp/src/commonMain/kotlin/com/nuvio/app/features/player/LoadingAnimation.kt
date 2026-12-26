package com.nuvio.app.features.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy as LayerCompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.nuvio.app.FoldOptions
import com.nuvio.app.LocalLaunchIcon
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.features.themestore.LocalSkin
import com.nuvio.app.features.themestore.Skin
import com.nuvio.app.features.themestore.SkinGroup
import com.nuvio.app.features.themestore.Skins
import com.nuvio.app.foldable.glass.FoldGlassSettings
import com.nuvio.app.foldable.glass.readFoldDeviceRecord
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.loading_style_bars
import nuvio.composeapp.generated.resources.loading_style_line
import nuvio.composeapp.generated.resources.loading_style_liquid
import nuvio.composeapp.generated.resources.loading_style_logo
import nuvio.composeapp.generated.resources.loading_style_orbit
import nuvio.composeapp.generated.resources.loading_style_pane
import nuvio.composeapp.generated.resources.loading_style_reel
import nuvio.composeapp.generated.resources.loading_style_ring
import nuvio.composeapp.generated.resources.loading_style_theme
import nuvio.composeapp.generated.resources.loading_style_tiles
import org.jetbrains.compose.resources.StringResource

/** What moves while a video opens. [Logo], the app's mark, is what everyone starts with; [Theme] is the one that suits the theme in use. */
internal enum class LoadingStyle(val key: String, val label: StringResource) {
    Logo("logo", Res.string.loading_style_logo),
    Pane("pane", Res.string.loading_style_pane),
    Theme("theme", Res.string.loading_style_theme),
    Ring("ring", Res.string.loading_style_ring),
    Liquid("liquid", Res.string.loading_style_liquid),
    Tiles("tiles", Res.string.loading_style_tiles),
    Bars("bars", Res.string.loading_style_bars),
    Orbit("orbit", Res.string.loading_style_orbit),
    Reel("reel", Res.string.loading_style_reel),
    Line("line", Res.string.loading_style_line),
}

/** The one drawn for [this] choice under [skin]; never [LoadingStyle.Theme]. */
internal fun LoadingStyle.under(skin: Skin): LoadingStyle = when {
    this != LoadingStyle.Theme -> this
    skin == Skins.LiquidGlass -> LoadingStyle.Liquid
    skin.group == SkinGroup.Nuvio -> LoadingStyle.Pane
    skin.group == SkinGroup.Consoles -> LoadingStyle.Tiles
    skin.group == SkinGroup.Streaming -> LoadingStyle.Ring
    else -> LoadingStyle.Orbit
}

/** The choice, kept on this device beside the glass settings. */
internal object LoadingStyleSettings {
    private const val RecordKey = "loading"
    private val state by lazy {
        val saved = (readFoldDeviceRecord(PlayerSettingsStorage.loadFoldDeviceSettings())[RecordKey] as? JsonPrimitive)?.contentOrNull
        MutableStateFlow(LoadingStyle.entries.firstOrNull { it.key == saved } ?: LoadingStyle.Logo)
    }
    val style: StateFlow<LoadingStyle> get() = state

    fun choose(style: LoadingStyle) {
        state.value = style
        val record = readFoldDeviceRecord(PlayerSettingsStorage.loadFoldDeviceSettings())
        PlayerSettingsStorage.saveFoldDeviceSettings(JsonObject(record + (RecordKey to JsonPrimitive(style.key))).toString())
    }
}

/** The chosen loading animation, or [style]. It is drawn anew for every frame the screen shows, and stands still at [still] in tests. */
@Composable
internal fun LoadingAnimation(
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    style: LoadingStyle? = null,
    still: Float? = null,
    /** On a page of the theme, which can be light, and not on artwork or video. */
    onPage: Boolean = false,
) {
    val chosen by LoadingStyleSettings.style.collectAsState()
    val choice = LocalSkin.current
    val shown = (style ?: chosen).under(choice.skin)
    val palette = if (onPage) choice.palette else choice.dark().palette
    val scheme = MaterialTheme.colorScheme
    val first = palette?.accent ?: scheme.primary
    val second = palette?.accentAlt ?: scheme.tertiary
    val ink = if (onPage) scheme.onBackground else Color.White
    val ground = if (onPage) scheme.background else Color.Black
    val active = LocalScreenActive.current
    val seconds = remember { mutableFloatStateOf(still ?: 0f) }
    if (still == null && active) {
        LaunchedEffect(seconds) {
            val start = withInfiniteAnimationFrameNanos { it } - (seconds.floatValue * 1e9f).toLong()
            while (true) withInfiniteAnimationFrameNanos { seconds.floatValue = (it - start) / 1e9f }
        }
    }
    val glass = rememberLoadingGlass()
    val icon = LocalLaunchIcon.current
    val traced by FoldGlassSettings.rayTracing.collectAsState()
    val lights by FoldGlassSettings.globalIllumination.collectAsState()
    // As often as the screen can show it; 0 while the phone saves power.
    val rate = if (still == null) maxOf(FoldOptions.animationRate, FoldOptions.dialogRate) else 0f
    Spacer(
        modifier.size(size).then(if (rate > 0f) Modifier.preferredFrameRate(rate) else Modifier).drawWithCache {
            val one = first.on(ink)
            val two = second.on(ink)
            val onLight = ink.luminance() < 0.5f
            val picture by lazy(LazyThreadSafetyMode.NONE) { LoadingPicture(this.size, one, two, ink, ground) }
            val reach = this.size * LogoLight
            val corner = Offset((this.size.width - reach.width) / 2, (this.size.height - reach.height) / 2)
            val small = IntSize(ceil(reach.width / LightScale).toInt(), ceil(reach.height / LightScale).toInt())
            val glow = if (glass != null && shown == LoadingStyle.Logo && lights && small.width > 0 && small.height > 0) {
                obtainGraphicsLayer().apply {
                    compositingStrategy = LayerCompositingStrategy.Offscreen
                    // On a dark ground it adds to what is there; on a light page it tints it.
                    blendMode = if (onLight) BlendMode.SrcOver else BlendMode.Screen
                    pivotOffset = Offset.Zero
                    scaleX = LightScale.toFloat()
                    scaleY = LightScale.toFloat()
                    // Middle on middle.
                    topLeft = IntOffset(
                        ((this@drawWithCache.size.width - small.width * LightScale) / 2).roundToInt(),
                        ((this@drawWithCache.size.height - small.height * LightScale) / 2).roundToInt(),
                    )
                }
            } else null
            onDrawBehind {
                val now = seconds.floatValue
                val logo = if (shown == LoadingStyle.Logo) glass?.logo(now, this.size, icon, traced, onLight) else null
                if (logo != null) {
                    if (glow != null) glass?.light(now, this.size, icon, traced, onLight)?.let { light ->
                        glow.record(small) { drawRect(light) }
                        drawLayer(glow)
                    }
                    drawRect(logo, corner, reach)
                    return@onDrawBehind
                }
                val brush = glass?.brush(if (shown == LoadingStyle.Logo) LoadingStyle.Pane else shown, now, this.size, one, two, onLight)
                if (brush != null) drawRect(brush) else with(picture) { draw(shown, now) }
            }
        },
    )
}

/**
 * The chosen loading animation in the middle of a page or a pane that has nothing to show yet.
 * It grows in after [QuickLoadMillis], so that a page which is there at once doesn't flash it.
 */
@Composable
internal fun PageLoading(modifier: Modifier = Modifier) {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(shown) { shown.animateTo(1f, tween(320, QuickLoadMillis, FastOutSlowInEasing)) }
    LoadingAnimation(
        modifier.graphicsLayer {
            alpha = shown.value
            // Its light reaches past its own place, where a layer would cut it off.
            compositingStrategy = CompositingStrategy.ModulateAlpha
            scaleX = 0.8f + 0.2f * shown.value
            scaleY = scaleX
        },
        56.dp,
        onPage = true,
    )
}

private const val QuickLoadMillis = 160

/** Light enough to be seen on dark artwork, or dark enough on a light page; [ink] is what can be read there. */
private fun Color.on(ink: Color): Color {
    val far = if (ink.luminance() > 0.5f) 0.55f - maxOf(red, green, blue) else luminance() - 0.45f
    return lerp(this, ink, far.coerceIn(0f, 0.55f) + 0.12f)
}

private const val Turn = (2 * PI).toFloat()

/** Points along the tail of a comet. */
private const val TailPoints = 26

private fun smooth(part: Float): Float = part.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

/** Up to 1 and a little past it, then back, as something with weight arrives. */
private fun arrive(part: Float): Float {
    val left = part.coerceIn(0f, 1f) - 1
    return 1 + 2.4f * left * left * left + 1.4f * left * left
}

/** Everything an animation needs that does not change from frame to frame. */
private class LoadingPicture(private val size: Size, private val first: Color, private val second: Color, private val ink: Color, private val ground: Color) {
    private val unit = size.minDimension
    private val middle = Offset(size.width / 2, size.height / 2)
    private val upright = Brush.verticalGradient(listOf(ink, first, second), 0f, size.height)
    private val slanted = Brush.linearGradient(listOf(first, second), Offset.Zero, Offset(size.width, size.height))

    /** A soft light around [Offset.Zero], one [unit] wide. */
    private val firstGlow = glow(first)
    private val secondGlow = glow(second)

    private fun glow(color: Color) = Brush.radialGradient(
        0f to color.copy(alpha = 0.60f), 0.35f to color.copy(alpha = 0.22f), 1f to color.copy(alpha = 0f),
        center = Offset.Zero, radius = unit / 2,
    )

    /** The play shape of the app's mark, rounded. */
    private val play = Path().apply {
        val r = unit * 0.36f
        val corners = List(3) { middle + Offset(-unit * 0.03f + r * cos(Turn * it / 3), r * sin(Turn * it / 3)) }
        corners.forEachIndexed { index, corner ->
            val before = corners[(index + 2) % 3]
            val after = corners[(index + 1) % 3]
            val from = corner + (before - corner) * 0.26f
            val to = corner + (after - corner) * 0.26f
            if (index == 0) moveTo(from.x, from.y) else lineTo(from.x, from.y)
            quadraticTo(corner.x, corner.y, to.x, to.y)
        }
        close()
    }
    private val outline = PathMeasure().apply { setPath(play, forceClosed = false) }
    private val drop = Path().apply { addOval(Rect(middle, unit * 0.40f)) }
    private val part = Path()
    private val tail = Array(TailPoints) { Offset.Zero }

    fun DrawScope.draw(style: LoadingStyle, t: Float) = when (style) {
        LoadingStyle.Logo, LoadingStyle.Pane, LoadingStyle.Theme -> pane(t)
        LoadingStyle.Ring -> ring(t)
        LoadingStyle.Liquid -> liquid(t)
        LoadingStyle.Tiles -> tiles(t)
        LoadingStyle.Bars -> bars(t)
        LoadingStyle.Orbit -> orbit(t)
        LoadingStyle.Reel -> reel(t)
        LoadingStyle.Line -> line(t)
    }

    private fun DrawScope.shine(light: Brush, at: Offset, wide: Float, alpha: Float) =
        translate(at.x, at.y) { scale(wide, Offset.Zero) { drawCircle(light, unit / 2, Offset.Zero, alpha = alpha) } }

    /** A light at the end of [way], which runs from 0 to 1, with a tail that thins out to nothing at its start. */
    private inline fun DrawScope.comet(color: Color, light: Brush, wide: Float, alpha: Float = 1f, way: (Float) -> Offset) {
        for (index in tail.indices) tail[index] = way(index / (TailPoints - 1f))
        val head = tail.last()
        shine(light, tail[TailPoints * 3 / 4], wide / unit * 6f, 0.45f * alpha)
        shine(light, head, wide / unit * 6f, 0.85f * alpha)
        tail(wide)
        drawPath(part, Brush.linearGradient(listOf(color, lerp(color, ink, 0.85f)), tail.first(), head), alpha = alpha)
    }

    /** Puts the shape of the tail, [wide] at its head, in [part]. */
    private fun tail(wide: Float) {
        part.rewind()
        for (index in 0 until 2 * TailPoints) {
            val forth = index < TailPoints
            val at = if (forth) index else 2 * TailPoints - 1 - index
            val along = tail[minOf(at + 1, TailPoints - 1)] - tail[maxOf(at - 1, 0)]
            val length = along.getDistance().coerceAtLeast(0.001f)
            val half = wide / 2 * (at / (TailPoints - 1f)).pow(0.8f) * (if (forth) 1 else -1)
            val edge = tail[at] + Offset(-along.y / length * half, along.x / length * half)
            if (index == 0) part.moveTo(edge.x, edge.y) else part.lineTo(edge.x, edge.y)
        }
        part.close()
        part.addOval(Rect(tail.last(), wide / 2))
    }

    /** Light runs around the mark, a sheen crosses its glass, and it breathes. */
    private fun DrawScope.pane(t: Float) {
        val breath = 0.5f - 0.5f * cos(t * Turn / 2.4f)
        shine(firstGlow, middle, 1.05f, 0.25f + 0.35f * breath)
        drawPath(play, slanted, alpha = 0.22f + 0.30f * breath)
        clipPath(play) {
            val sheen = size.width * (1.8f * smooth(t / 2.4f % 1f) - 0.4f)
            rotate(20f, middle) {
                drawRect(
                    Brush.horizontalGradient(listOf(ink.copy(alpha = 0f), ink.copy(alpha = 0.34f), ink.copy(alpha = 0f)), sheen - unit * 0.18f, sheen + unit * 0.18f),
                    Offset(sheen - unit * 0.18f, -unit * 0.2f), Size(unit * 0.36f, size.height + unit * 0.4f),
                )
            }
        }
        drawPath(play, ink, alpha = 0.20f, style = Stroke(unit * 0.014f))
        val whole = outline.length
        val head = (t / 1.8f + 0.05f * sin(t * Turn / 1.8f)) * whole
        val long = whole * (0.30f + 0.16f * breath)
        comet(first, firstGlow, unit * 0.060f) { outline.getPosition((head - long * (1 - it)).mod(whole)) }
        comet(second, secondGlow, unit * 0.034f, alpha = 0.75f) { outline.getPosition((head + whole / 2 - long * 0.6f * (1 - it)).mod(whole)) }
    }

    /** Two lights that chase each other around a ring of glass, and a small one inside that runs against them. */
    private fun DrawScope.ring(t: Float) {
        val r = unit * 0.37f
        drawCircle(ink, r, middle, alpha = 0.10f, style = Stroke(unit * 0.075f))
        drawCircle(ink, r * 0.62f, middle, alpha = 0.07f, style = Stroke(unit * 0.030f))
        // Quick on the way down, slow on the way up; the tail grows with the speed.
        val turn = t * 5.0f + 0.55f * sin(t * 5.0f)
        val long = 2.0f + 0.9f * cos(t * 5.0f)
        comet(second, secondGlow, unit * 0.030f, alpha = 0.85f) { around(r * 0.62f, -t * 3.6f + 1.5f * (1 - it)) }
        comet(first, firstGlow, unit * 0.075f) { around(r, turn - long * (1 - it)) }
        comet(second, secondGlow, unit * 0.045f, alpha = 0.80f) { around(r, turn + PI.toFloat() - long * 0.5f * (1 - it)) }
    }

    private fun around(r: Float, angle: Float) = middle + Offset(r * cos(angle), r * sin(angle))

    /** A drop of glass that fills, swings and bubbles. */
    private fun DrawScope.liquid(t: Float) {
        val r = unit * 0.40f
        shine(firstGlow, middle, 1.15f, 0.45f)
        drawPath(drop, ink, alpha = 0.08f)
        clipPath(drop) {
            val level = middle.y + r * (0.20f - 0.40f * sin(t * Turn / 3.2f))
            val tilt = 0.16f * sin(t * Turn / 1.9f)
            for (layer in 0..1) {
                part.rewind()
                val high = unit * (0.040f - 0.012f * layer)
                val speed = if (layer == 0) 2.6f else -3.1f
                part.moveTo(0f, size.height)
                for (step in 0..32) {
                    val x = size.width * step / 32f
                    val swing = (x - middle.x) * tilt * (if (layer == 0) 1f else -0.6f)
                    part.lineTo(x, level + swing - (1 - layer) * unit * 0.03f + high * sin(x / unit * 7.5f + t * speed + layer * 2))
                }
                part.lineTo(size.width, size.height)
                part.close()
                drawPath(part, if (layer == 0) second else first, alpha = if (layer == 0) 0.45f else 0.75f)
            }
            for (bubble in 0..3) {
                val way = (t / (1.7f + 0.35f * bubble) + bubble * 0.31f) % 1f
                val y = middle.y + r - (middle.y + r - level) * way
                val x = middle.x + r * (0.55f * sin(bubble * 2.3f) + 0.07f * sin(t * 4f + bubble))
                drawCircle(ink, unit * (0.014f + 0.006f * (bubble % 3)), Offset(x, y), alpha = 0.55f * sin(way * PI.toFloat()))
            }
        }
        drawCircle(ink, r, middle, alpha = 0.35f, style = Stroke(unit * 0.014f))
        for (index in tail.indices) tail[index] = around(r * 0.80f, 3.35f + 1.15f * index / (TailPoints - 1f))
        tail(unit * 0.042f)
        drawPath(part, ink, alpha = 0.70f)
    }

    /** Nine tiles that jump one after the other, corner to corner, and are round while they are up. */
    private fun DrawScope.tiles(t: Float) {
        val step = unit * 0.28f
        val side = unit * 0.225f
        for (row in 0..2) for (column in 0..2) {
            val beat = (t / 1.5f - (row + column) * 0.085f).mod(1f)
            val up = if (beat < 0.22f) arrive(beat / 0.22f) else 1 - smooth((beat - 0.22f) / 0.48f)
            val now = side * (0.70f + 0.34f * up)
            val at = middle + Offset((column - 1) * step, (row - 1) * step - unit * 0.030f * up)
            val color = lerp(first, second, (row + column) / 4f)
            shine(if (row + column < 2) firstGlow else secondGlow, at, 0.62f, 0.55f * up.coerceIn(0f, 1f))
            drawRoundRect(
                lerp(color, ink, 0.35f * up.coerceIn(0f, 1f)), at - Offset(now / 2, now / 2), Size(now, now), CornerRadius(now * (0.26f + 0.16f * up)),
                alpha = (0.24f + 0.76f * up).coerceIn(0f, 1f),
            )
        }
    }

    /** A wave that runs through seven bars, highest in the middle. */
    private fun DrawScope.bars(t: Float) {
        val wide = unit * 0.075f
        for (index in 0..6) {
            val far = abs(index - 3) / 3f
            val wave = 0.5f + 0.5f * sin(t * 5.2f - index * 0.85f)
            val slow = 0.75f + 0.25f * sin(t * 1.7f + index * 1.3f)
            val high = unit * (0.12f + (0.68f - 0.34f * far) * wave * wave * slow)
            val x = middle.x + (index - 3) * unit * 0.128f
            shine(if (index % 2 == 0) firstGlow else secondGlow, Offset(x, middle.y), 0.42f, 0.40f * wave)
            drawRoundRect(upright, Offset(x - wide / 2, middle.y - high / 2), Size(wide, high), CornerRadius(wide / 2), alpha = 0.55f + 0.45f * wave)
        }
    }

    /** Three lights on tilted paths around a bright middle, those behind it smaller and dimmer. */
    private fun DrawScope.orbit(t: Float) {
        val wide = Size(unit * 0.88f, unit * 0.30f)
        for (index in 0..2) rotate(60f * index, middle) {
            drawOval(ink, middle - Offset(wide.width / 2, wide.height / 2), wide, alpha = 0.13f, style = Stroke(unit * 0.010f))
        }
        shine(firstGlow, middle, 0.62f + 0.06f * sin(t * 3f), 1f)
        drawCircle(ink, unit * (0.060f + 0.007f * sin(t * 3f)), middle)
        for (index in 0..2) rotate(60f * index, middle) {
            val angle = t * (3.0f + 0.4f * index) + index * 2.1f
            val near = 0.5f + 0.5f * sin(angle)
            comet(if (index == 1) second else first, if (index == 1) secondGlow else firstGlow, unit * (0.040f + 0.035f * near), alpha = 0.50f + 0.50f * near) {
                val at = angle - 1.25f * (1 - it)
                middle + Offset(wide.width / 2 * cos(at), wide.height / 2 * sin(at))
            }
        }
    }

    /** A reel of film that turns in jerks, as a projector pulls it, under a light that stays where it is. */
    private fun DrawScope.reel(t: Float) {
        val jerks = t * 1.7f
        val part = jerks % 1f
        val r = unit * 0.41f
        shine(firstGlow, middle, 1.15f, 0.45f)
        drawCircle(slanted, r, middle, alpha = 0.50f)
        rotate(((jerks - part) + arrive(part / 0.6f)) * 72f % 360f, middle) {
            for (hole in 0..4) {
                val at = around(r * 0.58f, Turn * hole / 5 - Turn / 4)
                drawCircle(ground, r * 0.215f, at, alpha = 0.62f)
                if (hole == 0) shine(secondGlow, at, 0.34f, 1f)
                drawCircle(if (hole == 0) second else ink, r * 0.215f, at, alpha = if (hole == 0) 1f else 0.45f, style = Stroke(unit * 0.018f))
                drawCircle(ink, r * 0.035f, around(r * 0.86f, Turn * (hole + 0.5f) / 5 - Turn / 4), alpha = 0.5f)
            }
        }
        drawCircle(film, r, middle)
        drawCircle(ink, r, middle, alpha = 0.70f, style = Stroke(unit * 0.022f))
        drawCircle(ink, r * 0.11f, middle)
    }

    /** Light on the two sides of the reel, as on a record. */
    private val film = ink.copy(alpha = 0f).let { none ->
        val lit = ink.copy(alpha = 0.26f)
        Brush.sweepGradient(0f to none, 0.08f to none, 0.14f to lit, 0.20f to none, 0.58f to none, 0.64f to lit, 0.70f to none, 1f to none, center = middle)
    }

    /** A light that runs along a thin line, stretched while it is quick, and goes out at the end. */
    private fun DrawScope.line(t: Float) {
        val high = unit * 0.035f
        drawRoundRect(ink, Offset(0f, middle.y - high / 2), Size(size.width, high), CornerRadius(high / 2), alpha = 0.16f)
        val way = t / 1.4f % 1f
        val head = smooth(way / 0.8f)
        val from = smooth((way - 0.16f) / 0.8f)
        comet(first, firstGlow, unit * 0.055f, alpha = smooth(way / 0.15f) * smooth((1 - way) / 0.25f)) {
            Offset(size.width * (from + (head - from) * it), middle.y)
        }
    }
}
