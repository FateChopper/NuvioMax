package com.nuvio.app.features.streams

/** Lets "first stream" auto-play start the best stream for this device, when the viewer chose that. */
internal object SmartAutoPlay {
    fun ranksStreams(mode: StreamAutoPlayMode): Boolean =
        mode == StreamAutoPlayMode.FIRST_STREAM && SmartStreamSettingsRepository.value.current.autoPlayBest

    fun arrange(streams: List<StreamItem>, mode: StreamAutoPlayMode, isEpisode: Boolean): List<StreamItem> {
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
