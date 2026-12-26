// SPDX-License-Identifier: GPL-3.0-only
package com.nuvio.app

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.nuvio.app.core.ui.WideColor

internal fun attachWideColor(context: Context) {
    val preferences by lazy { context.getSharedPreferences("wide_color", Context.MODE_PRIVATE) }
    WideColor.attach({ preferences.getBoolean("on", false) }) { preferences.edit().putBoolean("on", it).apply() }
}

/**
 * Finds out what the screen the app is on can show, and draws the window in wide colour if it can and that is wanted.
 * Not while saving power, and never on a device with little memory.
 */
internal fun Activity.suitWideColor() {
    // Compose draws with wide colours from Android 10.
    val wide = Build.VERSION.SDK_INT >= 29 && resources.configuration.isScreenWideColorGamut &&
        getSystemService(ActivityManager::class.java)?.isLowRamDevice != true
    WideColor.available = wide
    val draw = wide && WideColor.on && getSystemService(PowerManager::class.java)?.isPowerSaveMode != true
    if (Build.VERSION.SDK_INT >= 26) {
        val mode = if (draw) ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT else ActivityInfo.COLOR_MODE_DEFAULT
        if (window.colorMode != mode) window.colorMode = mode
    }
    WideColor.drawn = draw
}

/** Follows the switch in the settings. */
@Composable
internal fun Activity.FollowWideColor() {
    val on = WideColor.on
    LaunchedEffect(on) { suitWideColor() }
}
