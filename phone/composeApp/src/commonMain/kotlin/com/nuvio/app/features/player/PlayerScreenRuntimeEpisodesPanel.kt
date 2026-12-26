package com.nuvio.app.features.player

import com.nuvio.app.features.details.MetaVideo

/** Plays a downloaded copy of [episode] if there is one, otherwise lists its streams in the episodes panel. */
internal fun PlayerScreenRuntime.selectPanelEpisode(episode: MetaVideo) {
    val playedDownload = selectDownloadedEpisodeForPlayback(
        parentMetaId = parentMetaId,
        episode = episode,
        onDownloadedEpisodeSelected = { item, video -> switchToDownloadedEpisode(item, video) },
    )
    if (playedDownload) return
    loadPanelEpisodeStreams(episode, forceRefresh = false)
    episodeStreamsPanelState = EpisodeStreamsPanelState(showStreams = true, selectedEpisode = episode)
}

internal fun PlayerScreenRuntime.backToPanelEpisodes() {
    episodeStreamsPanelState = EpisodeStreamsPanelState()
    PlayerStreamsRepository.clearEpisodeStreams()
}

internal fun PlayerScreenRuntime.reloadPanelEpisodeStreams() {
    episodeStreamsPanelState.selectedEpisode?.let { loadPanelEpisodeStreams(it, forceRefresh = true) }
}

private fun PlayerScreenRuntime.loadPanelEpisodeStreams(episode: MetaVideo, forceRefresh: Boolean) {
    PlayerStreamsRepository.loadEpisodeStreams(
        type = contentType ?: parentMetaType,
        parentMetaId = parentMetaId,
        videoId = episode.id,
        season = episode.season,
        episode = episode.episode,
        forceRefresh = forceRefresh,
    )
}
