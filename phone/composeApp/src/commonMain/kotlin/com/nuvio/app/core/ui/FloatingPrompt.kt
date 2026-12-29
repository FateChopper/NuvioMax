package com.nuvio.app.core.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.foldable.motion.pressScale
import com.nuvio.app.foldable.motion.rememberWatchedLine
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.foldable.motion.FoldMotion
import com.nuvio.app.foldable.motion.swipeAway
import com.nuvio.app.foldable.player.promptFrameRate
import com.nuvio.app.foldable.player.promptPart
import com.nuvio.app.foldable.player.promptPicture
import com.nuvio.app.foldable.player.rememberPromptArrival
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.floating_prompt_continue_where_left_off
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

private const val AutoDismissDelayMs = 15_000L

@Composable
fun NuvioFloatingPrompt(
    visible: Boolean,
    imageUrl: String?,
    title: String,
    subtitle: String,
    progressFraction: Float,
    actionLabel: String,
    onAction: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    autoDismissMs: Long = AutoDismissDelayMs,
) {
    val tokens = MaterialTheme.nuvio
    // Whoever closes it forgets the title at once; the card keeps it until it is gone.
    var card by remember { mutableStateOf(PromptContent(imageUrl, title, subtitle, progressFraction)) }
    if (visible) card = PromptContent(imageUrl, title, subtitle, progressFraction)
    val visibilityState = remember { MutableTransitionState(false) }
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val hapticFeedback = LocalHapticFeedback.current
    val dragOffsetY = remember { Animatable(0f).apply { updateBounds(lowerBound = 0f) } }
    var promptHeightPx by remember { mutableIntStateOf(0) }
    val actionWithHaptic = remember(hapticFeedback, onAction) {
        {
            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
            onAction()
        }
    }

    LaunchedEffect(visible) {
        visibilityState.targetState = visible
        if (visible) {
            dragOffsetY.snapTo(0f)
            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    if (visible) {
        LaunchedEffect(Unit) {
            delay(autoDismissMs)
            onDismiss()
        }
    }

    val navBarBottom = nuvioBottomNavigationBarInsets()
        .asPaddingValues()
        .calculateBottomPadding()

    AnimatedVisibility(
        visibleState = visibilityState,
        modifier = modifier.promptFrameRate(),
        enter = fadeIn(FoldMotion.fade()) + slideInVertically(FoldMotion.arrive()) { it / 2 } + scaleIn(FoldMotion.arrive(), initialScale = 0.92f),
        exit = fadeOut(FoldMotion.fade()) + slideOutVertically(FoldMotion.back()) { it / 2 },
    ) {
        val arrival = rememberPromptArrival()
        val watched by rememberWatchedLine(card.progress.coerceIn(0f, 1f))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = navBarBottom + NuvioTokens.Space.s72)
                .padding(horizontal = tokens.spacing.screenHorizontal)
                .offset { IntOffset(0, dragOffsetY.value.roundToInt()) }
                .swipeAway(dragOffsetY, Orientation.Vertical) {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onDismiss()
                },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                modifier = Modifier.onSizeChanged { promptHeightPx = it.height },
                shape = tokens.shapes.card,
                color = tokens.colors.surfacePopover,
                tonalElevation = tokens.elevation.playerControls,
                shadowElevation = tokens.elevation.modal,
            ) {
                Column(
                    modifier = Modifier.padding(tokens.spacing.cardPaddingCompact),
                    verticalArrangement = Arrangement.spacedBy(tokens.spacing.listGap),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = NuvioTokens.Space.s2),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.listGap),
                    ) {
                        Box(
                            modifier = Modifier
                                .promptPart(arrival, 0)
                                .size(width = NuvioTokens.Space.s56 - NuvioTokens.Space.s2, height = NuvioTokens.Space.s80 - NuvioTokens.Space.s2)
                                .clip(tokens.shapes.compactCard)
                                .background(tokens.colors.surfaceCard),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (card.imageUrl != null) {
                                AsyncImage(
                                    model = card.imageUrl,
                                    contentDescription = null,
                                    modifier = Modifier.matchParentSize().promptPicture(arrival),
                                    contentScale = ContentScale.Crop,
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f).promptPart(arrival, 1),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = stringResource(Res.string.floating_prompt_continue_where_left_off),
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.colors.textMuted,
                            )
                            Text(
                                text = card.title,
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = tokens.colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = card.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.colors.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Box(
                            modifier = Modifier.promptPart(arrival, 2).size(NuvioTokens.Space.s40 + NuvioTokens.Space.s2),
                            contentAlignment = Alignment.Center,
                        ) {
                            val press = remember { MutableInteractionSource() }
                            FilledIconButton(
                                onClick = actionWithHaptic,
                                interactionSource = press,
                                modifier = Modifier.pressScale(press, Feel.Main).size(NuvioTokens.Space.s40 + NuvioTokens.Space.s2),
                                shape = tokens.shapes.avatar,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = actionLabel,
                                    modifier = Modifier.size(tokens.icons.md),
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(tokens.shapes.chip)
                            .background(tokens.colors.playerTimelineTrack)
                            .height(NuvioTokens.Space.s8)
                            .padding(tokens.borders.thin),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .layout { measurable, constraints ->
                                    val width = (constraints.maxWidth * watched).roundToInt()
                                    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                                    layout(constraints.maxWidth, placeable.height) { placeable.placeRelative(0, 0) }
                                }
                                .height(NuvioTokens.Space.s6)
                                .clip(tokens.shapes.chip),
                        ) {
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .background(tokens.colors.playerTimelineFill),
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class PromptContent(val imageUrl: String?, val title: String, val subtitle: String, val progress: Float)
