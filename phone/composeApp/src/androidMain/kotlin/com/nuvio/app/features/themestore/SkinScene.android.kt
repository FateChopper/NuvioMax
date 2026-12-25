package com.nuvio.app.features.themestore

import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush

internal actual fun waterShader(): WaterBrush? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    // A driver that cannot build it gets the outlines.
    return runCatching { Water(RuntimeShader(WaterShader)) }.onFailure { Log.w("SkinScene", "No water shader", it) }.getOrNull()
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class Water(private val shader: RuntimeShader) : WaterBrush {
    override val brush = object : ShaderBrush() {
        override fun createShader(size: Size): Shader = shader
    }

    override fun set(window: Size, density: Float, live: SkinLive, color: Color) {
        shader.setFloatUniform("window", window.width, window.height)
        shader.setFloatUniform("density", density)
        shader.setFloatUniform("time", live.seconds)
        shader.setFloatUniform("tilt", live.tiltX)
        shader.setFloatUniform("touched", live.touched.x, live.touched.y)
        shader.setFloatUniform("ripple", live.ripple)
        shader.setFloatUniform("color", color.red, color.green, color.blue)
        shader.setFloatUniform("since", live.ripple * SkinLive.RippleSeconds)
    }
}
