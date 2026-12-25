package com.nuvio.app.features.settings

import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.settings_nav_bar_style_adaptive
import nuvio.composeapp.generated.resources.settings_nav_bar_style_expanded
import nuvio.composeapp.generated.resources.settings_nav_bar_style_compact
import nuvio.composeapp.generated.resources.settings_nav_bar_style_classic
import org.jetbrains.compose.resources.StringResource

enum class NavBarStyle(
    val key: String,
) {
    ADAPTIVE("adaptive"),
    EXPANDED("expanded"),
    COMPACT("compact"),
    CLASSIC("classic"),
    ;

    // Not a constructor value: a text loads its entry for every language, too much work for a list the app reads as it starts.
    val labelRes: StringResource
        get() = when (this) {
            ADAPTIVE -> Res.string.settings_nav_bar_style_adaptive
            EXPANDED -> Res.string.settings_nav_bar_style_expanded
            COMPACT -> Res.string.settings_nav_bar_style_compact
            CLASSIC -> Res.string.settings_nav_bar_style_classic
        }

    companion object {
        fun fromKey(key: String?): NavBarStyle =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: ADAPTIVE
    }
}
