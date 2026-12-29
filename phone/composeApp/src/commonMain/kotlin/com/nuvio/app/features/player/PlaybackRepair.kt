package com.nuvio.app.features.player

import androidx.compose.runtime.staticCompositionLocalOf
import com.nuvio.app.foldable.ProfileValue

/** What is wrong with a video that opened but does not play as it should. */
internal enum class PlaybackProblem { Picture, Sound }

/** What the player can do about it while it stays on the same source. */
internal enum class PlaybackRemedy {
    /** The decoders that come with the app instead of the device's own. */
    AppDecoders,
    /** The other player engine, which brings its own decoders. */
    OtherEngine,
    /** Another sound track of the same file. */
    OtherSoundTrack,
}

/** What repairs depend on: for each problem, names for this kind of video from the broadest to the exact one. */
internal data class PlaybackTraits(val picture: List<String>, val sound: List<String>) {
    fun of(problem: PlaybackProblem): List<String> = if (problem == PlaybackProblem.Picture) picture else sound
}

internal fun playbackTraits(
    videoMime: String?,
    videoCodecs: String?,
    height: Int,
    hdr: List<String>,
    audioMime: String?,
    audioCodecs: String?,
    channels: Int,
): PlaybackTraits = PlaybackTraits(
    picture = narrowing(
        "picture",
        videoMime,
        when {
            height <= 0 -> null
            height <= 720 -> "hd"
            height <= 1200 -> "fullhd"
            height <= 2300 -> "4k"
            else -> "8k"
        },
        (hdr + listOfNotNull(videoCodecs?.profileOnly())).joinToString("+").ifEmpty { null },
    ),
    sound = narrowing("sound", audioMime, audioCodecs?.profileOnly(), channels.takeIf { it > 0 }?.toString()),
)

/** `hvc1.2.4.L153.B0` and `hvc1.2.4.L120.B0` need the same decoder: the level only follows the size. */
private fun String.profileOnly(): String? =
    lowercase().split('.').take(2).joinToString(".").ifBlank { null }

private fun narrowing(vararg parts: String?): List<String> =
    parts.filterNotNull().runningReduce { broader, part -> "$broader/$part" }

/**
 * Follows one source from its first problem to a remedy that holds, and teaches [RepairMemory] what came of each.
 * The surface asks what to do; the runtime reports how playback goes and resets it for another source.
 */
internal class PlaybackRepairs(
    private val memory: ProfileValue<RepairMemory> = RepairMemory.value,
    private val canSwitchEngine: () -> Boolean = { false },
    private val switchEngine: () -> Boolean = { false },
    private val onUnfixable: (PlaybackProblem) -> Unit = {},
) {
    private val tried = mutableSetOf<PlaybackRemedy>()
    private val givenUp = mutableSetOf<PlaybackProblem>()
    private var traits: PlaybackTraits? = null
    private var problem: PlaybackProblem? = null
    private var remedy: PlaybackRemedy? = null
    private var startChecked = false
    private var settled = false
    private var playedMs = 0L
    private var lastPositionMs: Long? = null

    fun reset() {
        tried.clear()
        givenUp.clear()
        traits = null
        problem = null
        startChecked = false
        begin(null)
    }

    /**
     * The remedy to try next for [found], or null when nothing in [local] or the other engine is left. The most
     * promising one comes first, going by what worked for this kind of video before.
     */
    fun next(found: PlaybackProblem, traits: PlaybackTraits, local: Set<PlaybackRemedy>): PlaybackRemedy? {
        this.traits = traits
        startChecked = true
        // A remedy is not to blame for a problem it was not meant for.
        if (remedy == null || problem == found) remember(found, remedy, worked = false)
        problem = found
        val options = if (canSwitchEngine()) local + PlaybackRemedy.OtherEngine else local
        val pick = (options - tried).maxByOrNull { memory.current.chance(traits.of(found), it, found) }
        if (pick == null) settled = true else start(pick)
        return pick
    }

    /** A remedy to begin with, when this kind of video keeps failing without it. Asked once per source. */
    fun startWith(traits: PlaybackTraits, local: Set<PlaybackRemedy>): PlaybackRemedy? {
        if (startChecked) return null
        startChecked = true
        this.traits = traits
        val options = if (canSwitchEngine()) local + PlaybackRemedy.OtherEngine else local
        for (known in PlaybackProblem.entries) {
            val pick = memory.current.sureRemedy(traits.of(known), options, known) ?: continue
            memory.update { it.skipped(traits.of(known)) }
            problem = known
            start(pick)
            return pick
        }
        return null
    }

    fun switchToOtherEngine(): Boolean = switchEngine()

    /** Nothing helps against [found]: says so once per source. */
    fun giveUp(found: PlaybackProblem) {
        if (givenUp.add(found)) onUnfixable(found)
    }

    /** Playback is at [positionMs]. Returns true once, when it has gone on long enough to judge. */
    fun onPlaying(positionMs: Long): Boolean {
        val step = positionMs - (lastPositionMs ?: positionMs)
        lastPositionMs = positionMs
        if (settled || traits == null) return false
        // A seek is not playback.
        if (step in 1..MAX_STEP_MS) playedMs += step
        return (playedMs >= PROOF_MS).also { if (it) settled = true }
    }

    /** What [onPlaying] found worth judging: whether a picture and a sound really came out. */
    fun judge(picture: Boolean, sound: Boolean) {
        fun works(what: PlaybackProblem) = if (what == PlaybackProblem.Picture) picture else sound
        val repaired = problem
        when {
            repaired == null -> PlaybackProblem.entries.filter(::works).forEach { remember(it, null, worked = true) }
            remedy != null -> remember(repaired, remedy, works(repaired))
        }
    }

    /** Playback stopped for good with [remedy] in place. */
    fun failed() {
        val at = problem
        if (!settled && remedy != null && at != null) remember(at, remedy, worked = false)
        settled = true
    }

    /** Someone chose the engine, or it changed for another reason: what follows says nothing about the remedy. */
    fun stopLearning() {
        settled = true
    }

    private fun start(pick: PlaybackRemedy) {
        tried += pick
        begin(pick)
    }

    private fun begin(pick: PlaybackRemedy?) {
        remedy = pick
        settled = false
        playedMs = 0L
        lastPositionMs = null
    }

    private fun remember(found: PlaybackProblem, action: PlaybackRemedy?, worked: Boolean) {
        val names = traits?.of(found) ?: return
        memory.update { it.learned(names, action, worked) }
    }

    private companion object {
        const val PROOF_MS = 20_000L
        const val MAX_STEP_MS = 5_000L
    }
}

/** The player screen's repairs; null where a video is only a preview. */
internal val LocalPlaybackRepairs = staticCompositionLocalOf<PlaybackRepairs?> { null }
