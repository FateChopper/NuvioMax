package com.nuvio.app.features.player

import com.nuvio.app.foldable.ProfileValue
import kotlinx.serialization.Serializable

/** How often something worked and failed. Older outcomes count for less, so a system update can prove them wrong. */
@Serializable
internal data class RepairTally(val worked: Float = 0f, val failed: Float = 0f) {
    fun plus(success: Boolean) = RepairTally(
        worked = worked * FADE + if (success) 1f else 0f,
        failed = failed * FADE + if (success) 0f else 1f,
    )

    fun faded() = copy(failed = failed * FADE)

    private companion object {
        const val FADE = 0.9f
    }
}

/**
 * What this device learned about playing each kind of video: a small statistical model, trained by nothing but its
 * own playback. It guesses a remedy's chance for a kind it has seen little of from the broader kinds around it.
 *
 * [tallies] goes from a kind of video ([PlaybackTraits]) to an action's name to its outcomes.
 */
@Serializable
internal data class RepairMemory(val tallies: Map<String, Map<String, RepairTally>> = emptyMap()) {

    /** How likely [remedy] fixes [problem], or for a null [remedy] that nothing needs fixing: 0 to 1. */
    fun chance(kinds: List<String>, remedy: PlaybackRemedy?, problem: PlaybackProblem): Float =
        kinds.fold(prior(remedy, problem)) { broader, kind ->
            val tally = tally(kind, remedy)
            (tally.worked + PRIOR_WEIGHT * broader) / (tally.worked + tally.failed + PRIOR_WEIGHT)
        }

    /** The remedy among [options] to use from the start: only after repeated failures without it and success with it. */
    fun sureRemedy(kinds: List<String>, options: Set<PlaybackRemedy>, problem: PlaybackProblem): PlaybackRemedy? {
        val exact = kinds.lastOrNull() ?: return null
        if (tally(exact, null).failed < SURE_FAILURES || chance(kinds, null, problem) > UNLIKELY) return null
        return options.filter { tally(exact, it).worked >= 1f }
            .maxByOrNull { chance(kinds, it, problem) }
            ?.takeIf { chance(kinds, it, problem) >= LIKELY }
    }

    fun learned(kinds: List<String>, remedy: PlaybackRemedy?, worked: Boolean): RepairMemory {
        // Videos that simply play are only worth remembering where they contradict a failure.
        val known = if (remedy == null && worked) kinds.filter { it in tallies } else kinds
        return known.fold(this) { memory, kind -> memory.with(kind, remedy, memory.tally(kind, remedy).plus(worked)) }
    }

    /** The remedy was used without trying to do without. Skipping often enough brings such a try back. */
    fun skipped(kinds: List<String>): RepairMemory {
        val exact = kinds.lastOrNull() ?: return this
        return with(exact, null, tally(exact, null).faded())
    }

    private fun tally(kind: String, remedy: PlaybackRemedy?): RepairTally =
        tallies[kind]?.get(remedy.key) ?: RepairTally()

    /** The kind changed last goes to the end, so the ones not seen for longest are dropped first. */
    private fun with(kind: String, remedy: PlaybackRemedy?, tally: RepairTally): RepairMemory {
        val actions = tallies[kind].orEmpty() + (remedy.key to tally)
        val entries = (tallies - kind).entries.toList().takeLast(MAX_KINDS - 1)
        return RepairMemory(entries.associate { it.toPair() } + (kind to actions))
    }

    private val PlaybackRemedy?.key: String get() = this?.name ?: "AsIs"

    companion object {
        /** On this device only and in no backup: another device has other decoders. */
        val value = ProfileValue("fold_playback_repairs", serializer(), RepairMemory())

        private const val PRIOR_WEIGHT = 2f
        private const val SURE_FAILURES = 1.5f
        private const val UNLIKELY = 0.35f
        private const val LIKELY = 0.6f
        private const val MAX_KINDS = 200

        /** Before anything is learned: the app's decoders cover nearly all sound but little video. */
        private fun prior(remedy: PlaybackRemedy?, problem: PlaybackProblem): Float = when (remedy) {
            null -> 0.9f
            PlaybackRemedy.AppDecoders -> if (problem == PlaybackProblem.Sound) 0.8f else 0.65f
            PlaybackRemedy.OtherEngine -> 0.6f
            // It may be in another language, so it comes last.
            PlaybackRemedy.OtherSoundTrack -> 0.4f
        }
    }
}
