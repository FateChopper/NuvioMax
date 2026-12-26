package com.nuvio.app.foldable.glass

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect

private var failed = false

/** A driver that cannot build an effect leaves the page as it was. */
private fun effect(make: () -> AndroidRenderEffect): RenderEffect? {
    if (failed || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    return runCatching { make().asComposeRenderEffect() }.onFailure {
        failed = true
        Log.w("FoldRadiance", "No page light", it)
    }.getOrNull()
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun shaderEffect(source: String, uniforms: RuntimeShader.() -> Unit): AndroidRenderEffect =
    AndroidRenderEffect.createRuntimeShaderEffect(RuntimeShader(source).apply(uniforms), "page")

internal actual fun radianceEffect(width: Float, height: Float): RenderEffect? = effect {
    // Softened before, so that scrolling pictures don't flicker as they are made small, and after, so that no ray shows.
    val soft = AndroidRenderEffect.createBlurEffect(1.6f, 1.6f, Shader.TileMode.DECAL)
    val lit = AndroidRenderEffect.createChainEffect(shaderEffect(RadianceShader) { setFloatUniform("size", width, height) }, soft)
    AndroidRenderEffect.createChainEffect(AndroidRenderEffect.createBlurEffect(2.2f, 2.2f, Shader.TileMode.CLAMP), lit)
}

internal actual fun polishEffect(width: Float, height: Float, unit: Float): RenderEffect? = effect {
    val traced = shaderEffect(PolishShader) {
        setFloatUniform("size", width, height)
        setFloatUniform("unit", unit)
    }
    // The page isn't a perfect mirror, and shadows have soft edges.
    AndroidRenderEffect.createChainEffect(AndroidRenderEffect.createBlurEffect(0.8f * unit, 0.8f * unit, Shader.TileMode.DECAL), traced)
}
