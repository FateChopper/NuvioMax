package com.nuvio.app.features.streams

/** Lets "first stream" auto-play start the best stream for this device, when the viewer chose that. */
internal object SmartAutoPlay {
    fun arrange(streams: List<StreamItem>, mode: StreamAutoPlayMode, isEpisode: Boolean): List<StreamItem> {
        if (mode != StreamAutoPlayMode.FIRST_STREAM || streams.size < 2) return streams
        val settings = SmartStreamSettingsRepository.value.current
        if (!settings.autoPlayBest) return streams
        val runtime = if (isEpisode) TYPICAL_EPISODE_MINUTES else TYPICAL_FILM_MINUTES
        return SmartStreamRanking.bestFirst(
            streams = streams,
            settings = settings,
            title = StreamTitleFacts(isEpisode = isEpisode, fit = StreamConnectionFit.capture(runtime)),
            device = currentSmartDeviceProfile(),
        )
    }

    private const val TYPICAL_EPISODE_MINUTES = 45
    private const val TYPICAL_FILM_MINUTES = 120
}
