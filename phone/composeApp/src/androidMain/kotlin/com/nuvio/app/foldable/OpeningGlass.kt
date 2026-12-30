package com.nuvio.app.foldable

import android.content.res.Resources
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.nuvio.app.R
import com.nuvio.app.features.settings.AppIconOption
import com.nuvio.app.foldable.motion.MarkFrame

/** Shader times at which the glass rests: without any light passing over it, and as the light sets out. */
private const val AtRest = 9f
private const val LightSetsOut = 20.45f

/**
 * The glass mark in [icon]'s colours, drawn live by a shader, so it has the screen's own resolution and refresh rate. Null
 * keeps the still picture: the shader needs API 33, and a renderer that takes it.
 */
internal fun openingGlass(resources: Resources, icon: AppIconOption): OpeningGlass? {
    if (Build.VERSION.SDK_INT < 33) return null
    val glass = try {
        PaneOfGlass(resources, icon)
    } catch (error: IllegalArgumentException) {
        Log.w("NuvioFold", "Using the still logo on this renderer", error)
        return null
    }
    return { light ->
        Canvas(Modifier.fillMaxSize()) {
            val at = light()
            drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, glass.at(if (at <= 0f || at >= 1f) AtRest else LightSetsOut + at, size)) }
        }
    }
}

@RequiresApi(33)
private class PaneOfGlass(resources: Resources, icon: AppIconOption) {
    private val shader = RuntimeShader(resources.openRawResource(R.raw.nuvio_pane).bufferedReader().use { it.readText() })
    private val paint = Paint()

    init {
        shader.setFloatUniform("uColor", icon.glassColors.flatMap { rgb -> listOf(16, 8, 0).map { (rgb shr it and 0xFF) / 255f } }.toFloatArray())
    }

    /** The mark takes the same place as in the still launch symbol and in the system's start picture. */
    fun at(time: Float, size: Size): Paint {
        val logo = Rect(Offset.Zero, size)
        val unit = MarkFrame.Symbol.heightIn(logo) / UnitsTall
        val center = MarkFrame.Symbol.centerIn(logo)
        shader.setFloatUniform("uCenter", center.x + OpticalShift * unit, center.y)
        shader.setFloatUniform("uUnit", unit)
        shader.setFloatUniform("uTime", time)
        // Set again, as the paint keeps the uniforms it was given.
        paint.shader = shader
        return paint
    }

    private companion object {
        const val UnitsTall = 1.916f
        const val OpticalShift = 0.054f
    }
}

/** From the back of the glass to its tip. branding/render_assets.py reads these for the icons, so keep one line for each. */
internal val AppIconOption.glassColors: List<Int>
    get() = when (this) {
        AppIconOption.ORIGINAL -> listOf(0xA8EDFF, 0x45A3FF, 0x2945FF, 0x802BFF, 0xFF4580, 0xFF9E54)
        AppIconOption.ARCTIC_BLUE -> listOf(0xD6FBFF, 0x6FE6FF, 0x35B4FF, 0x2F7DF6, 0x3E52E8, 0x6F7BFF)
        AppIconOption.EMERALD -> listOf(0xD8FFE0, 0x86F7A6, 0x2FD37C, 0x12A884, 0x0A7F86, 0x35C6B0)
        AppIconOption.ROSE_GOLD -> listOf(0xFFE3EE, 0xFFABC8, 0xF07AA8, 0xC95BD6, 0xFF7F7A, 0xFFC08A)
        AppIconOption.COPPER -> listOf(0xFFE6CC, 0xFFBE85, 0xE58A4E, 0xB9512F, 0x8E2F2A, 0xE0693A)
        AppIconOption.GRAPHITE -> listOf(0xFFFFFF, 0xCFD3DA, 0x9CA2AD, 0x6A707B, 0x474C56, 0x8D939E)
        AppIconOption.GOLD -> listOf(0xFFF9DA, 0xFFE27A, 0xFFC233, 0xE0951A, 0xB56A12, 0xFFB43C)
    }
