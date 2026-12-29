package com.nuvio.app.features.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi

/**
 * Keeps a live channel from standing still. A server sends a channel only as fast as it plays, so what is loaded ahead at
 * the start is all there ever is, and a hiccup longer than that stops the picture. Here the channel plays a little slower
 * than it arrives until enough is ahead.
 *
 * The same rules as in `steady.rs` of the TV and desktop app, which has this file too. Its tests are in the phone app.
 */
internal class Steady {
    /** [again]: nothing comes any more, so it takes a new connection. */
    class Advice(val speed: Float, val again: Boolean)

    private var stops = 0
    private var slow = true
    /** Since when it stands still. */
    private var stillSince: Long? = null
    /** The speed the player was last told. It may not take it, as with sound that goes out undecoded. */
    var told = NORMAL

    /** The speed as the viewer knows it. */
    fun shown(speed: Float): Float = if (speed == told) NORMAL else speed

    /** Called several times a second once the channel shows its picture. [ahead] is how much is loaded. */
    fun look(ahead: Long, waiting: Boolean, now: Long): Advice {
        var again = false
        val since = stillSince
        when {
            !waiting -> stillSince = null
            since == null -> {
                stillSince = now
                stops++
            }
            now - since > STUCK -> {
                stillSince = now
                again = true
            }
        }
        val goal = GOALS[stops.coerceAtMost(GOALS.lastIndex)]
        // Between the two it stays as it is, because a speed that changes all the time is heard.
        if (ahead >= goal) slow = false else if (ahead < goal / 2) slow = true
        val speed = if (!slow) NORMAL else if (ahead < ALMOST_NOTHING) SLOWEST else SLOW
        return Advice(speed, again)
    }

    /** It was paused or taken away, which is no hiccup. */
    fun rest() {
        stillSince = null
    }

    companion object {
        /** How much should be ahead. The next one is for a channel that stood still again. */
        private val GOALS = longArrayOf(5_000, 8_000, 12_000, 18_000)
        const val NORMAL = 1f
        /** Slower than this is heard. */
        const val SLOW = 0.97f
        /** With almost nothing ahead, the next hiccup would be seen, which is worse. */
        const val SLOWEST = 0.95f
        private const val ALMOST_NOTHING = 2_000L
        /** Standing still for longer than this, the connection isn't coming back by itself. */
        private const val STUCK = 12_000L
    }
}

/** How a channel is doing at the moment. */
internal enum class ChannelLine { Plays, Waits, BrokeOff }

/** Says how long to wait before a channel that broke off is opened again. */
internal class ChannelReconnects {
    private var tries = 0
    private var playsSince: Long? = null

    /** Null when it broke off again and again without playing in between, so it is really over. */
    fun next(): Long? {
        playsSince = null
        return if (tries >= MOST_TRIES) null else tries++ * 1_000L
    }

    /** Called several times a second. A channel that plays for a while has come back. */
    fun look(plays: Boolean, now: Long) {
        val since = if (plays) playsSince ?: now else null
        playsSince = since
        if (since != null && now - since >= PLAYS_AGAIN) tries = 0
    }

    private companion object {
        const val MOST_TRIES = 5
        const val PLAYS_AGAIN = 10_000L
    }
}

/** What the viewer reads when a channel is really over. */
@OptIn(UnstableApi::class)
internal suspend fun channelOverMessage(): String =
    PlaybackException("The channel fell silent", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT).toDisplayMessage()

/** Lets a channel that shows its picture follow [steady]. True when it needs a new connection. */
@OptIn(UnstableApi::class)
internal fun Player.keepSteady(steady: Steady, now: Long): Boolean {
    val waiting = playbackState == Player.STATE_BUFFERING
    if (!playWhenReady || !waiting && playbackState != Player.STATE_READY) {
        steady.rest()
        return false
    }
    // The viewer, or who they watch with, chose another speed.
    if (playbackParameters.speed.let { it != Steady.NORMAL && it != steady.told }) return false
    val advice = steady.look(totalBufferedDuration, waiting, now)
    // A channel in pieces takes the oldest away, and slower it would come closer to that end.
    val atTheEnd = isCurrentMediaItemDynamic && duration != C.TIME_UNSET && currentPosition < OLDEST
    val speed = if (atTheEnd) Steady.NORMAL else advice.speed
    if (speed != steady.told) {
        steady.told = speed
        setPlaybackSpeed(speed)
    }
    return advice.again
}

private const val OLDEST = 8_000L
