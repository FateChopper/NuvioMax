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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.IntSize
import kotlin.math.ceil

/** The light is worked out on a picture of the page this many times smaller: it has no detail, and 1 % of the pixels. */
internal const val RadianceShrink = 10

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
            light += lamp.rgb * power * open * exp(-reach / 9.0);
            open *= 1.0 - 0.45 * lamp.a;
            reach *= 1.55;
        }
    }
    light *= 0.62 / float(Rays);
    // Rolls off instead of clipping where many lamps meet.
    light = light / (1.0 + light);
    float cover = max(light.r, max(light.g, light.b));
    return half4(half3(light), half(cover));
}
"""

/** The effect that turns a small picture of the page into the light it gives off; null where there are no shaders. */
internal expect fun radianceEffect(width: Float, height: Float): RenderEffect?

/** A page lit as a whole, with what in it paints a background of its own and is lit by itself. */
internal class RadianceScope {
    var inner by mutableIntStateOf(0)
}

internal val LocalRadianceScope = staticCompositionLocalOf<RadianceScope?> { null }

/**
 * Lights what is behind this content with the content's own colours, while the owner has that switched on. [whole] is given
 * for a page around others: it leaves the light to one inside it, whose background would hide it.
 */
@Composable
internal fun Modifier.foldRadiance(whole: RadianceScope? = null): Modifier {
    val on by FoldGlassSettings.globalIllumination.collectAsState()
    if (!on || foldGlassSdkInt() < FoldGlassLensSdk) return this
    val around = if (whole == null) LocalRadianceScope.current else null
    DisposableEffect(around) {
        around?.let { it.inner++ }
        onDispose { around?.let { it.inner-- } }
    }
    val page = rememberGraphicsLayer()
    val small = rememberGraphicsLayer()
    val lamp = remember { RadianceLamp() }
    return drawWithContent {
        val effect = if (whole != null && whole.inner > 0) null else lamp.effectFor(size)
        if (effect == null) {
            drawContent()
            return@drawWithContent
        }
        page.record { this@drawWithContent.drawContent() }
        small.renderEffect = effect
        small.blendMode = BlendMode.Screen
        small.record(size = lamp.small) { scale(1f / RadianceShrink, Offset.Zero) { drawLayer(page) } }
        scale(RadianceShrink.toFloat(), Offset.Zero) { drawLayer(small) }
        drawLayer(page)
    }
}

/** The effect for one size of page, made again only when that changes. */
private class RadianceLamp {
    var small = IntSize.Zero
        private set
    private var effect: RenderEffect? = null

    fun effectFor(size: Size): RenderEffect? {
        val next = IntSize(ceil(size.width / RadianceShrink).toInt(), ceil(size.height / RadianceShrink).toInt())
        if (next.width < 4 || next.height < 4) return null
        if (next != small) {
            small = next
            effect = radianceEffect(next.width.toFloat(), next.height.toFloat())
        }
        return effect
    }
}
