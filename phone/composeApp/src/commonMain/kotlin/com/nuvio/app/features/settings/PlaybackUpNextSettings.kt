package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.player.MAX_STILL_WATCHING_EPISODE_THRESHOLD
import com.nuvio.app.features.player.MIN_STILL_WATCHING_EPISODE_THRESHOLD
import com.nuvio.app.features.player.PlayerExtrasRepository
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.streams.StreamAutoPlayMode
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.features.player.PlayerSettingsUiState

@Composable
internal fun PlaybackUpNextSettings(
    isTablet: Boolean,
    settings: PlayerSettingsUiState,
) {
    Column(verticalArrangement = Arrangement.spacedBy(if (isTablet) 18.dp else 12.dp)) {
        SettingsSection(
            title = stringResource(Res.string.settings_playback_section_next_episode),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_playback_auto_play_next_episode),
                    description = stringResource(Res.string.settings_playback_auto_play_next_episode_description),
                    checked = settings.streamAutoPlayNextEpisodeEnabled,
                    isTablet = isTablet,
                    onCheckedChange = PlayerSettingsRepository::setStreamAutoPlayNextEpisodeEnabled,
                )
                if (settings.streamAutoPlayNextEpisodeEnabled &&
                    settings.streamAutoPlayMode == StreamAutoPlayMode.MANUAL) {
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsSwitchRow(
                        title = stringResource(Res.string.settings_playback_auto_play_next_episode_fallback),
                        description = stringResource(Res.string.settings_playback_auto_play_next_episode_fallback_description),
                        checked = settings.streamAutoPlayNextEpisodeFallbackEnabled,
                        isTablet = isTablet,
                        onCheckedChange = PlayerSettingsRepository::setStreamAutoPlayNextEpisodeFallbackEnabled,
                    )
                }
                if (settings.streamAutoPlayNextEpisodeEnabled) {
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsSwitchRow(
                        title = stringResource(Res.string.settings_playback_still_watching),
                        description = stringResource(Res.string.settings_playback_still_watching_description),
                        checked = settings.stillWatchingEnabled,
                        isTablet = isTablet,
                        onCheckedChange = PlayerSettingsRepository::setStillWatchingEnabled,
                    )
                    if (settings.stillWatchingEnabled) {
                        SettingsGroupDivider(isTablet = isTablet)
                        SettingsSliderRow(
                            title = stringResource(Res.string.settings_playback_still_watching_threshold),
                            value = settings.stillWatchingEpisodeThreshold,
                            valueText = { it.toString() },
                            valueRange = MIN_STILL_WATCHING_EPISODE_THRESHOLD..MAX_STILL_WATCHING_EPISODE_THRESHOLD,
                            step = 1,
                            isTablet = isTablet,
                            onValueChange = PlayerSettingsRepository::setStillWatchingEpisodeThreshold,
                        )
                    }
                }
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_playback_prefer_binge_group),
                    description = stringResource(Res.string.settings_playback_prefer_binge_group_description),
                    checked = settings.streamAutoPlayPreferBingeGroup,
                    isTablet = isTablet,
                    onCheckedChange = PlayerSettingsRepository::setStreamAutoPlayPreferBingeGroup,
                )
                if (settings.streamAutoPlayPreferBingeGroup) {
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsSwitchRow(
                        title = stringResource(Res.string.settings_playback_reuse_binge_group),
                        description = stringResource(Res.string.settings_playback_reuse_binge_group_description),
                        checked = settings.streamAutoPlayReuseBingeGroup,
                        isTablet = isTablet,
                        onCheckedChange = PlayerSettingsRepository::setStreamAutoPlayReuseBingeGroup,
                    )
                }
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_playback_preload_next_episode),
                    description = stringResource(Res.string.settings_playback_preload_next_episode_description),
                    checked = settings.preloadNextEpisodeSources,
                    isTablet = isTablet,
                    onCheckedChange = PlayerSettingsRepository::setPreloadNextEpisodeSources,
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_playback_films_next_title),
                    description = stringResource(Res.string.settings_playback_films_next_description),
                    checked = PlayerExtrasRepository.value.collect().suggestFilms,
                    isTablet = isTablet,
                    onCheckedChange = PlayerExtrasRepository::setSuggestFilms,
                )
            }
        }
    }
}
