package com.nuvio.app.foldable.glass

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect

private var failed = false

internal actual fun radianceEffect(width: Float, height: Float): RenderEffect? {
    if (failed || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    return runCatching {
        val shader = RuntimeShader(RadianceShader).apply { setFloatUniform("size", width, height) }
        // Softened before, so that scrolling pictures don't flicker as they are made small, and after, so that no ray shows.
        val soft = AndroidRenderEffect.createBlurEffect(1.6f, 1.6f, Shader.TileMode.DECAL)
        val lit = AndroidRenderEffect.createChainEffect(AndroidRenderEffect.createRuntimeShaderEffect(shader, "page"), soft)
        AndroidRenderEffect.createChainEffect(AndroidRenderEffect.createBlurEffect(2.2f, 2.2f, Shader.TileMode.CLAMP), lit).asComposeRenderEffect()
    }.onFailure {
        // A driver that cannot build it leaves the page as it was.
        failed = true
        Log.w("FoldRadiance", "No page light", it)
    }.getOrNull()
}
