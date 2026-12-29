package com.nuvio.app.features.player

import kotlin.math.abs

/**
 * Where playback really got to. Right after a seek the engines report its target, before anything shows there, so a
 * seek past 90 % on a dead or silent link would count the title as watched without any of it having played.
 * The idea is from Nuvio Mobile (GPL-3.0).
 */
internal class ReachedPlaybackPosition {
    private var reachedMs = 0L
    private var seekTargetMs: Long? = null
    private var hasShown = false

    fun onLoad(startMs: Long) {
        reachedMs = startMs
        seekTargetMs = null
        hasShown = false
    }

    fun onSeek(targetMs: Long) {
        seekTargetMs = targetMs
        // Before anything has shown, a seek only moves the start.
        if (!hasShown) reachedMs = targetMs
    }

    /** Takes in what an engine reports, as it reports it. */
    fun observe(snapshot: PlayerPlaybackSnapshot) {
        if (snapshot.isEnded || snapshot.isOnItsWay) return
        // A position read just before the seek runs is still the old one: it does not reach the target.
        seekTargetMs = seekTargetMs?.takeIf { abs(snapshot.positionMs - it) > abs(snapshot.positionMs - reachedMs) }
        reachedMs = snapshot.positionMs
        hasShown = true
    }

    /** [snapshot] at the position to save or to report as watched. [brokeOff] is for a stream that died. */
    fun reached(snapshot: PlayerPlaybackSnapshot, brokeOff: Boolean): PlayerPlaybackSnapshot {
        if (!brokeOff && !snapshot.isOnItsWay) return snapshot
        val keptMs = seekTargetMs?.let { minOf(it, reachedMs) } ?: reachedMs
        return snapshot.copy(positionMs = keptMs)
    }

    private val PlayerPlaybackSnapshot.isOnItsWay: Boolean
        get() = isLoading || isOpening
}
