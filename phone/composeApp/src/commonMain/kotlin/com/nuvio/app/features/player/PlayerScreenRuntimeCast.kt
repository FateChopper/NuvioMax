package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import com.nuvio.app.features.cast.CastMedia
import com.nuvio.app.features.cast.CastPicker
import com.nuvio.app.features.cast.CastPlatform
import com.nuvio.app.features.cast.CastPlayerSurface
import com.nuvio.app.features.cast.CastProblem
import com.nuvio.app.features.cast.CastRepository
import com.nuvio.app.features.cast.CastTarget
import com.nuvio.app.features.cast.PlayerCastButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.cast_problem_cannot_play
import nuvio.composeapp.generated.resources.cast_problem_unreachable
import org.jetbrains.compose.resources.getString

/** A TV can't be handed keys, or a picture and its sound from two places. */
@Composable
internal fun PlayerScreenRuntime.castButton(): PlayerCastButton? {
    val possible = CastPlatform.available && activeStream?.behaviorHints?.clearKeys == null && activeSourceAudioUrl == null
    val active = castTarget != null
    return remember(possible, active) {
        if (possible || active) PlayerCastButton(active) { showCastPicker = true } else null
    }
}

@Composable
internal fun PlayerScreenRuntime.BindCast() {
    LaunchedEffect(Unit) {
        // Also turned off from the notification.
        CastRepository.target.collect { if (it == null) playOn(null, play = false) }
    }
    LaunchedEffect(castTarget) {
        // Not tied to what is on screen, which stands still while the phone is locked.
        while (castTarget != null) {
            delay(1_000L)
            if (playbackSnapshot.isPlaying && initialSeekApplied) persistPlaybackProgressTick()
        }
    }
    DisposableEffect(Unit) {
        onDispose { CastRepository.disconnect() }
    }
    if (showCastPicker) {
        CastPicker(
            target = castTarget,
            onPick = {
                showCastPicker = false
                playOn(it)
            },
            onStop = {
                showCastPicker = false
                playOn(null)
            },
            onDismiss = { showCastPicker = false },
        )
    }
}

@Composable
internal fun PlayerScreenRuntime.CastSurface(
    target: CastTarget,
    sourceUrl: String,
    playWhenReady: Boolean,
    modifier: Modifier,
    isCurrent: () -> Boolean,
    onSnapshot: (PlayerPlaybackSnapshot) -> Unit,
) {
    CastPlayerSurface(
        target = target,
        media = remember(sourceUrl) {
            CastMedia(
                url = sourceUrl,
                headers = sanitizePlaybackHeaders(activeSourceHeaders),
                streamType = activeStreamType,
                title = title,
                subtitle = activeEpisodeTitle?.takeIf { activeEpisodeNumber != null },
                artworkUrl = background ?: poster,
                isLive = isLiveTv,
                startPositionMs = activeInitialPositionMs,
            )
        },
        playWhenReady = playWhenReady,
        readSubtitle = { url ->
            if (subtitleFiles.any { it.url == url }) readSubtitleFileText(url)
            else httpGetTextWithHeaders(url = url, headers = sanitizePlaybackHeaders(activeSourceHeaders))
        },
        onStarted = {
            // A place kept as a share of the whole is found once the length is known.
            if (isCurrent() && (activeInitialPositionMs > 0L || (activeInitialProgressFraction ?: 0f) <= 0f)) initialSeekApplied = true
        },
        onControllerReady = {
            if (isCurrent()) {
                playerController = it
                playerControllerSourceUrl = activeSourceUrl
            }
        },
        onSnapshot = { if (isCurrent()) onSnapshot(it) },
        onProblem = { problem ->
            if (isCurrent()) {
                // Nobody asked this phone to play aloud.
                playOn(null, play = false)
                scope.launch {
                    when (problem) {
                        CastProblem.CannotPlay -> NuvioToastController.show(getString(Res.string.cast_problem_cannot_play))
                        CastProblem.Unreachable -> NuvioToastController.show(getString(Res.string.cast_problem_unreachable))
                        CastProblem.Ended -> Unit
                    }
                }
            }
        },
        modifier = modifier,
    )
}
