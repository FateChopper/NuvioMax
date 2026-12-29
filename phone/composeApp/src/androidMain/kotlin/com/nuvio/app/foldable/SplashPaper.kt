package com.nuvio.app.foldable

import android.app.Activity
import android.os.Build
import androidx.annotation.StyleRes
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.core.splashscreen.SplashScreenViewProvider
import com.nuvio.app.R
import com.nuvio.app.features.settings.AppIconOption
import com.nuvio.app.features.settings.AppIconPlatform
import com.nuvio.app.features.themestore.lightSkinShown

/*
 * The system draws its start picture before the app runs, from what the app told it last time. So the paper of a light theme
 * is there from the second start on.
 */

private const val Preferences = "opening"
private const val LightKey = "light_paper"

/** What the start picture lies on in this start. */
internal fun splashPaper(activity: Activity): Color {
    val light = Build.VERSION.SDK_INT >= 31 && activity.getSharedPreferences(Preferences, 0).getBoolean(LightKey, false)
    return Color(activity.getColor(if (light) R.color.opening_paper_light else R.color.opening_paper))
}

/** Tells the system what its next start picture lies on, and which logo is on it. */
internal fun followSplashPaper(activity: Activity) {
    if (Build.VERSION.SDK_INT < 31) return
    val light = lightSkinShown
    val theme = if (light) lightSplash(AppIconOption.fromPlatformName(AppIconPlatform.currentIconName())) else 0
    // Without a theme of its own each launcher icon keeps the dark one from the manifest.
    activity.splashScreen.setSplashScreenTheme(theme)
    activity.getSharedPreferences(Preferences, 0).edit().putBoolean(LightKey, light).apply()
}

@StyleRes
private fun lightSplash(icon: AppIconOption): Int = when (icon) {
    AppIconOption.ORIGINAL -> R.style.Theme_Nuvio_LightSplash
    AppIconOption.ARCTIC_BLUE -> R.style.Theme_Nuvio_LightSplash_ArcticBlue
    AppIconOption.EMERALD -> R.style.Theme_Nuvio_LightSplash_Emerald
    AppIconOption.ROSE_GOLD -> R.style.Theme_Nuvio_LightSplash_RoseGold
    AppIconOption.COPPER -> R.style.Theme_Nuvio_LightSplash_Copper
    AppIconOption.GRAPHITE -> R.style.Theme_Nuvio_LightSplash_Graphite
    AppIconOption.GOLD -> R.style.Theme_Nuvio_LightSplash_Gold
}

/** The part of the system's icon that the app's logo square stands for, in the window; null where the system shows none. */
internal fun SplashScreenViewProvider.markBounds(): Rect? {
    // Some systems have no icon there, and asking for it throws.
    val icon = runCatching { iconView }.getOrNull() ?: return null
    if (icon.width == 0) return null
    val at = IntArray(2).also(icon::getLocationInWindow)
    val side = icon.width * SystemIconShare
    return Rect(Offset(at[0] + (icon.width - side) / 2, at[1] + (icon.height - side) / 2), Size(side, side))
}
