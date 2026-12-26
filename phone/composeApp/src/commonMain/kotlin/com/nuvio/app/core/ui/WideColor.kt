// SPDX-License-Identifier: GPL-3.0-only
package com.nuvio.app.core.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import com.nuvio.app.features.themestore.SkinChoice
import com.nuvio.app.features.themestore.SkinPalette

/**
 * The accents of the theme in the richer colours of a screen that has them. Posters and films keep their own colours.
 *
 * Off until someone wants it, because a window in wide colour takes twice the memory to draw.
 */
internal object WideColor {
    /** Whether the screen the app is on now shows more than the usual colours. A foldable can have one that does and one that doesn't. */
    var available by mutableStateOf(false)
    private var stored = lazyOf(mutableStateOf(false))
    private var save: (Boolean) -> Unit = {}

    val on: Boolean get() = stored.value.value

    /** Whether the window draws in wide colour now. */
    var drawn by mutableStateOf(false)

    fun attach(saved: () -> Boolean, save: (Boolean) -> Unit) {
        this.save = save
        stored = lazy { mutableStateOf(saved()) }
    }

    fun change(on: Boolean) {
        stored.value.value = on
        save(on)
    }
}

/** The same amounts of red, green and blue, of the purer ones of a Display P3 screen. Greys stay as they are. */
internal fun Color.inWideColor(): Color =
    if (colorSpace == ColorSpaces.Srgb) Color(red, green, blue, alpha, ColorSpaces.DisplayP3) else this

internal fun ThemeColorPalette.inWideColor() = copy(
    secondary = secondary.inWideColor(),
    secondaryVariant = secondaryVariant.inWideColor(),
    accentGradient = accentGradient.map { it.inWideColor() },
    focusRing = focusRing.inWideColor(),
)

internal fun SkinChoice.inWideColor(): SkinChoice {
    fun SkinPalette.wide() = copy(accent = accent.inWideColor(), accentAlt = accentAlt.inWideColor())
    return copy(skin = skin.copy(palettes = skin.palettes.map { it.wide() }), palette = palette?.wide())
}
