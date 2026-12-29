package com.nuvio.app.features.player

import com.nuvio.app.features.autosync.AutoSyncPlayerController
import com.nuvio.app.features.watching.domain.isShortPlaceholderDuration
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.player_error_ended_early
import org.jetbrains.compose.resources.getString
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.launch

/**
 * Tells a stream that broke off from one that finished. A server that closes the connection makes an engine report
 * the end, often at the full length, and without this the episode would count as watched and the next one would start.
 * The idea is from Nuvio Enhanced (GPL-3.0).
 */
internal class AbruptEndGuard(private val time: TimeSource = TimeSource.Monotonic) {
    private var seekTargetMs = 0L
    private var seekMark: TimeMark? = null
    private var keptPositionMs: Long? = null

    /** Whether the stream on screen broke off and is held at its last position. */
    val brokeOff: Boolean get() = keptPositionMs != null

    /** A seek to the last seconds ends the video at once, which is no broken stream. */
    fun onSeek(targetMs: Long) {
        seekTargetMs = targetMs
        seekMark = time.markNow()
    }

    fun reset() {
        seekMark = null
        keptPositionMs = null
    }

    /** [snapshot], or for a stream that broke off, the same moment paused at the last real position. */
    fun check(snapshot: PlayerPlaybackSnapshot, previous: PlayerPlaybackSnapshot?, onAbruptEnd: () -> Unit): PlayerPlaybackSnapshot {
        if (!snapshot.isEnded) {
            keptPositionMs = null
            return snapshot
        }
        if (keptPositionMs == null && previous != null && !previous.isEnded) {
            val durationMs = snapshot.durationMs.takeIf { it > 0L } ?: previous.durationMs
            val soughtMs = seekTargetMs.takeIf { seekMark?.let { mark -> mark.elapsedNow() < SeekWindow } == true }
            val lastMs = maxOf(previous.positionMs, soughtMs ?: 0L)
            // Without any position reported yet there is nothing to compare the end with.
            if (lastMs > 0L && durationMs > 0L && !isShortPlaceholderDuration(durationMs) && durationMs - lastMs > MinRemainingMs) {
                keptPositionMs = lastMs
                onAbruptEnd()
            }
        }
        val positionMs = keptPositionMs ?: return snapshot
        return snapshot.copy(
            isEnded = false,
            isPlaying = false,
            isLoading = false,
            positionMs = positionMs,
            bufferedPositionMs = positionMs,
        )
    }

    private companion object {
        const val MinRemainingMs = 60_000L
        val SeekWindow = 10.seconds
    }
}

/** A controller around another one, which may be able to do more than [PlayerEngineController] says. */
internal interface WrappingController {
    val engine: PlayerEngineController
}

/** This controller as a [T], such as one that can translate, also when it is wrapped by another one. Null when it isn't one. */
internal inline fun <reified T : Any> PlayerEngineController?.asA(): T? =
    this as? T ?: (this as? WrappingController)?.engine as? T

/** This controller, telling [guard] where the app seeks to. Subtitle sync still finds its own controller in it. */
internal fun PlayerEngineController.reportingSeeksTo(guard: AbruptEndGuard): PlayerEngineController =
    if (this is AutoSyncPlayerController) {
        SeekReportingAutoSyncController(this, this, guard)
    } else {
        SeekReportingController(this, guard)
    }

private class SeekReportingController(
    override val engine: PlayerEngineController,
    private val guard: AbruptEndGuard,
) : PlayerEngineController by engine, WrappingController {
    override fun seekTo(positionMs: Long) {
        guard.onSeek(positionMs)
        engine.seekTo(positionMs)
    }
}

private class SeekReportingAutoSyncController(
    override val engine: PlayerEngineController,
    autoSync: AutoSyncPlayerController,
    private val guard: AbruptEndGuard,
) : PlayerEngineController by engine, AutoSyncPlayerController by autoSync, WrappingController {
    override fun seekTo(positionMs: Long) {
        guard.onSeek(positionMs)
        engine.seekTo(positionMs)
    }
}

/** Another source goes on where this one stopped, when that setting is on. Otherwise the player says what happened. */
internal fun PlayerScreenRuntime.onAbruptEnd() {
    scope.launch {
        val message = getString(Res.string.player_error_ended_early)
        if (tryFallbackToNextSourceAfterError(message, afterStart = true)) return@launch
        shouldPlay = false
        errorMessage = message
        controlsVisible = !playerControlsLocked
    }
}
