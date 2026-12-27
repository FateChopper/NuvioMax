package com.nuvio.app.features.themestore

import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.nativeCanvas

internal actual fun wallpaperBrush(scene: SkinScene): WallpaperBrush? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    return runCatching { Wallpaper(RuntimeShader(SoftLightShader), scene) }.onFailure { Log.w("SkinWallpaper", "No shader", it) }.getOrNull()
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class Wallpaper(private val shader: RuntimeShader, scene: SkinScene) : WallpaperBrush {
    // A preview or a captured frame may be a software bitmap even on Android 13+.
    override fun canDrawOn(canvas: Canvas): Boolean = canvas.nativeCanvas.isHardwareAccelerated

    override val brush = object : ShaderBrush() {
        override fun createShader(size: Size): Shader = shader
    }

    // Kept between the frames, so that none of them allocates. As arrays, because Robolectric loses single numbers.
    private val one = FloatArray(1)
    private val two = FloatArray(2)

    init {
        shader.setFloatUniform("lie", floatArrayOf(scene.across, scene.down, scene.size, scene.start))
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

    private var accent = Color.Unspecified
    private var other = Color.Unspecified
    private var setFor = Size.Unspecified
    private var setAt = 0f

    override fun set(window: Size, density: Float, live: SkinLive, accent: Color, other: Color) {
        if (window != setFor || density != setAt) {
            setFor = window
            setAt = density
            pair("window", window.width, window.height)
            number("density", density)
        }
        if (accent != this.accent || other != this.other) {
            this.accent = accent
            this.other = other
            color("accent", accent)
            color("other", other)
        }
        val ripple = live.ripple
        number("time", live.seconds)
        pair("tilt", live.tiltX, live.tiltY)
        number("ripple", ripple)
        if (ripple < 1f) {
            pair("touched", live.touched.x, live.touched.y)
            number("since", ripple * SkinLive.RippleSeconds)
        }
    }
}
