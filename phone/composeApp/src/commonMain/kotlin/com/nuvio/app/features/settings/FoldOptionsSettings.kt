package com.nuvio.app.features.settings

import androidx.compose.runtime.Composable
import com.nuvio.app.FoldOptions
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.foldable.dock.FoldDockSideRow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.settings_fold_listening
import nuvio.composeapp.generated.resources.settings_fold_listening_description
import nuvio.composeapp.generated.resources.settings_fold_unfolding
import nuvio.composeapp.generated.resources.settings_fold_unfolding_description
import nuvio.composeapp.generated.resources.settings_whole_screen
import nuvio.composeapp.generated.resources.settings_whole_screen_description
import org.jetbrains.compose.resources.stringResource

/** The switches in [FoldOptions], under the colours on the Appearance page. Nothing where the platform has no such options. */
@Composable
internal fun FoldOptionsSettings(isTablet: Boolean) {
    if (!FoldOptions.available) return
    SettingsSection(title = "Fold & motion", isTablet = isTablet) {
        SettingsGroup(isTablet = isTablet) {
            SettingsSwitchRow(
                title = "Smooth browsing",
                description = "Use up to 120 Hz while browsing when your display and battery settings allow.",
                checked = FoldOptions.boost,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("boost", it) },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = "Animate tab changes",
                description = "Slide between tabs and let glass controls respond to touch.",
                checked = FoldOptions.motion,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("motion", it) },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_fold_unfolding),
                description = stringResource(Res.string.settings_fold_unfolding_description),
                checked = FoldOptions.unfolding,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("unfolding", it) },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_fold_listening),
                description = stringResource(Res.string.settings_fold_listening_description),
                checked = FoldOptions.listening,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("listening", it) },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = "Lightweight navigation",
                description = "Switch tabs instantly with a steady, opaque bar. Playback controls keep their own effects.",
                checked = FoldOptions.lightweight,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("lightweight", it) },
            )
            SettingsGroupDivider(isTablet = isTablet)
            FoldDockSideRow(isTablet = isTablet)
        }
    }
    SettingsSection(title = "Browsing", isTablet = isTablet) {
        SettingsGroup(isTablet = isTablet) {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_whole_screen),
                description = stringResource(Res.string.settings_whole_screen_description),
                checked = FoldOptions.wholeScreen,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("wholeScreen", it) },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = "Pause featured rotation",
                description = "Keep the Home banner still until you swipe.",
                checked = FoldOptions.stillHome,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("stillHome", it) },
            )
            SettingsGroupDivider(isTablet = isTablet)
            if (AppFeaturePolicy.heroTrailerPlaybackSupported) {
                SettingsSwitchRow(
                    title = "Silent previews on Home",
                    description = "After a moment, play the trailer of the title in front without sound. Only on Wi-Fi, and never in battery saver or while something else plays.",
                    checked = FoldOptions.previews,
                    isTablet = isTablet,
                    onCheckedChange = { FoldOptions.change("previews", it) },
                )
                SettingsGroupDivider(isTablet = isTablet)
            }
            SettingsSwitchRow(
                title = "Roomier posters",
                description = "Show fewer, larger covers in Search, Library and Catalog.",
                checked = FoldOptions.roomy,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("roomy", it) },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = "Keep tab labels visible",
                description = "Keep the floating bar steady as you scroll.",
                checked = FoldOptions.fixedLabels,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("fixedLabels", it) },
            )
        }
    }
    SettingsSection(title = "Tabletop subtitles", isTablet = isTablet) {
        SettingsGroup(isTablet = isTablet) {
            SettingsSwitchRow(
                title = "Subtitles below the hinge",
                description = "Show subtitles on the lower half in tabletop. Signs placed on the picture are left out, and picture subtitles in mpv stay on the video.",
                checked = FoldOptions.subtitles,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("subtitles", it) },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = "Larger tabletop subtitles",
                description = "Enlarge text by up to a third. Long lines shrink to fit.",
                checked = FoldOptions.largeCaptions,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("largeCaptions", it) },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = "Lower tabletop subtitles",
                description = "Place text closer to the bottom instead of the center.",
                checked = FoldOptions.lowCaptions,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("lowCaptions", it) },
            )
        }
    }
    SettingsSection(title = "Glass & contrast", isTablet = isTablet) {
        SettingsGroup(isTablet = isTablet) {
            // Whether the bar is solid is chosen under Settings → Look → Glass effect.
            SettingsSwitchRow(
                title = "Clear rim",
                description = when {
                    FoldOptions.lightweight -> "Turn off lightweight navigation to see glass on the bar."
                    FoldOptions.solid -> "Glass effect is Solid (Settings → Look)."
                    FoldOptions.reduced -> "Glass is simpler for now to keep scrolling smooth."
                    else -> "On Android 13+, bend light at the edges. Turn off to magnify the center."
                },
                checked = FoldOptions.clearRim,
                enabled = !FoldOptions.solid,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("clearRim", it) },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = "Adaptive navigation effects",
                description = if (FoldOptions.solid) "Glass effect is Solid (Settings → Look)."
                    else "Ease the glass in battery saver or after sustained stutter.",
                checked = FoldOptions.automatic,
                enabled = !FoldOptions.solid,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("automatic", it) },
            )
        }
    }
}
