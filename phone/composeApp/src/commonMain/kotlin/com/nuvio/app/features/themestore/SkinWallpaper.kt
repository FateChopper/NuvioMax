package com.nuvio.app.features.themestore

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush

/**
 * The scenes worked out by the graphics chip for each pixel of the screen, however many it has: nothing is scaled up, and
 * every frame is a new picture. Each keeps its light low enough for white words anywhere on it (SkinWallpaperTest).
 */
internal interface WallpaperBrush {
    val brush: Brush
    fun set(window: Size, density: Float, live: SkinLive)
}

/** Null where the system has no shaders of this kind; [SkinScenePainter] then draws the scene with outlines. */
internal expect fun wallpaperBrush(scene: SkinScene, colors: SkinSceneColors): WallpaperBrush?

/** How much faster than the clock the scenes move, so that a page left alone is seen to live. */
internal const val WallpaperPace = 1.35f

internal val SkinScene.shader: String
    get() = WallpaperStart + when (this) {
        SkinScene.Ribbons, SkinScene.TwoRibbons -> RibbonsShader
        SkinScene.Stars -> StarsShader
        SkinScene.Motes -> AuroraShader
        SkinScene.Orbs -> OrbsShader
        SkinScene.Discs -> DiscsShader
        SkinScene.Shapes -> ShapesShader
        SkinScene.Beams -> BeamsShader
        SkinScene.Silk -> SilkShader
        SkinScene.Dots -> DotsShader
        SkinScene.Hills -> HillsShader
        SkinScene.Waves -> WavesShader
    }

private const val WallpaperStart = """
uniform float2 window;
uniform float density;
uniform float time;
uniform float2 tilt;
uniform float2 touched;
uniform float ripple;
uniform float since;
uniform float3 accent;
uniform float3 other;

float2 hash(float n) { return fract(sin(float2(n * 127.1, n * 311.7) + 0.7) * 43758.5453); }

// exp(x), which some drivers get wrong far below zero.
float fades(float x) { return exp(max(x, -60.0)); }

// How far a touch pushes what is at p, dying away with distance and time.
float push(float2 p) {
    float away = distance(p, touched) / density;
    return (1.0 - ripple) * fades(-1.8 * since - away / 220.0) * sin(9.0 * since - away / 60.0);
}

// Light on the page: never so bright that white words are hard to read, with a grain finer than one step of colour against bands.
half4 page(float3 light, float2 p) {
    float most = max(light.r, max(light.g, light.b)) + 0.0001;
    light *= 0.62 * (1.0 - fades(-most / 0.62)) / most;
    float grain = fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715)))) - 0.5;
    light = clamp(light + grain / 255.0, 0.0, 1.0);
    return half4(half3(light), half(max(light.r, max(light.g, light.b))));
}
"""

private const val RibbonsShader = """
uniform float mixed;
// Broad satin ribbons that turn over as they cross the page.
half4 main(float2 p) {
    float across = p.x / window.x;
    float down = p.y / window.y;
    float bend = push(p) * 26.0 * density / window.y + tilt.x * (across - 0.5) * 0.10;
    float3 light = accent * 0.10 * fades(-3.0 * length(float2(across - 0.80 - 0.10 * sin(time * 0.21), (down - 0.05) * window.y / window.x)))
        + other * 0.07 * fades(-3.4 * length(float2(across - 0.12 - 0.08 * sin(time * 0.17 + 2.0), (down - 0.92) * window.y / window.x)));
    for (int i = 0; i < 5; i++) {
        float n = float(i);
        float t = time * (0.20 + 0.035 * n);
        float middle = 0.16 + 0.17 * n
            + 0.085 * sin(across * (3.0 + 0.45 * n) + t + n * 1.9)
            + 0.035 * sin(across * (6.8 - 0.5 * n) - t * 1.4 + n * 2.6) + bend * (1.0 + 0.2 * n);
        float turn = across * (3.7 - 0.35 * n) - t * 0.9 + n * 2.2 + 0.6 * sin(across * 2.0 + t * 0.7);
        float face = cos(turn);
        float wide = 0.012 + 0.075 * abs(face);
        float v = (down - middle) / wide;
        float far = abs(v);
        float3 color = mix(accent, other, clamp(mixed * mod(n, 2.0) + (0.25 + 0.25 * sin(across * 4.0 + n + t)) * (1.0 - mixed), 0.0, 1.0));
        float edge = 0.75 * density / (wide * window.y);
        float inside = 1.0 - smoothstep(1.0 - edge, 1.0 + edge, far);
        // Satin: a soft gleam that slides over the cloth as it turns, and threads along it.
        float gleam = fades(-7.0 * (v - 0.75 * sin(turn)) * (v - 0.75 * sin(turn)));
        float thread = 0.93 + 0.07 * sin(v * 46.0 * (0.3 + abs(face)));
        float body = (0.10 + 0.42 * gleam * (0.35 + 0.65 * abs(face))) * thread * (face > 0.0 ? 1.0 : 0.62);
        float rim = fades(-abs(far - 1.0) * wide * window.y / (1.1 * density)) * 0.36;
        float halo = fades(-max(far - 1.0, 0.0) * wide * 26.0) * 0.045;
        light = light * (1.0 - 0.72 * inside) + color * (inside * body + halo) + mix(color, float3(1.0), 0.45) * rim * (0.4 + 0.6 * gleam);
    }
    return page(light, p);
}
"""

private const val StarsShader = """
// A nebula with three depths of stars before it.
float cloud(float2 q) {
    float sum = 0.0;
    float size = 0.5;
    for (int i = 0; i < 4; i++) {
        q = float2(0.8 * q.x - 0.6 * q.y, 0.6 * q.x + 0.8 * q.y) * 1.9;
        q += 0.55 * sin(q.yx * 1.3 + float(i) * 1.7);
        sum += size * sin(q.x) * sin(q.y);
        size *= 0.56;
    }
    return sum;
}

half4 main(float2 p) {
    float small = min(window.x, window.y);
    float2 q = p / small + tilt * float2(0.03, -0.03);
    float t = time * 0.022;
    float a = cloud(q * 0.8 + float2(t, -t * 0.6));
    float b = cloud(q * 1.1 + float2(-t * 0.7, t) + 4.0 + a * 0.35);
    float river = fades(-pow((q.y - 0.25 - 0.45 * q.x + 0.25 * a) * 1.7, 2.0));
    float3 light = accent * 0.34 * smoothstep(-0.25, 0.75, a) * (0.25 + river) + other * 0.42 * smoothstep(-0.1, 0.8, b) * (0.35 + river);
    light *= 0.50 * smoothstep(-0.55, 0.35, a - b * 0.7) * (0.45 + 0.55 * smoothstep(-0.2, 0.4, cloud(q * 2.3 + a * 0.6 - t)));
    for (int i = 0; i < 3; i++) {
        float n = float(i);
        float gap = (30.0 + 26.0 * n) * density;
        float2 at = (p + float2(tilt.x, -tilt.y) * density * (5.0 + 9.0 * n) + float2(time * density * (0.7 + 0.9 * n), 0.0)) / gap;
        float2 cell = floor(at);
        float2 h = hash(dot(mod(cell, 91.0), float2(1.0, 57.0)) + n * 13.0);
        float2 away = (fract(at) - 0.2 - 0.6 * h) * gap / density;
        float far = dot(away, away);
        float big = (0.55 + 0.30 * n) * (0.45 + h.y * h.y);
        float twinkle = 0.62 + 0.38 * sin(time * (0.9 + 2.1 * h.x) + h.y * 40.0);
        float there = step(0.42, h.x);
        light += there * twinkle * mix(float3(1.0), accent, 0.35 * h.y) * (1.1 * fades(-far / (big * big)) + 0.05 * fades(-far / (12.0 * big * big)));
    }
    return page(light, p);
}
"""

private const val AuroraShader = """
// Curtains of northern light. The motes are drawn over them.
half4 main(float2 p) {
    float across = p.x / min(window.x, window.y) + tilt.x * 0.05;
    float down = p.y / window.y - tilt.y * 0.02;
    float3 light = float3(0.0);
    float shove = push(p) * 0.05;
    for (int i = 0; i < 4; i++) {
        float n = float(i);
        float t = time * (0.11 + 0.025 * n);
        float x = across * (1.0 + 0.18 * n) + n * 1.37;
        x += 0.16 * sin(x * 2.3 + t * 1.6) + 0.07 * sin(x * 5.1 - t * 2.1) + shove;
        float foot = 0.40 + 0.15 * n + 0.10 * sin(x * 2.1 + t) + 0.045 * sin(x * 4.7 - t * 1.3);
        float up = foot - down;
        float rays = 0.55 + 0.25 * sin(x * 31.0 + t * 3.0 + 2.0 * sin(x * 7.0 - t)) + 0.20 * sin(x * 73.0 - t * 4.0 + 1.5 * sin(x * 11.0 + t));
        float tall = 0.16 + 0.10 * sin(x * 3.1 - t * 1.1);
        float curtain = smoothstep(-0.012, 0.018, up) * fades(-max(up, 0.0) / tall) * rays + 0.22 * fades(-abs(up) / 0.10);
        float strong = 0.5 + 0.5 * sin(x * 1.6 + t * 1.3 + n * 2.0);
        light += mix(accent, other, clamp(up / 0.30 + 0.15 * n, 0.0, 1.0)) * curtain * (0.10 + 0.24 * strong);
    }
    return page(light, p);
}
"""

private const val OrbsShader = """
// Drops of liquid glass that melt into each other, with light in them.
half4 main(float2 p) {
    float small = min(window.x, window.y);
    float field = 0.0;
    float2 slope = float2(0.0);
    float3 color = float3(0.0);
    float3 light = float3(0.0);
    float2 way = push(p) * 18.0 * density * normalize(p - touched + 0.01);
    for (int i = 0; i < 6; i++) {
        float n = float(i);
        float2 at = window * (0.5 + float2(0.47, 0.44) * sin(time * float2(0.19 - 0.018 * n, 0.15 + 0.012 * n) + float2(n * 1.7, n * 2.6)))
            + float2(tilt.x, -tilt.y) * small * (0.02 + 0.012 * n) + way;
        float size = small * (0.17 + 0.05 * mod(n * 3.0, 5.0) / 2.0);
        float2 to = (p - at) / size;
        float far = dot(to, to) + 0.08;
        float part = 0.42 / (far * far);
        float3 tone = mix(accent, other, mod(n, 2.0));
        field += part;
        slope -= to * part / far;
        color += tone * part;
        light += tone * 0.035 * fades(-far * 0.7);
    }
    color /= field;
    float inside = smoothstep(0.985, 1.015, field);
    float depth = clamp(1.0 - 1.0 / max(field, 0.001), 0.0, 1.0);
    float rim = 1.0 - depth;
    float2 out_ = -slope / max(length(slope), 0.0001);
    float lamp = max(dot(out_, normalize(float2(-0.6 + 0.4 * tilt.x, -0.8))), 0.0);
    float answer = max(dot(out_, normalize(float2(0.6, 0.8))), 0.0);
    float fresnel = rim * rim * rim * rim;
    float3 glass = color * (0.05 + 0.30 * fresnel + 0.10 * depth) + mix(color, float3(1.0), 0.55) * fresnel * fresnel * (1.3 * lamp * lamp * lamp + 0.5 * answer * answer)
        + color * 0.20 * answer * rim * depth * 2.0;
    return page(light + glass * inside, p);
}
"""

private const val DiscsShader = """
// Lights far out of focus, that rise slowly.
half4 main(float2 p) {
    float small = min(window.x, window.y);
    float3 light = other * 0.10 * (0.5 + 0.5 * sin(p.x / window.x * 3.0 + time * 0.13)) * p.y / window.y;
    for (int i = 0; i < 16; i++) {
        float n = float(i);
        float2 h = hash(n + 3.0);
        float near = fract(h.x * 7.31 + h.y);
        float size = small * (0.035 + 0.115 * near);
        float climb = window.y + size * 2.4;
        float2 at = float2(
            h.x * window.x + sin(time * (0.23 + 0.11 * h.y) + n) * 16.0 * density + tilt.x * size * 0.6,
            climb - mod(h.y * climb + time * (7.0 + 15.0 * near) * density, climb) - size * 1.2 - tilt.y * size * 0.4);
        float far = distance(p, at) / size;
        if (far > 1.25) continue;
        float edge = (1.0 + 26.0 * near * near) * density / size;
        float inside = 1.0 - smoothstep(1.0 - edge, 1.0, far);
        float shown = (0.55 + 0.45 * sin(time * (0.4 + 0.3 * h.x) + n * 2.0)) * smoothstep(-size, size, window.y - at.y);
        light += mix(accent, other, h.y) * inside * (0.055 + 0.075 * far * far * far * far) * (0.5 + shown);
    }
    return page(light, p);
}
"""

private const val ShapesShader = """
// Soft cookies that turn, raised a little and lit from above.
half4 main(float2 p) {
    float small = min(window.x, window.y);
    float3 light = float3(0.0);
    for (int i = 0; i < 5; i++) {
        float n = float(i);
        float2 place = i == 0 ? float2(0.92, 0.10) : i == 1 ? float2(0.04, 0.40) : i == 2 ? float2(0.86, 0.84) : i == 3 ? float2(0.44, 0.66) : float2(0.34, 0.06);
        float size = small * (i == 0 ? 0.36 : i == 1 ? 0.25 : i == 2 ? 0.34 : i == 3 ? 0.14 : 0.12);
        float bumps = i == 0 ? 9.0 : i == 1 ? 4.0 : i == 2 ? 12.0 : i == 3 ? 6.0 : 8.0;
        float2 to = p - place * window - float2(tilt.x, -tilt.y) * size * 0.16 - float2(0.0, sin(time * (0.33 - 0.04 * n) + n * 2.0) * 14.0 * density);
        float turn = time * (mod(n, 2.0) < 0.5 ? 0.085 : -0.065);
        float far = length(to);
        float angle = atan(to.y, to.x) + turn;
        float outline = size * (1.0 + (0.30 / (bumps + 1.0) + 0.035) * cos(angle * bumps) + 0.02 * sin(time * 0.9 + n)) + push(p) * 9.0 * density;
        float in_ = outline - far;
        float inside = smoothstep(-0.7 * density, 0.7 * density, in_);
        float2 out_ = to / max(far, 1.0);
        float lit = dot(out_, float2(-0.55, -0.83));
        float edge = fades(-max(in_, 0.0) / (16.0 * density));
        float3 color = mix(other, accent, 0.16 + 0.10 * n / 4.0);
        float3 face = color * (0.30 - 0.16 * dot(to, float2(0.4, 0.9)) / size) + mix(color, accent, 0.6) * edge * (0.07 + 0.34 * max(lit, 0.0));
        float shade = fades(-max(-in_, 0.0) / (22.0 * density)) * 0.35 * (1.0 - inside);
        light = light * (1.0 - max(inside, shade)) + face * inside;
    }
    return page(light, p);
}
"""

private const val BeamsShader = """
// Searchlights through drifting haze.
half4 main(float2 p) {
    float2 q = p / window.y;
    float wide = window.x / window.y;
    float t = time * 0.16;
    float haze = 0.62 + 0.20 * sin(q.x * 6.0 + t * 2.0 + 1.8 * sin(q.y * 4.0 - t)) + 0.18 * sin(q.y * 9.0 - t * 3.0 + 2.2 * sin(q.x * 5.0 + t * 1.4));
    float3 light = other * 0.10 * smoothstep(0.55, 1.05, q.y) * haze;
    for (int i = 0; i < 5; i++) {
        float n = float(i);
        float2 foot = float2(wide * (0.06 + 0.22 * n), 1.02);
        float lean = 0.40 * sin(time * (0.27 - 0.028 * n) + n * 2.1) + (n - 2.0) * 0.12 + tilt.x * 0.12;
        float2 way = float2(sin(lean), -cos(lean));
        float2 to = q - foot;
        float along = dot(to, way);
        float side = abs(to.x * way.y - to.y * way.x);
        float spread = 0.008 + 0.085 * max(along, 0.0);
        float beam = fades(-side * side / (spread * spread)) * smoothstep(0.0, 0.05, along) * fades(-along * 0.7);
        float core = fades(-side / (0.18 * spread)) * 0.5;
        float dust = 0.90 + 0.10 * sin(along * 23.0 - time * 0.9 + 2.0 * sin(along * 9.0 + n));
        light += mix(accent, other, mod(n, 2.0)) * beam * (0.52 + core * 0.6) * haze * dust;
        light += accent * 0.20 * fades(-dot(to, to) / 0.004);
    }
    return page(light, p);
}
"""

private const val SilkShader = """
// A sheet of silk that fills the page, folded and lit from the top left.
float fold(float2 q, float t) {
    q += 0.42 * sin(q.yx * float2(1.9, 1.5) + float2(t, -t * 0.8));
    q += 0.20 * sin(q.yx * float2(3.7, 3.1) + float2(-t * 1.2, t * 0.9) + 1.7);
    q += 0.13 * sin(q.yx * float2(6.1, 5.3) + float2(t * 1.5, -t) + 0.6);
    return sin(q.x * 1.9 + q.y * 3.4) + 0.46 * sin(q.x * 4.6 - q.y * 2.6 + t * 0.6) + 0.12 * sin(q.x * 8.0 + q.y * 9.5);
}

half4 main(float2 p) {
    float small = min(window.x, window.y);
    float2 q = (p - 0.5 * window) / small * 2.1 + tilt * float2(0.16, -0.16);
    float t = time * 0.17;
    float deep = push(p) * 0.22;
    float e = 0.012;
    float h = fold(q, t);
    float2 slope = float2(fold(q + float2(e, 0.0), t) - h, fold(q + float2(0.0, e), t) - h) / e + deep;
    float3 normal = normalize(float3(-slope * 0.42, 1.0));
    float diffuse = max(dot(normal, normalize(float3(-0.55 + 0.3 * tilt.x, -0.62, 0.55))), 0.0);
    float back = max(dot(normal, normalize(float3(0.70, 0.55, 0.45))), 0.0);
    float shine = diffuse * diffuse * diffuse;
    shine *= shine * shine;
    float3 light = mix(other, accent, 0.5 + 0.35 * h / 1.58) * (0.02 + 0.20 * diffuse) + other * 0.13 * back * back
        + mix(accent, float3(1.0), 0.5) * 0.30 * shine;
    return page(light * (0.60 + 0.22 * smoothstep(-1.4, 0.6, h)), p);
}
"""

private const val DotsShader = """
// A sheet of beads that swell where slow waves pass, and around a touch.
half4 main(float2 p) {
    float gap = 26.0 * density;
    float2 at = p - float2(tilt.x, -tilt.y) * 8.0 * density;
    float row = floor(at.y / gap);
    float shift = mod(row, 2.0) * 0.5;
    float2 middle = float2((floor(at.x / gap - shift) + 0.5 + shift) * gap, (row + 0.5) * gap);
    float2 u = middle / min(window.x, window.y);
    float wave = 0.5 + 0.25 * (sin(u.x * 5.2 + u.y * 3.1 - time * 0.62) + sin(u.y * 6.4 - u.x * 2.3 + time * 0.47 + 1.8 * sin(u.x * 2.0 + time * 0.2)));
    float swell = wave * wave * wave;
    float ring = (distance(middle, touched) - since * 420.0 * density) / (46.0 * density);
    swell = min(swell + (1.0 - ripple) * fades(-ring * ring), 1.25);
    float size = (1.3 + 8.6 * swell) * density;
    float2 to = (at - middle) / size;
    float far = length(to);
    float inside = 1.0 - smoothstep(1.0 - 1.2 * density / size, 1.0, far);
    float high = sqrt(max(1.0 - far * far, 0.0));
    float lit = max(dot(float3(to, high), normalize(float3(-0.5 + 0.3 * tilt.x, -0.7, 0.6))), 0.0);
    float3 color = mix(other, accent, clamp(swell * 1.1, 0.0, 1.0));
    float shine = lit * lit * lit * lit;
    float3 light = color * inside * (0.10 + (0.10 + 0.34 * lit) * min(swell * 1.6 + 0.25, 1.0)) + float3(1.0) * inside * 0.30 * shine * shine * shine * swell;
    light += other * 0.10 * wave * wave;
    return page(light, p);
}
"""

private const val HillsShader = """
uniform float3 sky;
uniform float3 ground;
// Mountains at dusk, range behind range, with mist in the valleys and a lake that mirrors the sun.
float range(float x, float n) {
    x = x * (1.0 + 0.10 * n) + n * 3.7;
    float a = sin(x * 2.3) + 0.5 * sin(x * 5.1 + 1.0) ;
    float b = abs(sin(x * 4.3 + 0.7 * sin(x * 2.0))) + 0.45 * abs(sin(x * 11.0 + 2.0)) + 0.20 * abs(sin(x * 23.0)) + 0.08 * sin(x * 61.0);
    return 0.45 * a - b;
}

half4 main(float2 p) {
    float small = min(window.x, window.y);
    float2 q = float2(p.x / small, p.y / window.y);
    float2 sun = float2(0.66 * window.x / small + tilt.x * 0.02, 0.30);
    float2 to = float2(q.x - sun.x, (q.y - sun.y) * window.y / small);
    float far = length(to);
    float3 color = mix(sky, mix(sky, other, 0.55), smoothstep(0.0, 0.46, q.y));
    color += other * (0.40 * fades(-far * 3.6) + 0.10 * fades(-far * 1.2));
    float disc = 1.0 - smoothstep(0.0720, 0.0720 + 1.4 / small, far);
    float open = 1.0;
    float streak = sin(q.x * 3.0 + time * 0.05 + 2.0 * sin(q.y * 9.0)) * sin(q.y * 34.0 + 2.0 * sin(q.x * 2.2 - time * 0.04));
    color += other * 0.07 * smoothstep(0.2, 1.0, streak) * (1.0 - smoothstep(0.2, 0.45, q.y));
    for (int i = 0; i < 4; i++) {
        float n = float(i);
        float x = q.x + tilt.x * 0.022 * (n + 1.0) + time * 0.0016 * (n + 1.0);
        float top = 0.47 + 0.085 * n + (0.040 + 0.004 * n) * range(x, n) + tilt.y * 0.005 * (n + 1.0);
        float under = q.y - top;
        float inside = smoothstep(-0.7 / window.y, 0.7 / window.y, under);
        float near = (n + 1.0) / 4.0;
        float3 rock = mix(mix(sky, other, 0.34 - 0.20 * near), ground, 0.30 + 0.55 * near);
        float mist = smoothstep(0.02, 0.17, under) * (0.5 + 0.5 * sin(q.x * 2.4 + time * 0.09 * (n + 1.0) + n * 2.0 + sin(q.x * 5.0 - time * 0.07)));
        rock += other * 0.16 * fades(-under * 90.0) * fades(-abs(q.x - sun.x) * 1.6);
        rock = mix(rock, mix(sky, other, 0.35), mist * 0.32 * (1.15 - near * 0.7));
        color = mix(color, rock, inside);
        open *= 1.0 - inside;
    }
    float shore = 0.80;
    float deep = (q.y - shore) / (1.0 - shore);
    if (deep > 0.0) {
        float wave = sin(q.y * 150.0 / (0.35 + deep) + time * 1.3 + 3.0 * sin(q.x * 6.0 + time * 0.5)) * sin(q.x * 14.0 / (0.3 + deep) - time * 0.7 + q.y * 60.0);
        float3 lake = mix(mix(sky, other, 0.22), ground, 0.35 + 0.65 * deep);
        float path = fades(-abs(q.x - sun.x + 0.02 * wave) / (0.05 + 0.16 * deep));
        lake += mix(other, float3(1.0), 0.3) * path * (0.10 + 0.26 * smoothstep(0.1, 0.9, wave)) * (1.0 - 0.5 * deep);
        lake += other * 0.035 * wave;
        lake += accent * 0.10 * abs(push(p));
        color = mix(color, lake, smoothstep(0.0, 0.03, deep));
    }
    // Dark enough for white words all over, but for the sun itself.
    color *= 0.54 - 0.12 * smoothstep(0.35, 0.0, abs(q.y - 0.42));
    color = mix(color, mix(other, float3(1.0), 0.35) * 0.62, 0.8 * disc * open);
    float grain = fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715)))) - 0.5;
    return half4(half3(clamp(color + grain / 255.0, 0.0, 1.0)), 1.0);
}
"""

private const val WavesShader = """
// Living water: swells with a bright crest, light that sinks into them, brighter on the side that faces it.
half4 main(float2 p) {
    float across = p.x / window.x;
    float shove = push(p) * 22.0 * density;
    float3 light = accent * 0.05 * (1.0 - p.y / window.y);
    for (int i = 0; i < 5; i++) {
        float n = float(i);
        float way = mod(n, 2.0) < 0.5 ? 1.0 : -1.0;
        float t = time * (0.30 + 0.07 * n) * way;
        float top = window.y * (0.24 + 0.145 * n);
        float high = window.y * (0.020 + 0.006 * n);
        float a = across * (4.2 + n * 0.9) + t * 2.0 + n * 1.4;
        float b = across * (9.0 - n) - t * 1.3 + n;
        float y = top + high * sin(a) + high * 0.6 * sin(b) + tilt.x * (across - 0.5) * window.y * (0.10 + 0.02 * n) + shove;
        // The side of a swell that faces the light is brighter.
        float face = 0.5 - 0.5 * (cos(a) * 0.7 + cos(b) * 0.5);
        float under = p.y - y;
        float inside = smoothstep(-0.7, 0.7, under);
        float sink = fades(-max(under, 0.0) / (0.11 * window.y));
        float3 color = mix(accent, other, 0.16 * n);
        light = light * (1.0 - 0.55 * inside) + color * inside * (0.025 + sink * (0.07 + 0.14 * face));
        float crest = fades(-abs(under) / (1.1 * density));
        light += mix(color, float3(1.0), 0.6) * crest * (0.18 + 0.40 * face);
        light += color * 0.10 * inside * fades(-max(under, 0.0) / (10.0 * density));
    }
    return page(light, p);
}
"""
