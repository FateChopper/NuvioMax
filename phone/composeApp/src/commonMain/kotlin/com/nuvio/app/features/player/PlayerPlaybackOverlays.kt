package com.nuvio.app.features.player

import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.nuvio.app.foldable.motion.FoldMotion
import com.nuvio.app.foldable.motion.PlaybackFlight
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember

@Composable
internal fun BoxScope.PlayerPlaybackOverlays(
    playerControlsLocked: Boolean,
    useLegacyLayout: Boolean,
    lockedOverlayVisible: Boolean,
    showRemainingTime: Boolean = false,
    playbackSnapshot: PlayerPlaybackSnapshot,
    displayedPositionMs: () -> Long,
    bufferedPositionMs: () -> Long = { 0L },
    metrics: PlayerLayoutMetrics,
    horizontalSafePadding: Dp,
    onUnlock: () -> Unit,
    showOpeningOverlay: Boolean,
    openingFlight: PlaybackFlight? = null,
    backdropArtwork: String?,
    title: String,
    onBackWithProgress: () -> Unit,
    currentGestureFeedback: GestureFeedbackState?,
    renderedGestureFeedback: GestureFeedbackState?,
    errorMessage: String?,
    onDismissError: () -> Unit,
) {
    AnimatedVisibility(
        visible = playerControlsLocked && lockedOverlayVisible,
        enter = fadeIn(FoldMotion.fade()),
        exit = fadeOut(FoldMotion.fade()),
    ) {
        LockedPlayerOverlay(
            playbackSnapshot = playbackSnapshot,
            displayedPositionMs = displayedPositionMs,
            bufferedPositionMs = bufferedPositionMs,
            metrics = metrics,
            horizontalSafePadding = horizontalSafePadding,
            onUnlock = onUnlock,
            showRemainingTime = showRemainingTime,
            modifier = Modifier.fillMaxSize(),
            lockModifier = Modifier.animateEnterExit(scaleIn(FoldMotion.lively(), 0.8f), scaleOut(FoldMotion.fade(), 0.9f)),
            barModifier = Modifier.animateEnterExit(slideInVertically(FoldMotion.settle()) { it / 2 }, slideOutVertically(FoldMotion.settle()) { it / 2 }),
        )
    }

    AnimatedVisibility(
        visible = showOpeningOverlay,
        enter = fadeIn(FoldMotion.fade()),
        exit = fadeOut(FoldMotion.intoVideo()),
    ) {
        OpeningOverlay(
            artwork = backdropArtwork,
            title = title,
            onBack = onBackWithProgress,
            horizontalSafePadding = horizontalSafePadding,
            modifier = Modifier.fillMaxSize(),
            flight = openingFlight,
        )
    }

    PlayerGestureOverlay(
        currentFeedback = currentGestureFeedback,
        renderedFeedback = renderedGestureFeedback,
        useLegacyLayout = useLegacyLayout,
        horizontalSafePadding = horizontalSafePadding,
        horizontalPadding = metrics.horizontalPadding,
    )

    val lastError = remember { mutableStateOf("") }
    if (errorMessage != null) lastError.value = errorMessage
    AnimatedVisibility(
        visible = errorMessage != null,
        enter = fadeIn(FoldMotion.fade()),
        exit = fadeOut(FoldMotion.fade()),
    ) {
        ErrorModal(
            message = errorMessage ?: lastError.value,
            answers = errorMessage != null,
            onDismiss = onDismissError,
        )
    }
}
