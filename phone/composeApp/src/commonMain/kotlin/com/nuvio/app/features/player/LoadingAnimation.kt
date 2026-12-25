package com.nuvio.app.features.player

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.features.themestore.LocalSkin
import com.nuvio.app.features.themestore.Skin
import com.nuvio.app.features.themestore.SkinGroup
import com.nuvio.app.features.themestore.Skins
import com.nuvio.app.foldable.glass.readFoldDeviceRecord
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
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
import nuvio.composeapp.generated.resources.loading_style_orbit
import nuvio.composeapp.generated.resources.loading_style_pane
import nuvio.composeapp.generated.resources.loading_style_reel
import nuvio.composeapp.generated.resources.loading_style_ring
import nuvio.composeapp.generated.resources.loading_style_theme
import nuvio.composeapp.generated.resources.loading_style_tiles
import org.jetbrains.compose.resources.StringResource

/** What moves while a video opens. [Theme] is the one that suits the theme in use. */
internal enum class LoadingStyle(val key: String, val label: StringResource) {
    Theme("theme", Res.string.loading_style_theme),
    Pane("pane", Res.string.loading_style_pane),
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
        MutableStateFlow(LoadingStyle.entries.firstOrNull { it.key == saved } ?: LoadingStyle.Theme)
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
    Spacer(
        modifier.size(size).drawWithCache {
            val picture = LoadingPicture(this.size, first.on(ink), second.on(ink), ink, ground)
            onDrawBehind { with(picture) { draw(shown, seconds.floatValue) } }
        },
    )
}

/** The chosen loading animation in the middle of a page or a pane that has nothing to show yet. */
@Composable
internal fun PageLoading(modifier: Modifier = Modifier) = LoadingAnimation(modifier, 56.dp, onPage = true)

/** Light enough to be seen on dark artwork, or dark enough on a light page; [ink] is what can be read there. */
private fun Color.on(ink: Color): Color {
    val far = if (ink.luminance() > 0.5f) 0.55f - maxOf(red, green, blue) else luminance() - 0.45f
    return lerp(this, ink, far.coerceIn(0f, 0.55f) + 0.12f)
}

private const val Turn = (2 * PI).toFloat()

/** Everything an animation needs that does not change from frame to frame. */
private class LoadingPicture(private val size: Size, private val first: Color, private val second: Color, private val ink: Color, private val ground: Color) {
    private val unit = size.minDimension
    private val middle = Offset(size.width / 2, size.height / 2)
    private val sweep = Brush.sweepGradient(0.36f to first.copy(alpha = 0f), 0.60f to second, 0.85f to first, 1f to ink, center = middle)
    private val upright = Brush.verticalGradient(listOf(ink, first, second), 0f, size.height)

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

    fun DrawScope.draw(style: LoadingStyle, t: Float) = when (style) {
        LoadingStyle.Pane, LoadingStyle.Theme -> pane(t)
        LoadingStyle.Ring -> ring(t)
        LoadingStyle.Liquid -> liquid(t)
        LoadingStyle.Tiles -> tiles(t)
        LoadingStyle.Bars -> bars(t)
        LoadingStyle.Orbit -> orbit(t)
        LoadingStyle.Reel -> reel(t)
        LoadingStyle.Line -> line(t)
    }

    /** Light runs around the mark, which fills with colour and empties again. */
    private fun DrawScope.pane(t: Float) {
        val breath = 0.5f - 0.5f * cos(t * Turn / 2.4f)
        drawPath(play, Brush.linearGradient(listOf(first, second), Offset(0f, 0f), Offset(size.width, size.height)), alpha = 0.10f + 0.34f * breath)
        drawPath(play, ink, alpha = 0.16f, style = Stroke(unit * 0.018f))
        val whole = outline.length
        val head = (t / 1.6f % 1f) * whole
        val long = whole * (0.18f + 0.20f * breath)
        for ((width, alpha) in LightWidths) {
            part.rewind()
            outline.getSegment((head - long).coerceAtLeast(0f), head, part, true)
            if (head < long) outline.getSegment(whole + head - long, whole, part, true)
            drawPath(part, upright, alpha = alpha, style = Stroke(unit * width, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    /** A ring of glass with two lights that chase each other through it. */
    private fun DrawScope.ring(t: Float) {
        val r = unit * 0.36f
        val wide = unit * 0.11f
        drawCircle(ink, r, middle, alpha = 0.12f, style = Stroke(wide))
        drawCircle(ink, r + wide / 2, middle, alpha = 0.22f, style = Stroke(unit * 0.012f))
        drawCircle(ink, r - wide / 2, middle, alpha = 0.10f, style = Stroke(unit * 0.012f))
        // Quick on the way down, slow on the way up.
        rotate((t * 300f + 34f * sin(t * 300f / 360f * Turn)) % 360f, middle) {
            drawArc(sweep, 130f, 230f, false, middle - Offset(r, r), Size(2 * r, 2 * r), style = Stroke(wide * 0.62f, cap = StrokeCap.Butt))
            drawCircle(ink, wide * 0.31f, middle + Offset(r, 0f))
            drawCircle(first, wide * 0.85f, middle + Offset(r, 0f), alpha = 0.28f)
        }
    }

    /** A drop of glass that fills and swings. */
    private fun DrawScope.liquid(t: Float) {
        val r = unit * 0.40f
        drawPath(drop, ink, alpha = 0.10f)
        clipPath(drop) {
            val level = middle.y + r * (0.30f - 0.55f * sin(t * Turn / 3.2f))
            for (layer in 0..1) {
                part.rewind()
                val high = unit * (0.05f - 0.015f * layer)
                val speed = if (layer == 0) 2.6f else -2.1f
                part.moveTo(0f, size.height)
                for (step in 0..24) {
                    val x = size.width * step / 24f
                    part.lineTo(x, level - layer * unit * 0.02f + high * sin(x / unit * 7.5f + t * speed + layer))
                }
                part.lineTo(size.width, size.height)
                part.close()
                drawPath(part, if (layer == 0) second else first, alpha = if (layer == 0) 0.55f else 0.70f)
            }
        }
        drawPath(drop, ink, alpha = 0.55f, style = Stroke(unit * 0.018f))
        drawArc(ink, 200f, 62f, false, middle - Offset(r, r) * 0.80f, Size(r, r) * 1.60f, alpha = 0.75f, style = Stroke(unit * 0.035f, cap = StrokeCap.Round))
    }

    /** Nine tiles that jump one after the other, corner to corner. */
    private fun DrawScope.tiles(t: Float) {
        val step = unit * 0.27f
        val side = unit * 0.215f
        for (row in 0..2) for (column in 0..2) {
            val beat = (t / 1.25f - (row + column) * 0.09f) % 1f
            val up = if (beat < 0f) 0f else (sin((beat / 0.5f).coerceIn(0f, 1f) * PI)).toFloat()
            val now = side * (0.72f + 0.34f * up)
            val at = middle + Offset((column - 1) * step, (row - 1) * step - unit * 0.035f * up)
            drawRoundRect(
                lerp(first, second, (row + column) / 4f), at - Offset(now / 2, now / 2), Size(now, now), CornerRadius(now * 0.28f),
                alpha = 0.30f + 0.70f * up,
            )
        }
    }

    private fun DrawScope.bars(t: Float) {
        val wide = unit * 0.10f
        for (index in 0..4) {
            val high = unit * (0.20f + 0.52f * abs(sin(t * 3.4f + index * 0.75f) * (0.72f + 0.28f * sin(t * 1.7f + index * 2.1f))))
            val x = middle.x + (index - 2) * unit * 0.17f
            drawRoundRect(upright, Offset(x - wide / 2, middle.y - high / 2), Size(wide, high), CornerRadius(wide / 2))
        }
    }

    /** Three lights on tilted paths around a bright middle, those behind it smaller and dimmer. */
    private fun DrawScope.orbit(t: Float) {
        drawCircle(first, unit * 0.13f, middle, alpha = 0.25f)
        drawCircle(ink, unit * (0.065f + 0.008f * sin(t * 4f)), middle)
        for (index in 0..2) rotate(60f * index, middle) {
            val wide = Size(unit * 0.86f, unit * 0.30f)
            drawOval(ink, middle - Offset(wide.width / 2, wide.height / 2), wide, alpha = 0.16f, style = Stroke(unit * 0.010f))
            for (tail in 6 downTo 0) {
                val angle = t * (2.9f + 0.45f * index) + index * 2.1f - tail * 0.09f
                val near = 0.5f + 0.5f * sin(angle)
                val at = middle + Offset(wide.width / 2 * cos(angle), wide.height / 2 * sin(angle))
                drawCircle(if (index == 1) second else first, unit * (0.026f + 0.030f * near) * (1f - tail * 0.10f), at, alpha = (0.45f + 0.55f * near) * (1f - tail / 7.5f))
            }
        }
    }

    /** A reel of film that turns in jerks, as a projector pulls it. */
    private fun DrawScope.reel(t: Float) {
        val jerks = t * 2.2f
        val part = jerks % 1f
        val eased = (part / 0.45f).coerceAtMost(1f).let { it * it * (3 - 2 * it) }
        val r = unit * 0.41f
        rotate(((jerks - part) + eased) * 72f % 360f, middle) {
            drawCircle(Brush.linearGradient(listOf(first, second), middle - Offset(r, r), middle + Offset(r, r)), r, middle, alpha = 0.35f)
            drawCircle(ink, r, middle, alpha = 0.85f, style = Stroke(unit * 0.035f))
            for (hole in 0..4) {
                val angle = Turn * hole / 5 - Turn / 4
                val at = middle + Offset(cos(angle), sin(angle)) * (r * 0.58f)
                drawCircle(ground, r * 0.215f, at, alpha = 0.55f)
                drawCircle(if (hole == 0) second else ink, r * 0.215f, at, alpha = if (hole == 0) 1f else 0.7f, style = Stroke(unit * 0.022f))
            }
            drawCircle(ink, r * 0.12f, middle)
        }
    }

    private fun DrawScope.line(t: Float) {
        val high = unit * 0.045f
        val round = CornerRadius(high / 2)
        val top = middle.y - high / 2
        drawRoundRect(ink, Offset(0f, top), Size(size.width, high), round, alpha = 0.18f)
        val way = (t / 1.3f % 1f).let { it * it * (3 - 2 * it) }
        val light = size.width * 0.40f
        val from = (-light + (size.width + light) * way).coerceAtLeast(0f)
        val to = ((size.width + light) * way).coerceAtMost(size.width)
        if (to > from) drawRoundRect(ink, Offset(from, top), Size(to - from, high), round, alpha = 0.9f)
    }

    private companion object {
        /** A thin bright line inside two wide faint ones: a glow without a blur. */
        val LightWidths = listOf(0.15f to 0.14f, 0.09f to 0.30f, 0.045f to 1f)
    }
}
