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
    private val parts = WallpaperParts(scene, colors.accent, colors.other)

    init {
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
            parts.accent = accent
            parts.other = other
        }
        // Read once: every read of the live values is a snapshot lookup.
        val time = live.seconds * WallpaperPace
        val tiltX = live.tiltX
        val tiltY = live.tiltY
        val ripple = live.ripple
        number("time", time)
        pair("tilt", tiltX, tiltY)
        number("ripple", ripple)
        if (ripple < 1f) {
            pair("touched", live.touched.x, live.touched.y)
            number("since", ripple * SkinLive.RippleSeconds)
        }
        parts.move(window, density, time, tiltX, tiltY)
        parts.places?.let { shader.setFloatUniform("parts", it) }
        parts.tints?.let { shader.setFloatUniform("tints", it) }
        parts.forms?.let { shader.setFloatUniform("forms", it) }
    }
}
