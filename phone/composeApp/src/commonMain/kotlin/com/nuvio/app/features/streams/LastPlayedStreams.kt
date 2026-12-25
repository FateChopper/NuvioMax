package com.nuvio.app.features.streams

import com.nuvio.app.features.player.PlayerExtrasRepository
import com.nuvio.app.foldable.ProfileValue
import kotlinx.serialization.Serializable

/**
 * Which source each title last played from, so the source list can point it out. Kept as fingerprints on this device,
 * without links or names. The idea is from Nuvio Enhanced (GPL-3.0).
 */
internal object LastPlayedStreams {
    @Serializable
    internal data class Marks(
        /** Title to source, the latest last. */
        val sources: Map<String, String> = emptyMap(),
    ) {
        fun with(title: String, source: String): Marks {
            val all = sources - title + (title to source)
            return Marks(if (all.size <= Limit) all else all.entries.drop(all.size - Limit).associate { it.toPair() })
        }
    }

    private const val Limit = 500

    val value = ProfileValue("fold_last_streams", Marks.serializer(), Marks())

    /** [contentKey] is [StreamLinkCacheRepository.contentKey]. */
    fun remember(contentKey: String, stream: StreamItem) {
        if (PlayerExtrasRepository.privateViewing) return
        value.update { it.with(fingerprint(contentKey), fingerprint(stream)) }
    }

    fun matcher(marks: Marks, contentKey: String): (StreamItem) -> Boolean {
        val source = marks.sources[fingerprint(contentKey)] ?: return { false }
        return { stream -> fingerprint(stream) == source }
    }

    /** The parts that stay the same each time an add-on lists the source. Its link often doesn't. */
    private fun fingerprint(stream: StreamItem): String {
        val file = stream.behaviorHints.filename
            ?: stream.p2pInfoHash?.let { "$it:${stream.p2pFileIdx}" }
            ?: "${stream.streamLabel}|${stream.streamSubtitle}"
        return fingerprint("${stream.addonId}|$file")
    }

    private fun fingerprint(text: String): String =
        text.fold(1125899906842597L) { hash, char -> hash * 31 + char.code }.toULong().toString(36)
}
