package com.nuvio.app.features.streams

/** The order in which auto-play tries streams. */
internal object SmartAutoPlay {
    fun ranksStreams(mode: StreamAutoPlayMode): Boolean =
        mode == StreamAutoPlayMode.FIRST_STREAM && SmartStreamSettingsRepository.value.current.autoPlayBest

    /**
     * [streams] that just failed go last. "First stream" auto-play starts with the best stream for this device, when
     * the viewer chose that.
     */
    fun arrange(streams: List<StreamItem>, mode: StreamAutoPlayMode, isEpisode: Boolean): List<StreamItem> =
        SourceFailures.last(bestFirst(streams, mode, isEpisode))

    private fun bestFirst(streams: List<StreamItem>, mode: StreamAutoPlayMode, isEpisode: Boolean): List<StreamItem> {
        if (mode != StreamAutoPlayMode.FIRST_STREAM || streams.size < 2) return streams
        val settings = SmartStreamSettingsRepository.value.current
        if (!settings.autoPlayBest) return streams
        val runtime = SmartStreamRanking.typicalRuntimeMinutes(isEpisode)
        return SmartStreamRanking.bestFirst(
            streams = streams,
            settings = settings,
            title = StreamTitleFacts(isEpisode = isEpisode, fit = StreamConnectionFit.capture(runtime)),
            device = currentSmartDeviceProfile(),
        )
    }
}
