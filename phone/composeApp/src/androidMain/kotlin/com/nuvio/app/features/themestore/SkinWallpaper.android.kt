package com.nuvio.app.features.themestore

import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush

internal actual fun wallpaperBrush(scene: SkinScene, colors: SkinSceneColors): WallpaperBrush? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    // A driver that cannot build it gets the outlines.
    return runCatching { Wallpaper(RuntimeShader(scene.shader), scene, colors) }.onFailure { Log.w("SkinWallpaper", "No shader for $scene", it) }.getOrNull()
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class Wallpaper(private val shader: RuntimeShader, scene: SkinScene, colors: SkinSceneColors) : WallpaperBrush {
    override val brush = object : ShaderBrush() {
        override fun createShader(size: Size): Shader = shader
    }

    // Kept between the frames, so that none of them allocates. As arrays, because Robolectric loses single numbers.
    private val one = FloatArray(1)
    private val two = FloatArray(2)

    init {
        color("accent", colors.accent)
        color("other", colors.other)
        when (scene) {
            SkinScene.Ribbons -> number("mixed", 0f)
            SkinScene.TwoRibbons -> number("mixed", 1f)
            SkinScene.Hills -> {
                color("sky", colors.top)
                color("ground", colors.bottom)
            }
            else -> Unit
        }
    }

    private fun color(name: String, color: Color) = shader.setFloatUniform(name, floatArrayOf(color.red, color.green, color.blue))

    private fun number(name: String, value: Float) {
        one[0] = value
        shader.setFloatUniform(name, one)
    }

    private fun pair(name: String, x: Float, y: Float) {
        two[0] = x
        two[1] = y
        shader.setFloatUniform(name, two)
    }

    override fun set(window: Size, density: Float, live: SkinLive) {
        val ripple = live.ripple
        pair("window", window.width, window.height)
        number("density", density)
        number("time", live.seconds * WallpaperPace)
        pair("tilt", live.tiltX, live.tiltY)
        pair("touched", live.touched.x, live.touched.y)
        number("ripple", ripple)
        number("since", ripple * SkinLive.RippleSeconds)
    }
}
