package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.nuvio.app.FoldOptions
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.foldable.player.FoldListening
import com.nuvio.app.foldable.player.FoldPlayerClock
import com.nuvio.app.foldable.player.FoldRemote
import com.nuvio.app.foldable.player.FoldTransportActions
import com.nuvio.app.foldable.player.FollowFolding
import com.nuvio.app.foldable.player.LocalTent
import kotlinx.coroutines.delay

/** Whether folding the phone now leaves something to listen to: a video of this phone that is meant to play. */
internal val PlayerScreenRuntime.canListen: Boolean
    get() = shouldPlay && (playbackSnapshot.isPlaying || playbackSnapshot.isLoading) && initialLoadCompleted && errorMessage == null &&
        !playerControlsLocked && castTarget == null && !playbackSnapshot.isEnded

/** Folding the phone while a video plays turns the cover into a remote; opening it brings the picture back. */
@Composable
internal fun PlayerScreenRuntime.RenderListening(isInPip: Boolean) {
    FollowFolding(
        onShut = { if (FoldOptions.listening && canListen) listening = true },
        onOpen = { listening = false },
    )
    // Stood up as a tent it is there to be watched, and what asks something of the user must be seen.
    val stops = LocalTent.current || errorMessage != null || castTarget != null || stillWatchingCountdown != null ||
        stillSnapshot.isEnded && nextEpisodeInfo == null
    LaunchedEffect(stops) { if (stops) listening = false }
    val shown = listening && !stops && !isInPip
    val scrub = rememberScrubTracking(::scrubTo, ::finishScrubAt, displayedPositionMs)
    PlatformBackHandler(enabled = shown) { listening = false }
    LaunchedEffect(Unit) {
        // What saves the progress while the player is on screen stands still with the screen off.
        while (true) {
            delay(SaveEveryMs)
            if (listening && playbackSnapshot.isPlaying && initialSeekApplied) persistPlaybackProgressTick()
        }
    }
    // The next episode, and what a party does, needs a screen that is on.
    val goesOn = playerSettingsUiState.streamAutoPlayNextEpisodeEnabled && nextEpisodeInfo?.hasAired == true || isPartySynced
    FoldListening(shown, screenRests = !goesOn, onTouch = { extendSleep?.invoke() }) {
        FoldRemote(
            title = title,
            episode = activeEpisodeTitle?.takeIf { activeEpisodeNumber != null },
            art = poster ?: background,
            playing = stillSnapshot.isPlaying,
            loading = stillSnapshot.isLoading,
            clock = FoldPlayerClock(displayedPositionMs, bufferedPositionMs, stillSnapshot.durationMs),
            chapters = chapters,
            transport = FoldTransportActions(back = { seekBy(-10_000L) }, toggle = { togglePlayback() }, forward = { seekBy(10_000L) }),
            scrub = scrub,
            remaining = showRemainingTime,
            onRemainingClick = { showRemainingTime = !showRemainingTime },
            onNext = if (canPlayNext) { { if (!partyBlocksControl()) playNextEpisode() } } else null,
            onWatch = { listening = false },
        )
    }
}

private const val SaveEveryMs = 10_000L

internal val PlayerScreenRuntime.canPlayNext: Boolean
    get() = nextEpisodeInfo?.hasAired == true && !nextEpisodeAutoPlaySearching && nextEpisodeAutoPlayCountdown == null

internal fun PlayerScreenRuntime.scrubTo(positionMs: Long) {
    isScrubbingTimeline = true
    scrubbingPositionMs = positionMs
}

internal fun PlayerScreenRuntime.finishScrubAt(positionMs: Long) {
    val targetMs = if (isPartyControlLocked) ownSeekTarget(positionMs) else positionMs
    if (targetMs == null) {
        isScrubbingTimeline = false
        scrubbingPositionMs = null
        return
    }
    finishTimelineScrub(targetMs)
    playerController?.seekTo(targetMs)
    scheduleProgressSyncAfterSeek()
    publishPartyPlayback(positionMs = targetMs)
}
