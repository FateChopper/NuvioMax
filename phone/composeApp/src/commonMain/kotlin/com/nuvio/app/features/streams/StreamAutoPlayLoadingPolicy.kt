package com.nuvio.app.features.streams

import com.nuvio.app.features.player.PlayerSettingsUiState

internal fun StreamsUiState.shouldShowAutoPlayLoading(
    expectedRequestToken: String,
    settings: PlayerSettingsUiState,
    manualSelection: Boolean,
): Boolean =
    if (requestToken == expectedRequestToken && autoPlayDecided) {
        showDirectAutoPlayOverlay
    } else {
        !manualSelection && StreamAutoPlayPolicy.isEffectivelyEnabled(settings)
    }

internal fun StreamsUiState.shouldUseLandscapeAutoPlayLoading(
    expectedRequestToken: String,
    settings: PlayerSettingsUiState,
    manualSelection: Boolean,
): Boolean =
    !manualSelection &&
        settings.streamAutoPlayMode != StreamAutoPlayMode.MANUAL &&
        requestToken == expectedRequestToken &&
        autoPlayDecided &&
        isDirectAutoPlayFlow &&
        showDirectAutoPlayOverlay

internal fun List<AddonStreamGroup>.areAutoPlaySourcesLoaded(
    source: StreamAutoPlaySource,
    installedAddonIds: Set<String>,
): Boolean = none { it.holdsUpAutoPlay(source, installedAddonIds) }

/**
 * Whether [evaluate], which takes the first stream in the list that fits, has its pick already: no source listed
 * above it is still loading, and no torrent above it is still being checked. Waiting on would not change it.
 */
internal fun List<AddonStreamGroup>.isAutoPlayPickDecided(
    source: StreamAutoPlaySource,
    installedAddonIds: Set<String>,
    evaluate: (List<StreamItem>) -> StreamAutoPlayEvaluation,
): Boolean {
    val streams = takeWhile { !it.holdsUpAutoPlay(source, installedAddonIds) }.flatMap { it.streams }
    val pick = evaluate(streams).stream ?: return false
    return !evaluate(streams.takeWhile { it != pick }).hasPendingDebridCandidate
}

private fun AddonStreamGroup.holdsUpAutoPlay(source: StreamAutoPlaySource, installedAddonIds: Set<String>): Boolean =
    isLoading && when (source) {
        StreamAutoPlaySource.ALL_SOURCES -> true
        StreamAutoPlaySource.INSTALLED_ADDONS_ONLY -> addonId in installedAddonIds
        StreamAutoPlaySource.ENABLED_PLUGINS_ONLY -> addonId !in installedAddonIds
    }
