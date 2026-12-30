package com.nuvio.app.features.player

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.player.skip.NextEpisodeCard
import com.nuvio.app.features.player.skip.NextEpisodeInfo
import com.nuvio.app.features.player.skip.SkipInterval
import com.nuvio.app.features.player.skip.SkipIntroButton
import com.nuvio.app.foldable.PlayerWindowClass
import com.nuvio.app.foldable.currentPlayerWindowClass
import com.nuvio.app.foldable.dock.FoldDockSide
import com.nuvio.app.foldable.motion.FoldMotion
import com.nuvio.app.foldable.player.FoldPromptShortWindow
import com.nuvio.app.foldable.player.TabletopRow
import com.nuvio.app.foldable.player.foldClearOfCard
import com.nuvio.app.foldable.player.foldGlassOverLight
import com.nuvio.app.foldable.player.foldGlassOverVideo
import com.nuvio.app.foldable.player.inTabletopRow

/** What the prompts take from the row at the top of the tabletop controls, or that they stand [AboveBar] and take nothing. */
internal enum class PromptRoom { None, AboveBar, Title, Row }

/**
 * What the player asks while a title runs: whether to skip a part, to go on with the next episode, or whether anyone is
 * still watching. They stand at the bottom of the picture. With [tabletop] this is laid out over the controls in the
 * lower half instead, where the hands are: the prompts take the title's place there, and [onRoom] says so. A narrow window
 * has other controls ([PlayerWindowClass.Compact]) and room above their bar, so there the prompts stand right over the bar.
 */
@Composable
internal fun PlayerPrompts(
    playerControlsLocked: Boolean,
    hand: FoldDockSide,
    metrics: PlayerLayoutMetrics,
    initialLoadCompleted: Boolean,
    pausedOverlayVisible: Boolean,
    activeSkipInterval: SkipInterval?,
    skipsToPostCredits: Boolean,
    skipIntervalDismissed: Boolean,
    controlsVisible: Boolean,
    onSkipInterval: (SkipInterval) -> Unit,
    onDismissSkipInterval: () -> Unit,
    sliderEdgePadding: Dp,
    overlayBottomPadding: Dp,
    isSeries: Boolean,
    nextEpisodeInfo: NextEpisodeInfo?,
    showNextEpisodeCard: Boolean,
    nextEpisodeAutoPlaySearching: Boolean,
    nextEpisodeAutoPlayCountdown: Int?,
    blurUnwatchedEpisodes: Boolean,
    onPlayNextEpisode: () -> Unit,
    onDismissNextEpisode: () -> Unit,
    stillWatchingCountdown: Int?,
    onContinueStillWatching: () -> Unit,
    onExitStillWatching: () -> Unit,
    modifier: Modifier = Modifier,
    tabletop: Boolean = false,
    onRoom: (PromptRoom) -> Unit = {},
    filmSuggestions: @Composable (Modifier) -> Unit = {},
) {
    val inRow = tabletop && currentPlayerWindowClass() == PlayerWindowClass.Full
    val aboveBar = tabletop && !inRow
    BoxWithConstraints(
        modifier.fillMaxSize().then(if (inRow) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) else Modifier),
    ) {
        val row = TabletopRow.of(maxHeight)
        val besideTitle = maxWidth - (sliderEdgePadding.coerceAtLeast(TabletopRow.Edge) + row.button + PromptGap) * 2
        val nextEpisodeVisible = isSeries && nextEpisodeInfo != null && (!playerControlsLocked || stillWatchingCountdown != null) &&
            (showNextEpisodeCard || nextEpisodeAutoPlaySearching || nextEpisodeAutoPlayCountdown != null || stillWatchingCountdown != null)
        // The question has two answers beside it, which a narrow title's place does not hold.
        val wholeRow = inRow && nextEpisodeVisible && stillWatchingCountdown != null && besideTitle < QuestionWidth
        // A leaving question keeps its place and its spacing, or its words would wrap anew while it fades.
        var asked by remember { mutableStateOf(false) }
        if (nextEpisodeVisible) asked = stillWatchingCountdown != null
        val heldRow = asked && besideTitle < QuestionWidth
        val questionRoom = if (inRow) besideTitle else maxWidth - sliderEdgePadding * 2
        val rowWidth = if (heldRow) maxWidth - TabletopRow.Edge * 2 else besideTitle
        // The question stands alone: with Skip beside it, it would reach over back and the lock.
        val skipAway = nextEpisodeVisible && (stillWatchingCountdown != null || inRow && rowWidth < BothWidth || aboveBar && maxHeight < BothHeight)
        val skipWidth = if (nextEpisodeVisible) rowWidth - CardWidth - PromptGap else besideTitle
        var cardSize by remember { mutableStateOf(IntSize.Zero) }
        var skipSize by remember { mutableStateOf(IntSize.Zero) }
        var skipShown by remember { mutableStateOf(false) }
        val cardThere = animateFloatAsState(if (nextEpisodeVisible) 1f else 0f, FoldMotion.settle(), label = "cardThere")
        val skipThere = animateFloatAsState(if (skipShown) 1f else 0f, FoldMotion.settle(), label = "skipThere")
        val room = when {
            !tabletop || !nextEpisodeVisible && !skipShown -> PromptRoom.None
            aboveBar -> PromptRoom.AboveBar
            wholeRow -> PromptRoom.Row
            else -> PromptRoom.Title
        }
        SideEffect { onRoom(room) }

        val short = !tabletop && LocalWindowInfo.current.containerDpSize.height < FoldPromptShortWindow
        val bottom by animateDpAsState(
            targetValue = if (controlsVisible || aboveBar) {
                overlayBottomPadding + if (short) 6.dp else if (aboveBar) 24.dp else 16.dp
            } else {
                playerTimelineBottomInsets(metrics).asPaddingValues().calculateBottomPadding() + 16.dp
            },
            animationSpec = FoldMotion.settle(),
            label = "promptBottom",
        )
        val glass = if (tabletop) foldGlassOverLight() else foldGlassOverVideo()
        val cardSide = if (hand == FoldDockSide.Left) Alignment.BottomStart else Alignment.BottomEnd

        SkipIntroButton(
            interval = if (playerControlsLocked || !initialLoadCompleted || skipAway || (pausedOverlayVisible && !controlsVisible)) null else activeSkipInterval,
            skipsToPostCredits = skipsToPostCredits,
            dismissed = skipIntervalDismissed,
            controlsVisible = controlsVisible,
            onSkip = { activeSkipInterval?.let(onSkipInterval) },
            onDismiss = onDismissSkipInterval,
            glass = glass,
            wraps = inRow,
            onShown = { skipShown = it },
            modifier = if (inRow) {
                Modifier.inTabletopRow(this, row, skipWidth.coerceAtLeast(0.dp)) { -(cardSize.width + PromptGap.toPx()) / 2 * cardThere.value }
            } else {
                Modifier
                    .align(if (hand == FoldDockSide.Right) Alignment.BottomEnd else Alignment.BottomStart)
                    .padding(bottom = bottom)
                    .padding(horizontal = sliderEdgePadding)
                    .foldClearOfCard(hand, { cardSize }, cardThere::value)
            }.onSizeChanged { if (it.width > 0) skipSize = it },
        )

        if (isSeries) {
            NextEpisodeCard(
                nextEpisode = nextEpisodeInfo,
                visible = nextEpisodeVisible,
                isAutoPlaySearching = nextEpisodeAutoPlaySearching,
                autoPlayCountdownSec = nextEpisodeAutoPlayCountdown,
                stillWatchingCountdownSec = stillWatchingCountdown,
                blurred = blurUnwatchedEpisodes && nextEpisodeInfo?.isWatched == false,
                compact = short || tabletop,
                lowQuestion = tabletop || questionRoom < PictureQuestionWidth,
                tight = asked && questionRoom < QuestionWidth,
                glass = glass,
                onPlayNext = if (stillWatchingCountdown != null) onContinueStillWatching else onPlayNextEpisode,
                onDismiss = if (stillWatchingCountdown != null) onExitStillWatching else onDismissNextEpisode,
                modifier = if (inRow) {
                    Modifier.inTabletopRow(this, row, rowWidth) { (skipSize.width + PromptGap.toPx()) / 2 * skipThere.value }
                } else {
                    Modifier.align(cardSide).padding(bottom = bottom).padding(horizontal = sliderEdgePadding)
                }.onSizeChanged { if (it.width > 0) cardSize = it },
            )
        } else {
            filmSuggestions(Modifier.align(cardSide).padding(bottom = bottom).padding(horizontal = sliderEdgePadding))
        }
    }
}

private val PromptGap = 12.dp
private val QuestionWidth = 400.dp
private val BothWidth = 480.dp

/** Below this, Skip above the card would reach the title at the top of a narrow lower half. */
private val BothHeight = 420.dp

/** Below this the question has no room for the episode's picture beside its two answers. */
private val PictureQuestionWidth = 440.dp

/** As wide as the next episode's card gets when it is compact. */
private val CardWidth = 250.dp
