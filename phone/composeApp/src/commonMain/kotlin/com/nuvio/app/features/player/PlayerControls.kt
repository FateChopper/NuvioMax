package com.nuvio.app.features.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import com.nuvio.app.core.ui.icons.AppIcons
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.core.ui.icons.rememberVectorPainter
import com.nuvio.app.foldable.player.rememberSkipTurn
import com.nuvio.app.foldable.player.SkipIcon
import com.nuvio.app.foldable.motion.FoldMotion
import com.nuvio.app.foldable.motion.SignSwap
import com.nuvio.app.foldable.motion.ComesAndGoes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContent
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.material.icons.automirrored.rounded.Toc
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import com.nuvio.app.core.ui.NuvioBackButton
import com.nuvio.app.core.ui.themePalette
import com.nuvio.app.core.ui.accentBrush
import com.nuvio.app.core.ui.gradientMask
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.features.livetv.LiveTvBadge
import com.nuvio.app.features.livetv.LocalPlayerLiveChannels
import com.nuvio.app.features.streams.StreamBadge
import com.nuvio.app.foldable.NarrowPlayerControls
import com.nuvio.app.foldable.PlayerWindowClass
import com.nuvio.app.foldable.currentPlayerWindowClass
import com.nuvio.app.foldable.playerTopBarActions
import com.nuvio.app.foldable.motion.pressScale
import com.nuvio.app.foldable.player.FoldFlatControls
import com.nuvio.app.foldable.player.FoldPlayerClock
import com.nuvio.app.foldable.player.FoldPlayerTitle
import com.nuvio.app.foldable.player.FoldTabletopControls
import com.nuvio.app.foldable.player.FoldTimeText
import com.nuvio.app.foldable.player.FoldTransportActions
import com.nuvio.app.foldable.player.foldGlassOverVideo
import com.nuvio.app.foldable.player.foldPlayerGlass
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.semantics.Role
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.core.i18n.localizedEpisodeTitle
import com.nuvio.app.core.ui.Feel

@Composable
internal fun PlayerControlsShell(
    title: String,
    streamTitle: String,
    providerName: String,
    seasonNumber: Int?,
    episodeNumber: Int?,
    episodeTitle: String?,
    playbackSnapshot: PlayerPlaybackSnapshot,
    displayedPositionMs: () -> Long,
    metrics: PlayerLayoutMetrics,
    momentsKey: String? = null,
    resizeMode: PlayerResizeMode,
    isLocked: Boolean,
    useLegacyLayout: Boolean = false,
    showRemainingTime: Boolean = false,
    onRuntimeClick: () -> Unit = {},
    releaseInfo: String? = null,
    badges: List<StreamBadge> = emptyList(),
    onNextEpisodeClick: (() -> Unit)? = null,
    onInteraction: () -> Unit = {},
    showPlaybackControls: Boolean = true,
    onLockToggle: () -> Unit,
    onBack: () -> Unit,
    onPartyClick: (() -> Unit)? = null,
    partyActive: Boolean = false,
    onTogglePlayback: () -> Unit,
    onSeekBack: () -> Unit,
    onSeekForward: () -> Unit,
    onResizeModeClick: () -> Unit,
    onSpeedClick: () -> Unit,
    onSubtitleClick: () -> Unit,
    onSubtitleLongClick: () -> Unit = {},
    onAudioClick: () -> Unit,
    onVideoSettingsClick: (() -> Unit)? = null,
    onSourcesClick: (() -> Unit)? = null,
    onEpisodesClick: (() -> Unit)? = null,
    chapters: List<PlayerChapter> = emptyList(),
    onChaptersClick: (() -> Unit)? = null,
    onOpenInExternalPlayer: (() -> Unit)? = null,
    onSubmitIntroClick: (() -> Unit)? = null,
    onSwitchEngineClick: (() -> Unit)? = null,
    onStreamInfoClick: () -> Unit = {},
    parentalWarnings: List<ParentalWarning> = emptyList(),
    showParentalGuide: Boolean = false,
    onParentalGuideAnimationComplete: () -> Unit = {},
    onScrubChange: (Long) -> Unit,
    onScrubFinished: (Long) -> Unit,
    horizontalSafePadding: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    foldLayout: Boolean = false,
    gestureController: PlayerGestureController? = null,
    onWake: () -> Unit = {},
    previewScrub: Boolean = false,
    showPreviewChapter: Boolean = false,
    sleepTimerLabel: String? = null,
    onSleepTimerClick: (() -> Unit)? = null,
    modalOpen: Boolean = false,
    promptRoom: PromptRoom = PromptRoom.None,
    bufferedPositionMs: () -> Long = { playbackSnapshot.bufferedPositionMs },
) {
    val currentPositionMs by rememberUpdatedState(displayedPositionMs)
    val currentBufferedMs by rememberUpdatedState(bufferedPositionMs)
    val clock = remember(playbackSnapshot.durationMs) {
        FoldPlayerClock({ currentPositionMs() }, { currentBufferedMs() }, playbackSnapshot.durationMs)
    }
    val scrub = rememberScrubTracking(onScrubChange, onScrubFinished, clock.positionMs)
    val controlActions: @Composable () -> List<PlayerControlAction> = {
        playerControlActions(
            playbackSnapshot = playbackSnapshot,
            resizeMode = resizeMode,
            onSubtitleClick = onSubtitleClick,
            onAudioClick = onAudioClick,
            onSourcesClick = onSourcesClick,
            onEpisodesClick = onEpisodesClick,
            onChaptersClick = onChaptersClick,
            onNextEpisodeClick = onNextEpisodeClick,
            onSpeedClick = onSpeedClick,
            onResizeModeClick = onResizeModeClick,
            onVideoSettingsClick = onVideoSettingsClick,
            onOpenInExternalPlayer = onOpenInExternalPlayer,
            onStreamInfoClick = onStreamInfoClick,
            onSubmitIntroClick = onSubmitIntroClick,
            onSubtitleLongClick = onSubtitleLongClick,
        )
    }
    val windowClass = currentPlayerWindowClass()
    if (windowClass != PlayerWindowClass.Full) {
        if (!showPlaybackControls) return
        NarrowPlayerControls(
            windowClass = windowClass,
            title = title,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            playbackSnapshot = playbackSnapshot,
            clock = clock,
            chapters = chapters,
            scrub = scrub,
            onTogglePlayback = onTogglePlayback,
            onSeekBack = onSeekBack,
            onSeekForward = onSeekForward,
            onSubtitleClick = onSubtitleClick,
            onSubtitleLongClick = onSubtitleLongClick,
            onBack = onBack,
            onInteraction = onInteraction,
            overflow = controlActions() + playerTopBarActions(onSleepTimerClick, onPartyClick, onSwitchEngineClick, onLockToggle, onBack),
            modalOpen = modalOpen,
            modifier = modifier,
        )
        return
    }
    if (!useLegacyLayout || foldLayout) {
        val nowPlaying = FoldPlayerTitle(title, seasonNumber, episodeNumber, episodeTitle, releaseInfo)
        val transport = FoldTransportActions(
            back = {
                onInteraction()
                onSeekBack()
            },
            toggle = {
                onInteraction()
                onTogglePlayback()
            },
            forward = {
                onInteraction()
                onSeekForward()
            },
        )
        val actions = controlActions()
        if (foldLayout) {
            FoldTabletopControls(
                title = nowPlaying,
                momentsKey = momentsKey,
                badges = badges,
                snapshot = playbackSnapshot,
                clock = clock,
                chapters = chapters,
                actions = actions + listOfNotNull(
                    onPartyClick?.let {
                        PlayerControlAction(
                            stringResource(Res.string.party_title), it, icon = Icons.Rounded.Groups,
                            tint = if (partyActive) MaterialTheme.colorScheme.primary else Color.White,
                        )
                    },
                    onSwitchEngineClick?.let {
                        PlayerControlAction(stringResource(Res.string.cd_switch_player_engine), it, icon = Icons.Filled.SwapHoriz)
                    },
                ),
                transport = transport,
                scrub = scrub,
                partyActive = partyActive,
                modalOpen = modalOpen,
                dimmed = !showPlaybackControls,
                previewScrub = previewScrub,
                showPreviewChapter = showPreviewChapter,
                remaining = showRemainingTime,
                onRemainingClick = onRuntimeClick,
                onInteraction = onInteraction,
                onBack = onBack,
                onLockToggle = onLockToggle,
                sleepTimerLabel = sleepTimerLabel,
                onSleepTimerClick = onSleepTimerClick,
                gestureController = gestureController,
                onWake = onWake,
                horizontalSafePadding = horizontalSafePadding,
                modifier = modifier,
                promptRoom = promptRoom,
            )
        } else {
            FoldFlatControls(
                title = nowPlaying,
                badges = badges,
                snapshot = playbackSnapshot,
                clock = clock,
                chapters = chapters,
                actions = actions,
                transport = transport,
                scrub = scrub,
                shown = showPlaybackControls,
                modalOpen = modalOpen,
                remaining = showRemainingTime,
                onRemainingClick = {
                    onInteraction()
                    onRuntimeClick()
                },
                onInteraction = onInteraction,
                onBack = onBack,
                metrics = metrics,
                horizontalSafePadding = horizontalSafePadding,
                parentalWarnings = parentalWarnings,
                showParentalGuide = showParentalGuide,
                onParentalGuideAnimationComplete = onParentalGuideAnimationComplete,
                modifier = modifier,
            ) { extras ->
                PlayerToolbar(
                    onLockToggle = onLockToggle,
                    onPartyClick = onPartyClick.takeIf { extras },
                    partyActive = partyActive,
                    onSwitchEngineClick = onSwitchEngineClick.takeIf { extras },
                    sleepTimerLabel = sleepTimerLabel,
                    onSleepTimerClick = onSleepTimerClick?.takeIf { extras }?.let {
                        {
                            onInteraction()
                            it()
                        }
                    },
                )
            }
        }
        return
    }
    // The centre controls and the title make way for the seek preview while scrubbing, and for an open panel.
    val makeWay = scrub.scrubbing || modalOpen
    val titleAlpha by animateFloatAsState(if (makeWay) 0f else 1f, tween(ScrubFadeMillis), label = "scrubTitleAlpha")
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.7f),
                            Color.Transparent,
                        ),
                    ),
                ),
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.7f),
                        ),
                    ),
                ),
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizontalSafePadding),
        ) {
            PlayerHeader(
                title = title,
                streamTitle = streamTitle,
                providerName = providerName,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                episodeTitle = episodeTitle,
                metrics = metrics,
                isLocked = isLocked,
                showActions = showPlaybackControls,
                onSubmitIntroClick = onSubmitIntroClick,
                parentalWarnings = parentalWarnings,
                showParentalGuide = showParentalGuide,
                onParentalGuideAnimationComplete = onParentalGuideAnimationComplete,
                onLockToggle = onLockToggle,
                onVideoSettingsClick = onVideoSettingsClick,
                onOpenInExternalPlayer = onOpenInExternalPlayer,
                onPartyClick = onPartyClick,
                partyActive = partyActive,
                sleepTimerLabel = sleepTimerLabel,
                onSleepTimerClick = onSleepTimerClick,
                onBack = onBack,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .graphicsLayer { alpha = titleAlpha }
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeContent.only(WindowInsetsSides.Top))
                    .padding(
                        start = metrics.horizontalPadding,
                        end = metrics.horizontalPadding,
                        top = metrics.verticalPadding / 4,
                    ),
            )

            AnimatedVisibility(
                visible = showPlaybackControls && !makeWay,
                enter = fadeIn(tween(ScrubFadeMillis)),
                exit = fadeOut(tween(ScrubFadeMillis)),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(bottom = metrics.centerLift),
            ) {
                ClearOfBookHinge {
                    CenterControls(
                        snapshot = playbackSnapshot,
                        metrics = metrics,
                        onSeekBack = onSeekBack,
                        onSeekForward = onSeekForward,
                        onTogglePlayback = onTogglePlayback,
                    )
                }
            }

            AnimatedVisibility(
                visible = showPlaybackControls,
                enter = fadeIn(FoldMotion.fade()) + slideInVertically(FoldMotion.settle()) { it / 3 },
                exit = fadeOut(FoldMotion.fade()) + slideOutVertically(FoldMotion.settle()) { it / 3 },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                ProgressControls(
                    playbackSnapshot = playbackSnapshot,
                    displayedPositionMs = displayedPositionMs(),
                    bufferedPositionMs = bufferedPositionMs(),
                    metrics = metrics,
                    resizeMode = resizeMode,
                    onScrubChange = scrub.onChange,
                    onScrubFinished = scrub.onFinished,
                    onResizeModeClick = onResizeModeClick,
                    onSpeedClick = onSpeedClick,
                    onSubtitleClick = onSubtitleClick,
                    onSubtitleLongClick = onSubtitleLongClick,
                    onAudioClick = onAudioClick,
                    onSourcesClick = onSourcesClick,
                    onEpisodesClick = onEpisodesClick,
                    chapters = chapters,
                    onChaptersClick = onChaptersClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = metrics.horizontalPadding)
                        .padding(bottom = metrics.sliderBottomOffset),
                )
            }
        }
    }
}

@Composable
private fun PlayerHeader(
    title: String,
    streamTitle: String,
    providerName: String,
    seasonNumber: Int?,
    episodeNumber: Int?,
    episodeTitle: String?,
    metrics: PlayerLayoutMetrics,
    isLocked: Boolean,
    showActions: Boolean,
    onSubmitIntroClick: (() -> Unit)?,
    parentalWarnings: List<ParentalWarning>,
    showParentalGuide: Boolean,
    onParentalGuideAnimationComplete: () -> Unit,
    onLockToggle: () -> Unit,
    onVideoSettingsClick: (() -> Unit)?,
    onOpenInExternalPlayer: (() -> Unit)?,
    onPartyClick: (() -> Unit)?,
    partyActive: Boolean,
    sleepTimerLabel: String?,
    onSleepTimerClick: (() -> Unit)?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val typeScale = MaterialTheme.nuvioTypeScale
    val metadataAlpha by animateFloatAsState(
        targetValue = if (!showParentalGuide && showActions) 1f else 0f,
        animationSpec = tween(durationMillis = if (!showParentalGuide && showActions) 260 else 160),
        label = "playerHeaderMetadataAlpha",
    )
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier.weight(1f),
            ) {
                Column(
                    modifier = Modifier.graphicsLayer { alpha = metadataAlpha },
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = title,
                        style = typeScale.titleLg.copy(
                            fontSize = metrics.titleSize,
                            lineHeight = metrics.titleSize * 1.16f,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (seasonNumber != null && episodeNumber != null && !episodeTitle.isNullOrBlank()) {
                        val displayEpisodeTitle = localizedEpisodeTitle(episodeTitle, episodeNumber) ?: episodeTitle
                        Text(
                            text = stringResource(
                                Res.string.compose_player_episode_title_format,
                                seasonNumber,
                                episodeNumber,
                                displayEpisodeTitle,
                            ),
                            style = typeScale.bodyMd.copy(
                                fontSize = metrics.episodeInfoSize,
                                lineHeight = metrics.episodeInfoSize * 1.3f,
                            ),
                            color = Color.White.copy(alpha = 0.9f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = streamTitle,
                            style = typeScale.labelSm.copy(
                                fontSize = metrics.metadataSize,
                                lineHeight = metrics.metadataSize * 1.25f,
                            ),
                            color = Color.White.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = providerName,
                            style = typeScale.labelSm.copy(
                                fontSize = metrics.metadataSize,
                                lineHeight = metrics.metadataSize * 1.25f,
                                fontStyle = FontStyle.Italic,
                            ),
                            color = Color.White.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                ParentalGuideOverlay(
                    warnings = parentalWarnings,
                    isVisible = showParentalGuide,
                    onAnimationComplete = onParentalGuideAnimationComplete,
                    contentPadding = PaddingValues(0.dp),
                )
            }

            AnimatedVisibility(showActions, enter = fadeIn(FoldMotion.fade()), exit = fadeOut(FoldMotion.fade())) {
                val gap = Modifier.padding(end = 10.dp)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ComesAndGoes(onSubmitIntroClick, gap) { open ->
                        PlayerHeaderIconButton(
                            icon = Icons.Rounded.Flag,
                            contentDescription = stringResource(Res.string.submit_intro_action),
                            buttonSize = metrics.headerIconSize + 16.dp,
                            iconSize = metrics.headerIconSize,
                            onClick = open,
                        )
                    }
                    ComesAndGoes(onOpenInExternalPlayer, gap) { open ->
                        PlayerHeaderIconButton(
                            icon = Icons.Filled.SwapHoriz,
                            contentDescription = stringResource(Res.string.streams_open_external_player),
                            buttonSize = metrics.headerIconSize + 16.dp,
                            iconSize = metrics.headerIconSize,
                            onClick = open,
                        )
                    }
                    ComesAndGoes(onPartyClick, gap) { open ->
                        PlayerHeaderIconButton(
                            icon = Icons.Rounded.Groups,
                            contentDescription = stringResource(Res.string.party_title),
                            buttonSize = metrics.headerIconSize + 16.dp,
                            iconSize = metrics.headerIconSize,
                            onClick = open,
                            tint = if (partyActive) MaterialTheme.colorScheme.primary else Color.White,
                        )
                    }
                    ComesAndGoes(onSleepTimerClick, gap) { open ->
                        SleepTimerButton(
                            label = sleepTimerLabel,
                            onClick = open,
                            size = metrics.headerIconSize + 16.dp,
                            iconSize = metrics.headerIconSize,
                            background = Color.Black.copy(alpha = 0.35f),
                        )
                    }
                    PlayerHeaderIconButton(
                        modifier = gap,
                        icon = if (isLocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                        contentDescription = if (isLocked) {
                            stringResource(Res.string.compose_player_unlock_controls)
                        } else {
                            stringResource(Res.string.compose_player_lock_controls)
                        },
                        buttonSize = metrics.headerIconSize + 16.dp,
                        iconSize = metrics.headerIconSize,
                        onClick = onLockToggle,
                    )
                    ComesAndGoes(onVideoSettingsClick, gap) { open ->
                        PlayerHeaderIconButton(
                            icon = Icons.Rounded.Build,
                            contentDescription = stringResource(Res.string.player_action_video_settings),
                            buttonSize = metrics.headerIconSize + 16.dp,
                            iconSize = metrics.headerIconSize,
                            onClick = open,
                        )
                    }
                    NuvioBackButton(
                        onClick = onBack,
                        containerColor = Color.Black.copy(alpha = 0.35f),
                        contentColor = Color.White,
                        buttonSize = metrics.headerIconSize + 16.dp,
                        iconSize = metrics.headerIconSize,
                        contentDescription = stringResource(Res.string.compose_player_close),
                    )
                }
            }
        }
    }
}

@Composable
internal fun PlayerHeaderIconButton(
    icon: ImageVector,
    contentDescription: String,
    buttonSize: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    tint: Color = Color.White,
    modifier: Modifier = Modifier,
) {
    val ink by animateColorAsState(tint, FoldMotion.fade(), label = "headerButton")
    Box(
        modifier = modifier
            .size(buttonSize)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.35f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        SignSwap(icon to contentDescription) { (sign, words) -> Icon(sign, words, Modifier.size(iconSize), ink) }
    }
}

@Composable
private fun CenterControls(
    snapshot: PlayerPlaybackSnapshot,
    metrics: PlayerLayoutMetrics,
    onSeekBack: () -> Unit,
    onSeekForward: () -> Unit,
    onTogglePlayback: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(metrics.centerGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SideControlButton(
            forward = false,
            metrics = metrics,
            onClick = onSeekBack,
        )
        PlayPauseControlButton(
            isPlaying = snapshot.isPlaying,
            isBuffering = snapshot.isLoading,
            metrics = metrics,
            onClick = onTogglePlayback,
        )
        SideControlButton(
            forward = true,
            metrics = metrics,
            onClick = onSeekForward,
        )
    }
}

@Composable
private fun SideControlButton(
    forward: Boolean,
    metrics: PlayerLayoutMetrics,
    onClick: () -> Unit,
) {
    val turn = rememberSkipTurn(forward)
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .clickable {
                turn.kick()
                onClick()
            }
            .padding(metrics.sideButtonPadding),
        contentAlignment = Alignment.Center,
    ) {
        SkipIcon(forward, turn, metrics.playIconSize)
    }
}

@Composable
internal fun PlayPauseControlButton(
    isPlaying: Boolean,
    isBuffering: Boolean,
    metrics: PlayerLayoutMetrics,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(metrics.playButtonPadding),
        contentAlignment = Alignment.Center,
    ) {
        SignSwap(if (isBuffering) null else isPlaying) { playing ->
            if (playing == null) {
                LoadingAnimation(size = metrics.playIconSize)
            } else {
                Icon(
                    painter = rememberVectorPainter(if (playing) AppIcons.Pause else AppIcons.Play),
                    contentDescription = stringResource(if (playing) Res.string.compose_action_pause else Res.string.detail_btn_play),
                    tint = Color.White,
                    modifier = Modifier.size(metrics.playIconSize),
                )
            }
        }
    }
}

@Composable
private fun ProgressControls(
    playbackSnapshot: PlayerPlaybackSnapshot,
    displayedPositionMs: Long,
    bufferedPositionMs: Long,
    metrics: PlayerLayoutMetrics,
    resizeMode: PlayerResizeMode,
    onScrubChange: (Long) -> Unit,
    onScrubFinished: (Long) -> Unit,
    onResizeModeClick: () -> Unit,
    onSpeedClick: () -> Unit,
    onSubtitleClick: () -> Unit,
    onSubtitleLongClick: () -> Unit,
    onAudioClick: () -> Unit,
    onSourcesClick: (() -> Unit)? = null,
    onEpisodesClick: (() -> Unit)? = null,
    chapters: List<PlayerChapter> = emptyList(),
    onChaptersClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val aspectRatioPainter = rememberVectorPainter(AppIcons.AspectRatio)
    val subtitlesPainter = rememberVectorPainter(AppIcons.Subtitles)
    val audioPainter = rememberVectorPainter(AppIcons.Audio)
    val sourcePainter = rememberVectorPainter(AppIcons.Streams)
    val episodesPainter = rememberVectorPainter(AppIcons.Episodes)

    Column(modifier = modifier) {
        PlayerChapterTitle(
            chapters = chapters,
            positionMs = { displayedPositionMs },
            modifier = Modifier.padding(horizontal = 14.dp),
        )
        val openChannels = LocalPlayerLiveChannels.current
        if (openChannels != null) LiveTvBadge(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) else PlayerSeekBar(
            durationMs = playbackSnapshot.durationMs,
            bufferedPositionMs = bufferedPositionMs,
            displayedPositionMs = displayedPositionMs,
            metrics = metrics,
            onScrubChange = onScrubChange,
            onScrubFinished = onScrubFinished,
            chapters = chapters,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.5f),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.border(
                    width = 1.dp,
                    color = Color.White.copy(alpha = 0.2f),
                    shape = RoundedCornerShape(24.dp),
                ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (openChannels != null) {
                        PlayerActionPillButton(
                            label = stringResource(Res.string.live_tv_channels),
                            icon = Icons.Rounded.LiveTv,
                            onClick = openChannels,
                        )
                    }
                    LocalPlayerExtraActions.current.forEach { action ->
                        PlayerActionPillButton(label = action.label, icon = action.icon, onClick = action.onClick)
                    }
                    PlayerActionPillButton(
                        label = stringResource(resizeMode.labelRes),
                        painter = aspectRatioPainter,
                        onClick = onResizeModeClick,
                    )
                    PlayerActionPillButton(
                        label = formatPlaybackSpeedLabel(playbackSnapshot.playbackSpeed),
                        icon = Icons.Filled.Speed,
                        onClick = onSpeedClick,
                    )
                    PlayerActionPillButton(
                        label = stringResource(Res.string.compose_player_subs),
                        painter = subtitlesPainter,
                        onClick = onSubtitleClick,
                        onLongClick = onSubtitleLongClick,
                    )
                    PlayerActionPillButton(
                        label = stringResource(Res.string.compose_player_audio),
                        painter = audioPainter,
                        onClick = onAudioClick,
                    )
                    if (onChaptersClick != null) {
                        PlayerActionPillButton(
                            label = stringResource(Res.string.compose_player_chapters),
                            icon = Icons.AutoMirrored.Rounded.Toc,
                            onClick = onChaptersClick,
                        )
                    }
                    if (onSourcesClick != null) {
                        PlayerActionPillButton(
                            label = stringResource(Res.string.compose_player_sources),
                            painter = sourcePainter,
                            onClick = onSourcesClick,
                        )
                    }
                    if (onEpisodesClick != null) {
                        PlayerActionPillButton(
                            label = stringResource(Res.string.compose_player_episodes),
                            painter = episodesPainter,
                            onClick = onEpisodesClick,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun PlayerSeekBar(
    durationMs: Long,
    displayedPositionMs: Long,
    metrics: PlayerLayoutMetrics,
    onScrubChange: (Long) -> Unit,
    onScrubFinished: (Long) -> Unit,
    modifier: Modifier = Modifier,
    chapters: List<PlayerChapter> = emptyList(),
    bufferedPositionMs: Long = 0L,
) {
    val seekDurationMs = durationMs.coerceAtLeast(1L)
    val seekDescription = stringResource(Res.string.player_seek_position)
    val seekState = remember(seekDurationMs) { SliderState(trackRange = 0f..seekDurationMs.toFloat()) }
    seekState.value = displayedPositionMs.coerceIn(0L, seekDurationMs).toFloat()
    Column(modifier = modifier) {
        Slider(
            modifier = Modifier
                .fillMaxWidth()
                .height(metrics.sliderTouchHeight)
                .graphicsLayer(scaleY = metrics.sliderScaleY)
                .semantics { contentDescription = seekDescription },
            state = seekState,
            onValueChange = { value -> onScrubChange(value.toLong()) },
            onValueChangeFinished = { onScrubFinished(displayedPositionMs.coerceIn(0L, seekDurationMs)) },
            enabled = durationMs > 0L,
            track = { sliderState ->
                PlayerProgressTrack(sliderState, chapters, durationMs, bufferedPositionMs)
            },
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .padding(top = 4.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TimePill(text = formatPlaybackTime(displayedPositionMs), fontSize = metrics.timeSize)
            TimePill(text = formatPlaybackTime(durationMs), fontSize = metrics.timeSize)
        }
    }
}

// The player already reports the buffer edge. Only paint the unplayed part,
// without fetching frames or adding a second slider, timer or player listener.
private fun Modifier.bufferedAhead(
    state: SliderState,
    durationMs: Long,
    bufferedPositionMs: Long,
): Modifier {
    if (durationMs <= 0L || bufferedPositionMs <= 0L) return this
    val end = bufferedPositionMs.coerceAtMost(durationMs).toFloat() / durationMs
    return drawWithContent {
        drawContent()
        val start = (state.value / durationMs).coerceIn(0f, 1f)
        if (end <= start) return@drawWithContent
        val left = if (layoutDirection == LayoutDirection.Rtl) 1f - end else start
        drawRoundRect(
            color = Color.White.copy(alpha = 0.32f),
            topLeft = Offset(size.width * left, 0f),
            size = Size(size.width * (end - start), size.height),
            cornerRadius = CornerRadius(size.height / 2f),
        )
    }
}

@Composable
private fun PlayerProgressTrack(
    sliderState: SliderState,
    chapters: List<PlayerChapter> = emptyList(),
    durationMs: Long = 0L,
    bufferedPositionMs: Long = 0L,
) {
    val palette = MaterialTheme.themePalette
    val inactiveTrackColors = SliderDefaults.colors(
        activeTrackColor = Color.Transparent,
        disabledActiveTrackColor = Color.Transparent,
    )
    val activeTrackColors = SliderDefaults.colors(
        activeTrackColor = Color.White,
        inactiveTrackColor = Color.Transparent,
        disabledActiveTrackColor = Color.White,
        disabledInactiveTrackColor = Color.Transparent,
    )

    Box(
        modifier = Modifier.drawWithContent {
            drawContent()
            if (durationMs <= 0L) return@drawWithContent
            val markWidth = 2.dp.toPx()
            chapters.forEach { chapter ->
                val fraction = chapter.startMs.toFloat() / durationMs
                if (fraction <= 0f || fraction >= 1f) return@forEach
                drawRect(
                    color = Color.Black.copy(alpha = 0.6f),
                    topLeft = Offset(size.width * fraction - markWidth / 2f, 0f),
                    size = Size(markWidth, size.height),
                )
            }
        },
    ) {
        SliderDefaults.Track(
            sliderState = sliderState,
            modifier = Modifier.bufferedAhead(sliderState, durationMs, bufferedPositionMs),
            colors = inactiveTrackColors,
        )
        SliderDefaults.Track(
            sliderState = sliderState,
            modifier = Modifier.gradientMask(palette.accentBrush()),
            colors = activeTrackColors,
        )
    }
}

@Composable
internal fun LockedPlayerOverlay(
    playbackSnapshot: PlayerPlaybackSnapshot,
    displayedPositionMs: () -> Long,
    bufferedPositionMs: () -> Long,
    metrics: PlayerLayoutMetrics,
    horizontalSafePadding: androidx.compose.ui.unit.Dp,
    onUnlock: () -> Unit,
    showRemainingTime: Boolean = false,
    modifier: Modifier = Modifier,
    lockModifier: Modifier = Modifier,
    barModifier: Modifier = Modifier,
) {
    val glass = foldGlassOverVideo()
    Box(modifier = modifier.fillMaxSize()) {
        ClearOfBookHinge(Modifier.align(Alignment.Center)) {
            val press = remember { MutableInteractionSource() }
            Row(
                modifier = lockModifier
                    .pressScale(press, Feel.Off)
                    .foldPlayerGlass(glass)
                    .clickable(press, LocalIndication.current, role = Role.Button, onClick = onUnlock)
                    .height(64.dp)
                    .padding(start = 20.dp, end = 28.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = stringResource(Res.string.compose_player_unlock_controls),
                    tint = Color.White,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(Res.string.compose_player_tap_to_unlock),
                    style = MaterialTheme.nuvioTypeScale.bodyLg.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                )
            }
        }
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(playerTimelineBottomInsets(metrics))
                .padding(horizontal = horizontalSafePadding + 20.dp)
                .then(barModifier)
                .foldPlayerGlass(glass)
                .padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlayerTimeline(
                durationMs = playbackSnapshot.durationMs,
                displayedPositionMs = displayedPositionMs,
                bufferedPositionMs = bufferedPositionMs,
                onScrubChange = {},
                onScrubFinished = {},
                enabled = false,
                modifier = Modifier.weight(1f).padding(end = 16.dp),
            )
            LockedTime(displayedPositionMs, playbackSnapshot.durationMs, showRemainingTime)
        }
    }
}

@Composable
private fun LockedTime(positionMs: () -> Long, durationMs: Long, showRemainingTime: Boolean) {
    if (LocalPlayerLiveChannels.current == null) FoldTimeText(formatPlaybackRuntime(positionMs(), durationMs, showRemainingTime))
}

@Composable
private fun TimePill(
    text: String,
    fontSize: androidx.compose.ui.unit.TextUnit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.5f))
            .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.nuvioTypeScale.labelSm.copy(
                fontSize = fontSize,
                lineHeight = fontSize * 1.25f,
                fontWeight = FontWeight.Medium,
            ),
            color = Color.White,
        )
    }
}

@Composable
private fun PlayerActionPillButton(
    label: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    painter: Painter? = null,
    onLongClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(22.dp))
            .combinedClickable(onLongClick = onLongClick, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            painter != null -> Icon(
                painter = painter,
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(18.dp),
            )

            icon != null -> Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.nuvioTypeScale.labelSm,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            softWrap = false,
        )
    }
}

/** How fast the centre controls and the title fade out of the way of a timeline drag or a panel, and back. */
internal const val ScrubFadeMillis = 150

/** Whether the user is dragging the timeline: [onChange] starts a scrub, from [originMs], and [onFinished] ends it. */
@Stable
internal class ScrubTracking(
    onScrubChange: State<(Long) -> Unit>,
    onScrubFinished: State<(Long) -> Unit>,
    positionMs: State<() -> Long>,
) {
    var scrubbing by mutableStateOf(false)
        private set
    var originMs = 0L
        private set
    val onChange: (Long) -> Unit = {
        if (!scrubbing) originMs = positionMs.value()
        scrubbing = true
        onScrubChange.value(it)
    }
    val onFinished: (Long) -> Unit = {
        scrubbing = false
        onScrubFinished.value(it)
    }
}

@Composable
internal fun rememberScrubTracking(
    onScrubChange: (Long) -> Unit,
    onScrubFinished: (Long) -> Unit,
    positionMs: () -> Long = { 0L },
): ScrubTracking {
    val position = rememberUpdatedState(positionMs)
    val change = rememberUpdatedState(onScrubChange)
    val finished = rememberUpdatedState(onScrubFinished)
    return remember { ScrubTracking(change, finished, position) }
}
