package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.nuvio.app.features.settings.AppIconOption

/** The loading animations as liquid glass, where the device can work a shader. Null where one can't be built. */
internal interface LoadingGlass {
    fun brush(style: LoadingStyle, seconds: Float, size: Size, first: Color, second: Color, onLight: Boolean): Brush?

    /** The app's mark in the colors of [icon], in the middle of [size]. [traced] follows every ray through the glass. */
    fun logo(seconds: Float, size: Size, icon: AppIconOption, traced: Boolean, onLight: Boolean): Brush?

    /** The light that [logo] lets fall on what is around it, to go behind it. */
    fun light(seconds: Float, size: Size, icon: AppIconOption, traced: Boolean, onLight: Boolean): Brush?
}

/** Null where they are drawn flat. */
@Composable
internal expect fun rememberLoadingGlass(): LoadingGlass?

/** How far the light of the mark reaches, in sizes of the mark. */
internal const val LogoLight = 1.36f

/** The light is soft: it is drawn this many times smaller than it is shown, for a sixteenth of the work. */
internal const val LightScale = 4
