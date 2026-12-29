package com.nuvio.app.features.themestore

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color

/**
 * The light behind a page, worked out by the graphics chip for each pixel of the screen: nothing is scaled up, and every
 * frame is a new picture. It stays low enough for white words anywhere on it (SkinWallpaperTest).
 */
internal interface WallpaperBrush {
    val brush: Brush
    fun canDrawOn(canvas: Canvas): Boolean
    fun set(window: Size, density: Float, live: SkinLive, accent: Color, other: Color)
}

/** Null where the system has no shaders of this kind; [SkinScenePainter] then draws a few soft lights instead. */
internal expect fun wallpaperBrush(scene: SkinScene): WallpaperBrush?

/**
 * Two broad lights that fold into each other, one far and one near. Nothing in it has an edge, so it never competes with the
 * posters over it, and all of it is always on the move.
 */
internal const val SoftLightShader = """
uniform float2 window;
uniform float density;
uniform float time;
uniform float2 tilt;
uniform float2 touched;
uniform float ripple;
uniform float since;
uniform float3 accent;
uniform float3 other;
// Which way the light lies, how much of it fits on the page, and where it begins.
uniform float4 lie;

// exp(x), which some drivers get wrong far below zero.
float fades(float x) { return exp(max(x, -60.0)); }

float2 folded(float2 q, float t) {
    q += 0.34 * sin(q.yx * float2(1.7, 1.3) + float2(t, -0.8 * t));
    return q + 0.20 * sin(q.yx * float2(2.9, 2.3) + float2(-1.3 * t, t) + 1.7);
}

float swell(float2 q, float2 way, float t) {
    float s = 0.5 + 0.5 * sin(dot(q, way) + t);
    return s * s;
}

half4 main(float2 p) {
    float2 q = p / min(window.x, window.y);
    if (ripple < 1.0) {
        // A touch sends one soft wave through it.
        float away = distance(p, touched) / density;
        q += 0.06 * (1.0 - ripple) * fades(-away / 220.0) * sin(9.0 * since - away / 60.0);
    }
    float t = time * 0.30;
    // The near one leans further with the device.
    float2 far = folded(q * lie.z + tilt * float2(0.03, -0.03) + lie.w, t * 0.7);
    float2 near = folded(q * lie.z * 0.8 + tilt * float2(0.10, -0.10) - lie.w, -t);
    float3 light = accent * 0.19 * swell(far, lie.xy, t) + other * 0.15 * swell(near, float2(-lie.y, lie.x) * 0.8 + lie.xy * 0.4, 2.0 - 1.2 * t);
    // Most of it is at the top, where there are few words.
    light *= 1.0 - 0.45 * smoothstep(0.1, 0.9, p.y / window.y);
    float most = max(light.r, max(light.g, light.b));
    // A grain finer than one step of colour, against bands.
    float grain = fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715)))) - 0.5;
    light = clamp(light + grain / 255.0, 0.0, 1.0);
    return half4(half3(light), half(max(most, max(light.r, max(light.g, light.b)))));
}
"""
