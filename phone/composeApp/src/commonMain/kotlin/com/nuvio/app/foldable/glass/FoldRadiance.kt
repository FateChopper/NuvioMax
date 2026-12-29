package com.nuvio.app.foldable.glass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.IntSize
import kotlin.math.ceil

/** The light is worked out on a picture of the page this many times smaller: it has no detail, and 1 % of the pixels. */
internal const val RadianceShrink = 10

/** The brightest the light gets, as the luminance of white is 1. White words keep a contrast of 7 to 1 on it. */
internal const val RadianceMost = 0.10f

/**
 * Global illumination for a page: every picture on it is a lamp, and the page around it catches its light.
 *
 * The page is drawn small. For each point of that, rays go out in sixteen directions and gather the colour of what
 * they meet, less the farther it is and the more stands in the way. The result lies behind the content, over the page's
 * background, so nothing gets paler and text stays as readable as it was.
 */
internal const val RadianceShader = """
uniform shader page;
uniform float2 size;

const int Rays = 16;
const int Steps = 7;

half4 main(float2 at) {
    float3 light = float3(0.0);
    for (int ray = 0; ray < Rays; ray++) {
        float angle = 6.2831853 * (float(ray) + 0.5) / float(Rays);
        float2 way = float2(cos(angle), sin(angle));
        float open = 1.0;
        float reach = 1.5;
        for (int i = 0; i < Steps; i++) {
            float2 met = at + way * reach;
            if (met.x < 0.0 || met.y < 0.0 || met.x > size.x || met.y > size.y) break;
            float4 lamp = float4(page.eval(met));
            float bright = max(lamp.r, max(lamp.g, lamp.b));
            // A dark picture gives no light, and white text next to none: its colour counts for more than its brightness.
            float colour = bright - min(lamp.r, min(lamp.g, lamp.b));
            float power = smoothstep(0.10, 0.55, bright) * (0.35 + 0.65 * smoothstep(0.04, 0.30, colour));
            light += lamp.rgb * power * open * exp(-reach / 13.0);
            open *= 1.0 - 0.45 * lamp.a;
            reach *= 1.55;
        }
    }
    light *= 2.1 / float(Rays);
    // Rolls off instead of clipping where many lamps meet.
    light = light / (1.0 + light);
    // Never so bright that white words on it get hard to read.
    light *= min(1.0, sqrt($RadianceMost / max(dot(light * light, float3(0.2126, 0.7152, 0.0722)), 0.0001)));
    float cover = max(light.r, max(light.g, light.b));
    return half4(half3(light), half(cover));
}
"""

/** Shadows and reflections are worked out on a picture of the page this many times smaller. */
internal const val PolishShrink = 4

/**
 * What the page behind the content catches of it, ray by ray. One ray goes to a lamp above, and is stopped by what lies in
 * its way: a shadow, softer the farther it falls. Only pictures throw one: letters and buttons would streak the page. Another goes up from the polished page until it meets a picture, and
 * brings back what it sees there: a reflection, fainter the farther away. Letters and buttons are not mirrored.
 */
internal const val PolishShader = """
uniform shader page;
uniform float2 size;
// One dp in this picture.
uniform float unit;

float4 seen(float2 at) {
    if (at.x < 0.0 || at.y < 0.0 || at.x > size.x || at.y > size.y) return float4(0.0);
    return float4(page.eval(at));
}

// Whether a picture stands here: letters are too thin for one, and buttons too low.
float slab(float2 at) {
    float2 side = float2(5.0 * unit, 0.0);
    float whole = seen(at).a;
    for (int i = 1; i <= 4; i++) whole = min(whole, seen(at - float2(0.0, float(i) * 15.5 * unit)).a);
    float left = min(seen(at - side).a, seen(at - 2.0 * side).a);
    float right = min(seen(at + side).a, seen(at + 2.0 * side).a);
    return min(whole, max(left, right));
}

// Whether a picture stands here, whichever part of it this is: 62 dp of it above, below, or around.
float caster(float2 at) {
    float2 step = float2(0.0, 31.0 * unit);
    float2 side = float2(7.0 * unit, 0.0);
    float above = seen(at - step).a;
    float below = seen(at + step).a;
    float tall = max(min(above, below), max(min(above, seen(at - 2.0 * step).a), min(below, seen(at + 2.0 * step).a)));
    return min(min(seen(at).a, tall), max(seen(at - side).a, seen(at + side).a));
}

half4 main(float2 at) {
    // Nobody sees what lies under a picture.
    if (seen(at).a > 0.99) return half4(0.0);
    float2 lamp = normalize(float2(-0.40, -1.0)) * unit;
    float dark = 0.0;
    for (int i = 1; i <= 3; i++) {
        float far = float(i) * 12.0;
        if (caster(at + lamp * far) > 0.9) {
            float less = far - 12.0;
            for (int k = 0; k < 4; k++) {
                float middle = 0.5 * (less + far);
                if (seen(at + lamp * middle).a > 0.5) far = middle; else less = middle;
            }
            float left = 1.0 - far / 36.0;
            dark = 0.42 * left * left;
            break;
        }
    }
    float3 color = float3(0.0);
    float cover = dark;
    for (int i = 1; i <= 5; i++) {
        float up = float(i) * 10.0;
        if (slab(at - float2(0.0, up * unit)) > 0.9) {
            // Half the way, again and again, to find its edge.
            float less = up - 10.0;
            for (int k = 0; k < 3; k++) {
                float middle = 0.5 * (less + up);
                if (seen(at - float2(0.0, middle * unit)).a > 0.5) up = middle; else less = middle;
            }
            // The page is a rough mirror: it shows the colours of what stands on it, but no letters.
            float2 met = at - float2(0.0, (up * 2.4 + 6.0) * unit);
            float4 around = float4(0.0);
            for (int x = -2; x <= 2; x++) {
                for (int y = 0; y < 3; y++) around += seen(met + float2(float(x) * 7.0, -float(y) * 13.0) * unit);
            }
            float3 mirrored = around.rgb / max(around.a, 1.0);
            float strength = 0.45 * exp(-up / 24.0) * (1.0 - up / 50.0);
            color = mirrored * strength;
            cover = strength + dark * (1.0 - strength);
            break;
        }
    }
    return half4(half3(color), half(cover));
}
"""

/** The effect that turns a small picture of the page into the light it gives off; null where there are no shaders. */
internal expect fun radianceEffect(width: Float, height: Float): RenderEffect?

/** The effect that turns a small picture of the page into its shadows and reflections; null where there are no shaders. */
internal expect fun polishEffect(width: Float, height: Float, unit: Float): RenderEffect?

/** A page lit as a whole, with what in it paints a background of its own and is lit by itself. */
internal class RadianceScope {
    var inner by mutableIntStateOf(0)

    /** How many pinned headers clear what is under them; see [foldClearsPage]. */
    var headers by mutableIntStateOf(0)
}

internal val LocalRadianceScope = staticCompositionLocalOf<RadianceScope?> { null }

/** Whether pages are lit by what is on them. */
@Composable
private fun rememberRadianceOn(): Boolean {
    val lights by FoldGlassSettings.globalIllumination.collectAsState()
    val rays by FoldGlassSettings.rayTracing.collectAsState()
    return (lights || rays) && foldGlassSdkInt() >= FoldGlassLensSdk
}

/**
 * For a pinned header: takes away the rows that scroll under it, so that the page behind shows there with its light and
 * shadows. A header that painted the page over them would stand on it as a slab. Null where the page isn't lit.
 */
@Composable
internal fun Modifier.foldClearsPage(): Modifier? {
    val page = LocalRadianceScope.current
    if (page == null || !rememberRadianceOn()) return null
    DisposableEffect(page) {
        page.headers++
        onDispose { page.headers-- }
    }
    return drawBehind { drawRect(Color.Black, blendMode = BlendMode.Clear) }
}

/**
 * Lights what is behind this content with the content's own colours, and gives it the content's shadows and reflections,
 * each while the owner has it switched on. [whole] is given
 * for a page around others: it leaves the light to one inside it, whose background would hide it.
 */
@Composable
internal fun Modifier.foldRadiance(whole: RadianceScope? = null): Modifier {
    if (!rememberRadianceOn()) return this
    val lights by FoldGlassSettings.globalIllumination.collectAsState()
    val rays by FoldGlassSettings.rayTracing.collectAsState()
    val scope = whole ?: LocalRadianceScope.current
    val around = scope.takeIf { whole == null }
    DisposableEffect(around) {
        around?.let { it.inner++ }
        onDispose { around?.let { it.inner-- } }
    }
    val page = rememberGraphicsLayer()
    val light = rememberSmallPage(RadianceShrink) { width, height, _ -> radianceEffect(width, height) }
    val polish = rememberSmallPage(PolishShrink, ::polishEffect)
    light.layer.blendMode = BlendMode.Screen
    return drawWithContent {
        val inside = whole != null && whole.inner > 0
        val lit = lights && !inside && light.fits(size, density)
        // The first thing a phone goes without when frames come late.
        val polished = rays && !inside && !currentFoldGlassLensOff() && polish.fits(size, density)
        val cleared = (scope?.headers ?: 0) > 0
        if (!lit && !polished && !cleared) {
            drawContent()
            return@drawWithContent
        }
        // What a header clears is cleared from the page's own picture only.
        page.compositingStrategy = if (cleared) CompositingStrategy.Offscreen else CompositingStrategy.Auto
        page.record { this@drawWithContent.drawContent() }
        if (polished) with(polish) { draw(page) }
        if (lit) with(light) { draw(page) }
        drawLayer(page)
    }
}

@Composable
private fun rememberSmallPage(shrink: Int, make: (Float, Float, Float) -> RenderEffect?): SmallPage {
    val layer = rememberGraphicsLayer()
    return remember(layer) { SmallPage(layer, shrink, make) }
}

/** A page drawn [shrink] times smaller through the effect that [make] gives for a size, and then as large as the page again. */
private class SmallPage(val layer: GraphicsLayer, private val shrink: Int, private val make: (Float, Float, Float) -> RenderEffect?) {
    private var small = IntSize.Zero
    private var density = 0f

    /** Whether there is an effect for a page of [size]. It is made again only when that changes. */
    fun fits(size: Size, density: Float): Boolean {
        val next = IntSize(ceil(size.width / shrink).toInt(), ceil(size.height / shrink).toInt())
        if (next.width < 4 || next.height < 4) return false
        if (next != small || density != this.density) {
            small = next
            this.density = density
            layer.renderEffect = make(next.width.toFloat(), next.height.toFloat(), density / shrink)
        }
        return layer.renderEffect != null
    }

    fun DrawScope.draw(page: GraphicsLayer) {
        layer.record(size = small) { scale(1f / shrink, Offset.Zero) { drawLayer(page) } }
        scale(shrink.toFloat(), Offset.Zero) { drawLayer(layer) }
    }
}
