package com.nuvio.app.features.settings

import androidx.compose.runtime.Composable
import com.nuvio.app.FoldOptions
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.foldable.dock.FoldDockSideRow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.settings_fold_automatic
import nuvio.composeapp.generated.resources.settings_fold_automatic_description
import nuvio.composeapp.generated.resources.settings_fold_clear_rim
import nuvio.composeapp.generated.resources.settings_fold_clear_rim_description
import nuvio.composeapp.generated.resources.settings_fold_clear_rim_lightweight
import nuvio.composeapp.generated.resources.settings_fold_clear_rim_reduced
import nuvio.composeapp.generated.resources.settings_fold_fixed_labels
import nuvio.composeapp.generated.resources.settings_fold_fixed_labels_description
import nuvio.composeapp.generated.resources.settings_fold_glass_solid
import nuvio.composeapp.generated.resources.settings_fold_large_captions
import nuvio.composeapp.generated.resources.settings_fold_large_captions_description
import nuvio.composeapp.generated.resources.settings_fold_lightweight
import nuvio.composeapp.generated.resources.settings_fold_lightweight_description
import nuvio.composeapp.generated.resources.settings_fold_listening
import nuvio.composeapp.generated.resources.settings_fold_listening_description
import nuvio.composeapp.generated.resources.settings_fold_low_captions
import nuvio.composeapp.generated.resources.settings_fold_low_captions_description
import nuvio.composeapp.generated.resources.settings_fold_previews
import nuvio.composeapp.generated.resources.settings_fold_previews_description
import nuvio.composeapp.generated.resources.settings_fold_roomy
import nuvio.composeapp.generated.resources.settings_fold_roomy_description
import nuvio.composeapp.generated.resources.settings_fold_section_browsing
import nuvio.composeapp.generated.resources.settings_fold_section_glass
import nuvio.composeapp.generated.resources.settings_fold_section_motion
import nuvio.composeapp.generated.resources.settings_fold_section_subtitles
import nuvio.composeapp.generated.resources.settings_fold_smooth
import nuvio.composeapp.generated.resources.settings_fold_smooth_description
import nuvio.composeapp.generated.resources.settings_fold_still_home
import nuvio.composeapp.generated.resources.settings_fold_still_home_description
import nuvio.composeapp.generated.resources.settings_fold_subtitles
import nuvio.composeapp.generated.resources.settings_fold_subtitles_description
import nuvio.composeapp.generated.resources.settings_fold_tabs
import nuvio.composeapp.generated.resources.settings_fold_tabs_description
import nuvio.composeapp.generated.resources.settings_fold_unfolding
import nuvio.composeapp.generated.resources.settings_fold_unfolding_description
import nuvio.composeapp.generated.resources.settings_whole_screen
import nuvio.composeapp.generated.resources.settings_whole_screen_description
import org.jetbrains.compose.resources.stringResource

/** The switches in [FoldOptions], under the colours on the Appearance page. Nothing where the platform has no such options. */
@Composable
internal fun FoldOptionsSettings(isTablet: Boolean) {
    if (!FoldOptions.available) return
    SettingsSection(title = stringResource(Res.string.settings_fold_section_motion), isTablet = isTablet) {
        SettingsGroup(isTablet = isTablet) {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_fold_smooth),
                description = stringResource(Res.string.settings_fold_smooth_description),
                checked = FoldOptions.boost,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("boost", it) },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_fold_tabs),
                description = stringResource(Res.string.settings_fold_tabs_description),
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
                title = stringResource(Res.string.settings_fold_lightweight),
                description = stringResource(Res.string.settings_fold_lightweight_description),
                checked = FoldOptions.lightweight,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("lightweight", it) },
            )
            SettingsGroupDivider(isTablet = isTablet)
            FoldDockSideRow(isTablet = isTablet)
        }
    }
    SettingsSection(title = stringResource(Res.string.settings_fold_section_browsing), isTablet = isTablet) {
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
                title = stringResource(Res.string.settings_fold_still_home),
                description = stringResource(Res.string.settings_fold_still_home_description),
                checked = FoldOptions.stillHome,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("stillHome", it) },
            )
            SettingsGroupDivider(isTablet = isTablet)
            if (AppFeaturePolicy.heroTrailerPlaybackSupported) {
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_fold_previews),
                    description = stringResource(Res.string.settings_fold_previews_description),
                    checked = FoldOptions.previews,
                    isTablet = isTablet,
                    onCheckedChange = { FoldOptions.change("previews", it) },
                )
                SettingsGroupDivider(isTablet = isTablet)
            }
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_fold_roomy),
                description = stringResource(Res.string.settings_fold_roomy_description),
                checked = FoldOptions.roomy,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("roomy", it) },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_fold_fixed_labels),
                description = stringResource(Res.string.settings_fold_fixed_labels_description),
                checked = FoldOptions.fixedLabels,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("fixedLabels", it) },
            )
        }
    }
    SettingsSection(title = stringResource(Res.string.settings_fold_section_subtitles), isTablet = isTablet) {
        SettingsGroup(isTablet = isTablet) {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_fold_subtitles),
                description = stringResource(Res.string.settings_fold_subtitles_description),
                checked = FoldOptions.subtitles,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("subtitles", it) },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_fold_large_captions),
                description = stringResource(Res.string.settings_fold_large_captions_description),
                checked = FoldOptions.largeCaptions,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("largeCaptions", it) },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_fold_low_captions),
                description = stringResource(Res.string.settings_fold_low_captions_description),
                checked = FoldOptions.lowCaptions,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("lowCaptions", it) },
            )
        }
    }
    SettingsSection(title = stringResource(Res.string.settings_fold_section_glass), isTablet = isTablet) {
        SettingsGroup(isTablet = isTablet) {
            // Whether the bar is solid is chosen under Settings → Look → Glass effect.
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_fold_clear_rim),
                description = when {
                    FoldOptions.lightweight -> stringResource(Res.string.settings_fold_clear_rim_lightweight)
                    FoldOptions.solid -> stringResource(Res.string.settings_fold_glass_solid)
                    FoldOptions.reduced -> stringResource(Res.string.settings_fold_clear_rim_reduced)
                    else -> stringResource(Res.string.settings_fold_clear_rim_description)
                },
                checked = FoldOptions.clearRim,
                enabled = !FoldOptions.solid,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("clearRim", it) },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_fold_automatic),
                description = if (FoldOptions.solid) stringResource(Res.string.settings_fold_glass_solid)
                    else stringResource(Res.string.settings_fold_automatic_description),
                checked = FoldOptions.automatic,
                enabled = !FoldOptions.solid,
                isTablet = isTablet,
                onCheckedChange = { FoldOptions.change("automatic", it) },
            )
        }
    }
}
