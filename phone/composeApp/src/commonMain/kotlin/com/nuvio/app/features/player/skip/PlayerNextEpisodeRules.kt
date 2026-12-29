package com.nuvio.app.features.player.skip

import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.watching.domain.isShortPlaceholderDuration

object PlayerNextEpisodeRules {

    fun resolveNextEpisode(
        videos: List<MetaVideo>,
        currentSeason: Int?,
        currentEpisode: Int?,
    ): MetaVideo? {
        if (currentSeason == null || currentEpisode == null) return null
        val sortedEpisodes = videos
            .filter { it.season != null && it.episode != null }
            .sortedWith(
                compareBy<MetaVideo> { it.season ?: Int.MAX_VALUE }
                    .thenBy { it.episode ?: Int.MAX_VALUE }
            )

        val currentIndex = sortedEpisodes.indexOfFirst {
            it.season == currentSeason && it.episode == currentEpisode
        }
        if (currentIndex < 0) return null
        return sortedEpisodes.getOrNull(currentIndex + 1)
    }

    /**
     * Whether the next episode may be offered at [positionMs]: from the start of the credits, or after
     * the scene that follows them. Without a usable credits marker the answer is always no, and the
     * caller waits for the video to end.
     */
    fun shouldShowNextEpisodeCard(
        positionMs: Long,
        durationMs: Long,
        creditsIntervals: List<SkipInterval>,
    ): Boolean {
        if (isShortPlaceholderDuration(durationMs)) return false
        val startMs = creditsStartMs(creditsIntervals, durationMs) ?: return false
        val scene = sceneAfterCredits(creditsIntervals, durationMs) ?: return positionMs >= startMs
        // How long an unmarked scene lasts isn't known: only the end of the video is safe.
        if (scene.provider == HEURISTIC_PROVIDER) return false
        return positionMs >= (scene.endTime * 1_000.0).toLong().coerceAtMost(durationMs)
    }

    /** Whether the credits are on screen at [positionMs], and not a scene that follows them. */
    fun areCreditsRolling(positionMs: Long, durationMs: Long, creditsIntervals: List<SkipInterval>): Boolean {
        val startMs = creditsStartMs(creditsIntervals, durationMs) ?: return false
        if (positionMs < startMs) return false
        val scene = sceneAfterCredits(creditsIntervals, durationMs) ?: return true
        return positionMs < (scene.startTime * 1_000.0).toLong() || positionMs >= (scene.endTime * 1_000.0).toLong()
    }

    /** Where the closing credits start. A marker in the first half, or past the end, is not one of them. */
    private fun creditsStartMs(intervals: List<SkipInterval>, durationMs: Long): Long? =
        closingCredits(intervals, durationMs).minOfOrNull { (it.startTime * 1_000.0).toLong() }

    private fun sceneAfterCredits(intervals: List<SkipInterval>, durationMs: Long): SkipInterval? =
        closingCredits(intervals, durationMs)
            .maxByOrNull { it.endTime }
            ?.findFollowingPostCreditsScene(intervals, durationMs)

    private fun closingCredits(intervals: List<SkipInterval>, durationMs: Long): List<SkipInterval> =
        intervals.filter {
            it.type in ContentEndSegmentTypes && it.startTime.isFinite() &&
                durationMs > 0L && (it.startTime * 1_000.0).toLong() in durationMs / 2 until durationMs
        }

    fun postCreditsSkipStartMs(
        skipIntervals: List<SkipInterval>,
        durationMs: Long,
    ): Long? =
        skipIntervals
            .filter {
                it.startTime.isFinite() &&
                    it.internalSkipAction(skipIntervals, durationMs)?.skipsToPostCredits == true
            }
            .minOfOrNull { (it.startTime * 1_000.0).toLong() }

    fun hasEpisodeAired(raw: String?): Boolean {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return true
        val dateStr = when {
            value.length >= 10 -> value.substring(0, 10)
            else -> return true
        }
        // Parse YYYY-MM-DD
        val parts = dateStr.split("-")
        if (parts.size != 3) return true
        val year = parts[0].toIntOrNull() ?: return true
        val month = parts[1].toIntOrNull() ?: return true
        val day = parts[2].toIntOrNull() ?: return true

        val today = currentDateComponents()
        return compareDate(year, month, day, today.year, today.month, today.day) <= 0
    }

    private fun compareDate(
        y1: Int, m1: Int, d1: Int,
        y2: Int, m2: Int, d2: Int,
    ): Int {
        if (y1 != y2) return y1.compareTo(y2)
        if (m1 != m2) return m1.compareTo(m2)
        return d1.compareTo(d2)
    }

    val OUTRO_SEGMENT_TYPES = setOf("outro", "ed", "mixed-ed")

    private const val POST_CREDITS_GAP_MS = 5_000L
    private const val HEURISTIC_PROVIDER = "heuristic"

    private fun SkipInterval.findFollowingPostCreditsScene(
        intervals: List<SkipInterval>,
        durationMs: Long,
    ): SkipInterval? {
        val explicit = intervals.filter {
            it.type.trim().lowercase() == "post-credits" &&
                it.startTime.isFinite() && it.endTime.isFinite() &&
                it.startTime >= endTime && it.endTime > it.startTime &&
                (durationMs <= 0L || it.startTime * 1000.0 < durationMs)
        }.minByOrNull { it.startTime }
        if (explicit != null) return explicit
        if (durationMs > 0L) {
            val creditsEndMs = (endTime * 1000.0).toLong()
            val gapMs = durationMs - creditsEndMs
            if (gapMs > POST_CREDITS_GAP_MS) {
                return SkipInterval(
                    startTime = endTime,
                    endTime = durationMs / 1000.0,
                    type = "post-credits",
                    provider = HEURISTIC_PROVIDER,
                )
            }
        }
        return null
    }
}

internal expect fun currentDateComponents(): DateComponents

data class DateComponents(val year: Int, val month: Int, val day: Int)
