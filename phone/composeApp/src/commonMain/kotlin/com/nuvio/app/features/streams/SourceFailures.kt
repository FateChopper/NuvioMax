package com.nuvio.app.features.streams

import com.nuvio.app.features.watched.WatchedClock
import com.nuvio.app.foldable.ProfileValue
import kotlinx.serialization.Serializable

/**
 * Sources that just would not open. For [KeptMs] they go behind the others, so auto-play doesn't start with the same
 * dead link again; none is ever hidden. Kept as fingerprints on this device, without links or names. The idea is from
 * Nuviofy and Nuvio Alpha (GPL-3.0).
 */
internal object SourceFailures {
    @Serializable
    internal data class Marks(
        /** Source to when it failed, the latest last. */
        val failedAt: Map<String, Long> = emptyMap(),
    ) {
        /** A clock that was wrong when the source failed must not keep it back for longer. */
        fun recent(nowMs: Long): Set<String> =
            failedAt.filterValues { it in (nowMs - KeptMs)..(nowMs + KeptMs) }.keys

        fun with(source: String, nowMs: Long): Marks {
            val kept = recent(nowMs)
            val all = failedAt.filterKeys { it in kept && it != source } + (source to nowMs)
            return Marks(if (all.size <= Limit) all else all.entries.drop(all.size - Limit).associate { it.toPair() })
        }

        fun without(source: String): Marks = if (source in failedAt) Marks(failedAt - source) else this
    }

    private const val KeptMs = 6 * 60 * 60 * 1000L
    private const val Limit = 200

    val value = ProfileValue("fold_failed_streams", Marks.serializer(), Marks())

    fun note(stream: StreamItem) = value.update { it.with(streamFingerprint(stream), WatchedClock.nowEpochMs()) }

    /** It plays after all, with the other engine for example. */
    fun forgive(stream: StreamItem) = value.update { it.without(streamFingerprint(stream)) }

    fun matcher(marks: Marks = value.current): (StreamItem) -> Boolean {
        val recent = marks.recent(WatchedClock.nowEpochMs())
        return if (recent.isEmpty()) NoneFailed else { stream -> streamFingerprint(stream) in recent }
    }

    /** [streams] in their own order, with those that just failed at the end. */
    fun last(streams: List<StreamItem>, failed: (StreamItem) -> Boolean = matcher()): List<StreamItem> {
        if (failed === NoneFailed || streams.size < 2) return streams
        val (bad, good) = streams.partition(failed)
        return if (bad.isEmpty() || good.isEmpty()) streams else good + bad
    }

    val NoneFailed: (StreamItem) -> Boolean = { false }
}
