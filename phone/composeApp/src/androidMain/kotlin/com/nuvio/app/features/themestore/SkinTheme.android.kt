package com.nuvio.app.features.themestore

import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import java.text.DateFormat
import java.util.Date

@Composable
internal actual fun SystemBarIcons(dark: Boolean) {
    val window = LocalActivity.current?.window ?: return
    LaunchedEffect(window, dark) {
        WindowCompat.getInsetsController(window, window.decorView).run {
            isAppearanceLightStatusBars = dark
            isAppearanceLightNavigationBars = dark
        }
    }
}

internal actual fun skinClockText(): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date())

/** Android's own tones: a number is how dark it is, from 0 (white) to 1000 (black). Text keeps at least six tones' distance. */
@Composable
internal actual fun devicePalettes(names: List<SkinPalette>): DevicePalettes? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val context = LocalContext.current
    // A new wallpaper changes the configuration.
    val configuration = LocalConfiguration.current
    return remember(context, configuration, names) {
        fun tone(id: Int) = Color(ContextCompat.getColor(context, id))
        val day = names.first { it.light }
        val night = names.first { !it.light }
        DevicePalettes(
            light = day.copy(
                background = tone(android.R.color.system_neutral1_10),
                surface = tone(android.R.color.system_neutral1_50),
                card = tone(android.R.color.system_neutral2_100),
                backgroundEnd = tone(android.R.color.system_neutral1_10),
                ink = tone(android.R.color.system_neutral1_900),
                inkSoft = tone(android.R.color.system_neutral2_700),
                accent = tone(android.R.color.system_accent1_600),
                onAccent = tone(android.R.color.system_accent1_0),
                accentAlt = tone(android.R.color.system_accent1_100),
                border = tone(android.R.color.system_neutral2_200),
            ),
            dark = night.copy(
                background = tone(android.R.color.system_neutral1_900),
                surface = lerp(tone(android.R.color.system_neutral1_900), tone(android.R.color.system_neutral1_800), 0.55f),
                card = tone(android.R.color.system_neutral2_800),
                backgroundEnd = tone(android.R.color.system_neutral1_900),
                ink = tone(android.R.color.system_neutral1_100),
                inkSoft = tone(android.R.color.system_neutral2_200),
                accent = tone(android.R.color.system_accent1_200),
                onAccent = tone(android.R.color.system_accent1_800),
                accentAlt = tone(android.R.color.system_accent1_700),
                border = tone(android.R.color.system_neutral2_700),
            ),
        )
    }
}
