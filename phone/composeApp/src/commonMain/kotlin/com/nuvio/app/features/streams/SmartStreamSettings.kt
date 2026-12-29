package com.nuvio.app.features.streams

import com.nuvio.app.foldable.ProfileValue
import kotlinx.serialization.Serializable

internal enum class SmartSortMode {
    BEST_MATCH,
    HIGHEST_QUALITY,
    SMALLEST_FILE,
    LARGEST_FILE,
    ADDON_ORDER,
}

internal enum class SmartResolutionLimit {
    AUTO,
    P1080,
    P4K,
}

internal enum class SmartMobileData {
    SAVE_DATA,
    BEST_QUALITY,
}

internal enum class SmartHdrFilter(val label: String) {
    DOLBY_VISION("Dolby Vision"),
    HDR10("HDR10 / HDR10+"),
    SDR("SDR"),
}

@Serializable
internal data class SmartStreamFilters(
    val resolutions: Set<SmartResolution> = emptySet(),
    val hdr: Set<SmartHdrFilter> = emptySet(),
    val codecs: Set<SmartCodec> = emptySet(),
    val audio: Set<SmartAudio> = emptySet(),
    val sources: Set<SmartSource> = emptySet(),
    val maxSizeGb: Int? = null,
    val instantOnly: Boolean = false,
    val hideLowQuality: Boolean = false,
) {
    val activeCount: Int
        get() = resolutions.size + hdr.size + codecs.size + audio.size + sources.size +
            (if (maxSizeGb != null) 1 else 0) + (if (instantOnly) 1 else 0) + (if (hideLowQuality) 1 else 0)
}

@Serializable
internal data class SmartStreamSettings(
    val sortMode: SmartSortMode = SmartSortMode.ADDON_ORDER,
    val rememberChoices: Boolean = true,
    val filters: SmartStreamFilters = SmartStreamFilters(),
    val resolutionLimit: SmartResolutionLimit = SmartResolutionLimit.AUTO,
    val mobileData: SmartMobileData = SmartMobileData.SAVE_DATA,
    /** The row with sorting, filters and "Play best" above the streams. */
    val showTools: Boolean = true,
    /** Streams too heavy for the measured connection go to the end of each add-on's list. */
    val fitConnection: Boolean = true,
    /** Auto-play starts the best stream for this device rather than the first one. */
    val autoPlayBest: Boolean = false,
)

internal object SmartStreamSettingsRepository {
    val value = ProfileValue("fold_stream_tools", SmartStreamSettings.serializer(), SmartStreamSettings())

    fun update(transform: (SmartStreamSettings) -> SmartStreamSettings) = value.update(transform = transform)

    /** Leaving the page drops the order and the filters unless they are to be kept for every title. */
    fun onStreamsScreenClosed() = update {
        if (it.rememberChoices) it else it.copy(sortMode = SmartSortMode.ADDON_ORDER, filters = SmartStreamFilters())
    }
}
