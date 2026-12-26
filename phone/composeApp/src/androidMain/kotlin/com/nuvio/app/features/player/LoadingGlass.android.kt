package com.nuvio.app.features.player

import android.content.res.Resources
import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.platform.LocalResources
import com.nuvio.app.features.settings.AppIconOption
import com.nuvio.app.foldable.glassColors
import com.nuvio.app.R
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

// One for the whole app, so that nothing is read or built again for the next video.
private var shared: LoadingGlass? = null

@Composable
internal actual fun rememberLoadingGlass(): LoadingGlass? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    val resources = LocalResources.current
    return remember { shared ?: ShadedGlass(resources).also { shared = it } }
}

/** Each shader is built when it is first drawn. One that a driver can't build is null. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class ShadedGlass(private val resources: Resources) : LoadingGlass {
    private val shader by lazy(LazyThreadSafetyMode.NONE) { built { LoadingGlassShader } }
    private val mark by lazy(LazyThreadSafetyMode.NONE) { built { read(R.raw.nuvio_loading) + read(R.raw.nuvio_loading_glass) } }
    private val glow by lazy(LazyThreadSafetyMode.NONE) { built { read(R.raw.nuvio_loading) + read(R.raw.nuvio_loading_light) } }

    private fun built(source: () -> String) =
        runCatching { RuntimeShader(source()) }.onFailure { Log.w("LoadingGlass", "No loading glass", it) }.getOrNull()

    private fun read(file: Int) = resources.openRawResource(file).bufferedReader().use { it.readText() }

    private var tintOf: AppIconOption? = null
    private var tint = FloatArray(0)

    /** The colors of [icon], linear. */
    private fun tint(icon: AppIconOption): FloatArray {
        if (icon != tintOf) {
            tint = icon.glassColors.flatMap { rgb -> listOf(16, 8, 0).map { (rgb shr it and 0xFF) / 255f }.map { it * it } }.toFloatArray()
            tintOf = icon
        }
        return tint
    }

    override fun logo(seconds: Float, size: Size, icon: AppIconOption, traced: Boolean, onLight: Boolean): Brush? {
        val mark = mark ?: return null
        val pose = LogoPose(seconds)
        mark.place(pose, seconds, Offset(size.width / 2, size.height / 2), unit(size), icon, traced, onLight)
        mark.setFloatUniform("uTrace", if (traced) 1f else 0f)
        mark.setFloatUniform("uOne", pose.one)
        mark.setFloatUniform("uTwo", pose.two)
        mark.setFloatUniform("uPose", pose.lean)
        return mark.brush()
    }

    override fun light(seconds: Float, size: Size, icon: AppIconOption, traced: Boolean, onLight: Boolean): Brush? {
        val glow = glow ?: return null
        val center = Offset(ceil(size.width * LogoLight / LightScale) / 2, ceil(size.height * LogoLight / LightScale) / 2)
        glow.place(LogoPose(seconds), seconds, center, unit(size) / LightScale, icon, traced, onLight)
        return glow.brush()
    }

    /** The drops go around 1.28 units from the middle, and the light ends at 1.75. */
    private fun unit(size: Size) = size.minDimension / 2 * LogoLight / 1.75f

    private fun RuntimeShader.place(pose: LogoPose, seconds: Float, center: Offset, unit: Float, icon: AppIconOption, traced: Boolean, onLight: Boolean) {
        setFloatUniform("uCenter", center.x, center.y)
        setFloatUniform("uUnit", unit)
        setFloatUniform("uTime", seconds)
        setFloatUniform("uOnLight", if (onLight) 1f else 0f)
        setFloatUniform("uTint", tint(icon))
        setFloatUniform("uWave", pose.wave)
        // Painted flat, it doesn't lean.
        setFloatUniform("uLeft", if (traced) pose.seen(pose.one) else pose.one)
        setFloatUniform("uRight", if (traced) pose.seen(pose.two) else pose.two)
        setFloatUniform("uLay", if (traced) 1 / pose.lean[0] else 1f, if (traced) 1 / pose.lean[4] else 1f)
    }

    override fun brush(style: LoadingStyle, seconds: Float, size: Size, first: Color, second: Color, onLight: Boolean): Brush? {
        val shader = shader ?: return null
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("t", seconds)
        shader.setIntUniform("style", style.ordinal)
        shader.setFloatUniform("first", first.red, first.green, first.blue)
        shader.setFloatUniform("second", second.red, second.green, second.blue)
        shader.setFloatUniform("onLight", if (onLight) 1f else 0f)
        return shader.brush()
    }
}

/** Where everything of the mark is after [seconds]: the same for every pixel, so it is worked out once for a frame. */
private class LogoPose(seconds: Float) {
    /** The columns of the matrix that turns the eye around the mark. */
    val lean: FloatArray

    /** How far the brighter wave has come. */
    val wave = -1.7f + 3.8f * (seconds / 2.2f % 1f)

    /** The large drop leads, quicker on one side as if it fell; the small one is almost opposite. The radius is last. */
    val one = drop(seconds, 0f, 0.165f)
    val two = drop(seconds, 1f, 0.110f)

    init {
        val a = 0.26f * sin(seconds * 0.9f)
        val b = 0.14f * sin(seconds * 0.7f + 1f)
        lean = floatArrayOf(cos(a), 0f, sin(a), sin(a) * sin(b), cos(b), -cos(a) * sin(b), -sin(a) * cos(b), sin(b), cos(a) * cos(b))
    }

    private fun drop(seconds: Float, which: Float, radius: Float): FloatArray {
        val a = seconds * 2.1f + 0.45f * sin(seconds * 2.1f) + which * 3.4f
        val far = 1.06f + 0.06f * which
        return floatArrayOf(-0.072f + cos(a) * far, sin(a) * far, 0.16f * sin(a + 0.8f), radius)
    }

    /** A drop as the eye sees it. */
    fun seen(drop: FloatArray) = FloatArray(4) { i ->
        if (i == 3) drop[3] else drop[0] * lean[3 * i] + drop[1] * lean[3 * i + 1] + drop[2] * lean[3 * i + 2]
    }
}

/** A new one for every frame: one that stays the same keeps the uniforms of the first. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun RuntimeShader.brush(): Brush = object : ShaderBrush() {
    override fun createShader(size: Size) = this@brush
}

/** [LoadingStyle.ordinal] in the shader's words. */
private val Pane = LoadingStyle.Pane.ordinal
private val Ring = LoadingStyle.Ring.ordinal
private val Liquid = LoadingStyle.Liquid.ordinal
private val Tiles = LoadingStyle.Tiles.ordinal
private val Bars = LoadingStyle.Bars.ordinal
private val Orbit = LoadingStyle.Orbit.ordinal
private val Reel = LoadingStyle.Reel.ordinal

/**
 * One shape per style, given as the distance to its edge, so that drops which come near each other flow together. All
 * are made of the same glass: thick and clear in the middle, bent and bright at the rim, with the theme's two colors
 * moving as light inside it.
 */
private val LoadingGlassShader = """
uniform float2 size;
uniform float t;
uniform int style;
uniform float3 first;
uniform float3 second;
uniform float onLight;

const float Turn = 6.2831853;

float2 turned(float2 p, float a) { float c = cos(a); float s = sin(a); return float2(c * p.x + s * p.y, c * p.y - s * p.x); }
float2 around(float a, float r) { return float2(cos(a), sin(a)) * r; }

/** The nearer of two edges, which run into each other where they are closer than [k]. */
float join(float a, float b, float k) {
    float h = max(k - abs(a - b), 0.0) / k;
    return min(a, b) - h * h * k * 0.25;
}

float block(float2 p, float2 half_, float r) {
    float2 q = abs(p) - half_ + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

float play(float2 p, float r, float round_) {
    const float k = 1.7320508;
    float2 q = float2(abs(p.y) - r, p.x + r / k);
    if (q.x + k * q.y > 0.0) q = float2(q.x - k * q.y, -k * q.x - q.y) / 2.0;
    q.x -= clamp(q.x, -2.0 * r, 0.0);
    return -length(q) * sign(q.y) - round_;
}

float eased(float x) { x = clamp(x, 0.0, 1.0); return x * x * x * (x * (x * 6.0 - 15.0) + 10.0); }
/** Goes a little too far and settles, as something with weight does. */
float swung(float x) { x = clamp(x, 0.0, 1.0) - 1.0; return 1.0 + 2.2 * x * x * x + 1.2 * x * x; }

/** Where the leading drop is on its way around, quicker on one side as if it fell. */
float lead() { return t * 2.3 + 0.45 * sin(t * 2.3); }

float edge(float2 p) {
    if (style == $Pane) {
        float a = lead();
        // The body leans a little and swells where a drop melts into it.
        float2 q = turned(p, 0.07 * sin(t * 1.3)) + float2(0.035, 0.0);
        float swell = 0.010 * cos(2.0 * (atan(p.y, p.x) - a)) * smoothstep(0.05, 0.25, length(p)) + 0.006 * sin(t * 2.6);
        float body = play(q, 0.205, 0.082 + swell);
        float d = join(body, length(p - around(a, 0.378)) - 0.062, 0.12);
        return join(d, length(p - around(a + 3.4, 0.395)) - 0.044, 0.10);
    }
    if (style == $Ring) {
        // A swell runs along the ring and thins out behind, while a drop outside is taken up and let go.
        float a = lead();
        float r = length(p);
        float behind = mod(a - atan(p.y, p.x), Turn) / Turn;
        float swell = smoothstep(0.0, 0.14, behind) * pow(1.0 - behind, 2.2);
        float d = abs(r - 0.315) - 0.034 - 0.046 * swell;
        return join(d, length(p - around(-a * 0.7, 0.405 + 0.030 * sin(t * 2.1))) - 0.046, 0.10);
    }
    if (style == $Liquid) {
        float a = atan(p.y, p.x);
        return length(p) - 0.395 - 0.010 * sin(a * 3.0 + t * 2.2) - 0.008 * sin(a * 2.0 - t * 3.1);
    }
    if (style == $Tiles) {
        float beat = t / 1.7;
        float part = fract(beat);
        float2 q = turned(p, (floor(beat) + swung(part / 0.62)) * Turn / 4.0);
        // They melt into one as they turn, and part again.
        float apart = 0.176 - 0.070 * sin(clamp(part / 0.62, 0.0, 1.0) * Turn / 2.0);
        float d = 9.0;
        for (int i = 0; i < 4; i++) {
            float2 corner = float2(i == 0 || i == 3 ? -1.0 : 1.0, i < 2 ? -1.0 : 1.0);
            float pulse = 0.5 + 0.5 * sin(t * Turn / 1.7 - float(i) * Turn / 4.0);
            float h = 0.128 + 0.026 * pulse;
            d = join(d, block(q - corner * apart, float2(h), h * (0.60 + 0.38 * pulse)), 0.085);
        }
        return d;
    }
    if (style == $Bars) {
        float d = 9.0;
        for (int i = 0; i < 5; i++) {
            float n = float(i) - 2.0;
            float wave = 0.5 + 0.5 * sin(t * 4.6 - float(i) * 0.95);
            float h = 0.075 + (0.34 - 0.055 * abs(n)) * wave * wave * (0.80 + 0.20 * sin(t * 1.7 + float(i) * 1.9));
            d = join(d, block(p - float2(n * 0.182, 0.0), float2(0.071, h), 0.071), 0.075);
        }
        return d;
    }
    if (style == $Orbit) {
        float d = length(p) - 0.172 - 0.010 * sin(t * 3.0);
        for (int i = 0; i < 3; i++) {
            float n = float(i);
            float a = t * (2.2 + 0.35 * n) + n * 2.1;
            float r = 0.275 + 0.105 * sin(t * (1.5 + 0.2 * n) + n * 2.4);
            d = join(d, length(p - around(a, r)) - (0.088 - 0.014 * n), 0.17);
        }
        return d;
    }
    if (style == $Reel) {
        float beat = t * 1.5;
        float2 q = turned(p, (floor(beat) + swung(fract(beat) / 0.62)) * Turn / 5.0);
        float d = length(p) - 0.425;
        float holes = length(p) - 0.045;
        for (int i = 0; i < 5; i++) holes = min(holes, length(q - around(Turn * float(i) / 5.0 - Turn / 4.0, 0.245)) - 0.098);
        return -join(-d, holes, 0.05);
    }
    // Drops that shoot along a thread of glass, one behind the other, and are one where they turn back.
    float d = block(p, float2(0.46, 0.024), 0.024);
    for (int i = 0; i < 4; i++) {
        float n = float(i);
        float way = t / 1.25 - 0.075 * n;
        float x = eased(fract(way) / 0.90);
        if (mod(floor(way), 2.0) > 0.5) x = 1.0 - x;
        d = join(d, length(p - float2(0.70 * x - 0.35, 0.0)) - (0.094 - 0.016 * n), 0.085);
    }
    return d;
}

/** The light inside: both colors, and two brighter places that drift. The last value says how bright it is there. */
float4 inside(float2 p) {
    if (style == $Liquid) {
        float back = 0.030 * sin(p.x * 8.0 - t * 3.0) - p.x * 0.16 * sin(t * 1.9) - 0.035 - 0.10 * sin(t * 1.6);
        float front = 0.036 * sin(p.x * 7.0 + t * 2.6) + p.x * 0.22 * sin(t * 1.9) - 0.10 * sin(t * 1.6);
        float4 light = float4(mix(first, second, 0.5) * 0.8, 0.02);
        light = mix(light, float4(second, 0.26), smoothstep(-0.010, 0.010, p.y - back));
        float4 near = float4(mix(mix(first, float3(1.0), 0.15), second, smoothstep(0.02, 0.44, p.y - front)), 0.52 + 0.30 * smoothstep(0.0, 0.40, p.y - front));
        near.rgb += 0.35 * exp(-abs(p.y - front) * 60.0);
        light = mix(light, near, smoothstep(-0.008, 0.008, p.y - front));
        for (int i = 0; i < 4; i++) {
            float n = float(i);
            float way = fract(t / (1.6 + 0.3 * n) + n * 0.31);
            float2 at = float2(0.22 * sin(n * 2.3) + 0.03 * sin(t * 4.0 + n), mix(0.36, front, way));
            float d = length(p - at) - 0.016 - 0.006 * n;
            light.rgb += 0.55 * sin(way * Turn / 2.0) * (smoothstep(0.008, -0.004, d) - 0.6 * smoothstep(-0.002, -0.016, d));
        }
        return light;
    }
    float2 axis = around(t * 0.9, 1.0);
    float3 color = mix(first, second, smoothstep(-0.32, 0.32, dot(p, axis)));
    // The brighter place stays with the leading drop, which seems to carry the light.
    float2 one = p - around(style == $Pane || style == $Ring ? lead() : t * 1.9, style == $Ring ? 0.32 : 0.27);
    float2 two = p - around(-t * 1.4 + 2.0, 0.24);
    float bright = exp(-dot(one, one) * 17.0) + 0.55 * exp(-dot(two, two) * 24.0);
    return float4(color * (0.80 + 0.45 * bright) + 0.10 * bright, 0.13 + 0.72 * bright);
}

float2 slope(float2 p, float e) {
    return float2(edge(p + float2(e, 0.0)) - edge(p - float2(e, 0.0)), edge(p + float2(0.0, e)) - edge(p - float2(0.0, e))) / (2.0 * e);
}

half4 main(float2 at) {
    float unit = min(size.x, size.y);
    float2 p = (at - size * 0.5) / unit;
    float px = 1.0 / unit;
    float d = edge(p);
    // A lamp above and to the left that sways a little.
    float2 lamp = normalize(float2(-0.55, -0.85) + 0.22 * float2(sin(t * 1.3), cos(t * 1.1)));
    float fade = 1.0 - smoothstep(0.38, 0.50, length(p));
    float4 near = style == $Liquid ? float4(mix(first, second, 0.5), 0.6) : inside(p);
    // What comes through the glass gathers on the side away from the lamp.
    float through = exp(-max(edge(p + lamp * 0.055), 0.0) * 20.0);
    float lit = fade * (exp(-max(d, 0.0) * 22.0) * 0.16 + through * 0.26) * mix(1.0, 0.55, onLight) * (0.35 + 0.65 * near.a);
    float4 result = float4(near.rgb * lit, lit);
    float cover = smoothstep(0.75 * px, -0.75 * px, d);
    if (cover > 0.0) {
        float2 n = slope(p, 0.006);
        n /= max(length(n), 0.0001);
        // Taken over a wider place it dies down to nothing where the sides meet, which makes a dome of a roof.
        float2 round_ = slope(p, 0.040);
        // Thick and domed: the bend starts far from the edge and is steep only close to it.
        float band = style == $Liquid ? 0.24 : (style == $Pane ? 0.15 : 0.10);
        float rim = clamp(1.0 + d / band, 0.0, 1.0);
        float rise = sqrt(max(1.0 - rim * rim, 0.0));
        float bend = (1.0 - rise) * (style == $Liquid ? 0.20 : 0.24);
        // Red bends least and blue most, which splits the colors where the glass is steep.
        float split = style == $Liquid ? 0.08 : 0.22;
        float4 light = inside(p - round_ * bend);
        light.r = inside(p - round_ * bend * (1.0 - split)).r;
        light.b = inside(p - round_ * bend * (1.0 + split)).b;
        float facing = dot(n, lamp);
        float leaning = dot(round_, lamp);
        float3 up = normalize(float3(round_ * (0.35 + 0.65 * rim), rise + 0.10));
        // A hairline of light at the edge that is split like a prism, and a second, softer one that the far wall throws back.
        float3 deep = float3(d) + float3(-0.0035, 0.0, 0.0035);
        float3 hair = smoothstep(float3(-3.0 * px - 0.010), float3(-0.8 * px), deep);
        float along = 0.95 * pow(max(facing, 0.0), 1.6) + 0.70 * pow(max(-facing, 0.0), 2.4) + 0.10;
        float off = (d + band * 0.42) / (band * 0.20);
        float back = exp(-off * off) * (0.22 * pow(max(-leaning, 0.0), 2.0) + 0.10 * max(leaning, 0.0));
        float gloss = pow(max(dot(up, normalize(float3(lamp * 0.85, 0.62))), 0.0), 40.0) * 0.85;
        float sheen = 0.16 * (1.0 - smoothstep(-0.45, 0.30, dot(p, -lamp))) * rise;
        float3 white = clamp(hair * along + back + gloss + sheen * mix(1.0, 0.5, onLight), 0.0, 1.0);
        float shade = 0.24 * rim * rim * rim * max(-leaning, 0.0);
        float alpha = clamp(mix(0.08, 0.40, onLight) + 0.74 * light.a + 0.30 * rim * rim * rim, 0.0, 1.0);
        float3 color = mix(light.rgb * (1.0 - shade) * alpha, float3(1.0), white);
        alpha = mix(alpha, 1.0, max(white.r, max(white.g, white.b)));
        // On a light page a white edge is lost, so a thin dark one of the same color holds the shape.
        float hold = onLight * smoothstep(-2.2 * px - 0.006, -0.5 * px, d) * 0.70;
        color = mix(color, first * 0.55, hold);
        alpha = mix(alpha, 1.0, hold);
        result = mix(result, float4(color, alpha), cover);
    }
    return half4(clamp(result.rgb, 0.0, result.a), result.a);
}
"""
