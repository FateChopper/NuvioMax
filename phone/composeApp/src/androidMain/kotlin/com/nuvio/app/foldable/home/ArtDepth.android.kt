package com.nuvio.app.foldable.home

import android.graphics.BitmapShader
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.LayoutDirection
import com.nuvio.app.features.themestore.SkinLive

private const val DepthShader = """
uniform shader picture;
uniform shader depth;
uniform float2 size;
// Where the page's left top corner lies on the depth picture, and how much of it the page shows.
uniform float4 on;
uniform float2 eye;
uniform float2 lamp;
uniform float time;

half4 main(float2 p) {
    float2 scale = on.zw / size;
    // Nothing moves at the edges, so that nothing from outside comes in.
    float2 edge = smoothstep(float2(0.0), float2(0.18), min(p, size - p) / size);
    float hold = edge.x * edge.y;
    float near = depth.eval(on.xy + p * scale).r;
    float2 to = p - eye * (near - 0.3) * hold;
    near = depth.eval(on.xy + to * scale).r;
    to = p - eye * (near - 0.3) * hold;
    // What is far away, such as sky, smoke and water, flows a little.
    float2 at = to / size.y;
    float far = 1.0 - near;
    to += far * far * hold * 0.0045 * size.y * float2(sin(at.y * 11.0 + time * 0.62) + sin(at.x * 7.0 - time * 0.44), sin(at.x * 9.0 + time * 0.53));
    // One slow light over the picture. It only takes light away, so words on it stay as readable as they were.
    float2 away = (p - lamp) / max(size.x, size.y);
    float lit = exp(-3.2 * dot(away, away));
    half4 color = picture.eval(clamp(to, float2(0.5), size - 0.5));
    return half4(color.rgb * half(0.76 + 0.24 * lit), color.a);
}
"""

@Composable
internal actual fun Modifier.seenWithDepth(live: SkinLive, light: FoldArtLight?, placement: Alignment, zoom: Float): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || light == null) return this
    val lens = remember(light, placement, zoom) {
        runCatching { DepthLens(light, placement, zoom) }.onFailure { Log.w("ArtDepth", "No depth", it) }.getOrNull()
    } ?: return this
    return graphicsLayer {
        clip = true
        renderEffect = if (size.minDimension >= 1f) lens.effect(size, live).asComposeRenderEffect() else null
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class DepthLens(private val light: FoldArtLight, private val placement: Alignment, private val zoom: Float) {
    private val depth: ImageBitmap = light.depth
    private val shader = RuntimeShader(DepthShader).apply {
        val map = BitmapShader(depth.asAndroidBitmap(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        map.filterMode = BitmapShader.FILTER_MODE_LINEAR
        setInputShader("depth", map)
    }

    // As arrays, because Robolectric loses single numbers.
    private val one = FloatArray(1)
    private val two = FloatArray(2)
    private var setFor = Size.Unspecified

    private fun pair(name: String, x: Float, y: Float) {
        two[0] = x
        two[1] = y
        shader.setFloatUniform(name, two)
    }

    /** An effect keeps what was set when it was made, so there is a new one for each frame. */
    fun effect(size: Size, live: SkinLive): RenderEffect {
        if (size != setFor) {
            setFor = size
            pair("size", size.width, size.height)
            val seen = foldArtRegion(light.size, size, Rect(0f, 0f, size.width, size.height), placement, zoom, LayoutDirection.Ltr)
            shader.setFloatUniform("on", floatArrayOf(seen.left * depth.width, seen.top * depth.height, seen.width * depth.width, seen.height * depth.height))
        }
        val small = size.minDimension
        pair("eye", small * (0.050f * live.wave(13f) + 0.035f * live.tiltX), small * (0.032f * live.wave(17f, 0.8f) - 0.030f * live.tiltY))
        pair("lamp", size.width * (0.55f + 0.38f * live.wave(21f)), size.height * (0.30f + 0.18f * live.wave(17f, 1.2f)))
        one[0] = live.seconds
        shader.setFloatUniform("time", one)
        return RenderEffect.createRuntimeShaderEffect(shader, "picture")
    }
}
