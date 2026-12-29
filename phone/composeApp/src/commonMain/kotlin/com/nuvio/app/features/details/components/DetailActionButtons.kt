package com.nuvio.app.features.details.components

import androidx.compose.material.icons.rounded.Movie
import androidx.compose.runtime.Immutable
import com.nuvio.app.core.ui.LocalHaptics
import com.nuvio.app.core.ui.Feel
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.icons.AppIcons
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.core.ui.icons.rememberVectorPainter
import com.nuvio.app.features.themestore.LocalSkin
import com.nuvio.app.features.themestore.playButton
import com.nuvio.app.foldable.glass.FoldGlassTokens
import com.nuvio.app.foldable.glass.LocalFoldSolidGlass
import com.nuvio.app.foldable.glass.foldGlassPanel
import com.nuvio.app.foldable.glass.foldPressLight
import com.nuvio.app.foldable.home.FoldActionFill
import com.nuvio.app.foldable.home.FoldActionInk
import com.nuvio.app.foldable.home.FoldGlassButton
import com.nuvio.app.foldable.motion.FoldMotion
import com.nuvio.app.foldable.motion.pressScale
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_play
import nuvio.composeapp.generated.resources.episodes_cd_watched
import nuvio.composeapp.generated.resources.detail_tab_trailer
import nuvio.composeapp.generated.resources.action_saved
import nuvio.composeapp.generated.resources.action_save
import nuvio.composeapp.generated.resources.details_actions_menu_label
import nuvio.composeapp.generated.resources.fold_details_play_unavailable
import nuvio.composeapp.generated.resources.fold_dl_title
import nuvio.composeapp.generated.resources.hero_add_to_library
import nuvio.composeapp.generated.resources.hero_mark_unwatched
import nuvio.composeapp.generated.resources.hero_mark_watched
import nuvio.composeapp.generated.resources.hero_remove_from_library
import nuvio.composeapp.generated.resources.random_episode_title
import nuvio.composeapp.generated.resources.shuffle_stop
import org.jetbrains.compose.resources.stringResource

data class DetailSecondaryAction(
    val label: String,
    val icon: ImageVector,
    /** The one word under or beside the icon, where there is room for one. */
    val word: String = label,
    val isActive: Boolean = false,
    val onClick: () -> Unit = {},
    val onLongClick: (() -> Unit)? = null,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DetailActionButtons(
    modifier: Modifier = Modifier,
    playLabel: String = stringResource(Res.string.action_play),
    playEnabled: Boolean = true,
    pinnedAction: DetailSecondaryAction? = null,
    secondaryActions: List<DetailSecondaryAction> = emptyList(),
    actionsMenuLabel: String = stringResource(Res.string.details_actions_menu_label),
    isTablet: Boolean = false,
    onPlayClick: () -> Unit = {},
    onPlayLongClick: (() -> Unit)? = null,
) {
    val playPainter = rememberVectorPainter(AppIcons.Play)
    val solid = LocalFoldSolidGlass.current
    val haptics = LocalHaptics.current
    var actionsExpanded by remember { mutableStateOf(false) }
    val menuProgress by animateFloatAsState(
        targetValue = if (actionsExpanded) 1f else 0f,
        animationSpec = FoldMotion.settle(),
        label = "detail_action_menu_progress",
    )
    val hasSecondaryActions = secondaryActions.isNotEmpty()
    val playPress = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .widthIn(max = if (isTablet) 520.dp else 420.dp)
            .fillMaxWidth()
            .height(ButtonSize),
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val skinned = LocalSkin.current.playButton()
            val playFace = if (playEnabled) {
                skinned?.let { Modifier.clip(it.shape).background(it.fill) } ?: Modifier.clip(CircleShape).background(FoldActionFill)
            } else {
                Modifier.foldGlassPanel(FoldGlassTokens.Button, solid, FoldGlassTokens.Button.alphaFloor).foldPressLight()
            }
            val playInk = if (playEnabled) skinned?.ink ?: FoldActionInk else MaterialTheme.colorScheme.onSurfaceVariant
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(ButtonSize)
                    .pressScale(playPress, Feel.Main)
                    .then(playFace)
                    .combinedClickable(
                        interactionSource = playPress,
                        indication = LocalIndication.current,
                        enabled = playEnabled,
                        onClick = onPlayClick,
                        onLongClick = onPlayLongClick,
                        role = Role.Button,
                    )
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = playPainter,
                    contentDescription = null,
                    tint = playInk,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = playLabel,
                    color = playInk,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (pinnedAction != null) {
                Spacer(modifier = Modifier.width(12.dp))
                FoldGlassButton(
                    icon = pinnedAction.icon,
                    label = pinnedAction.label,
                    solid = solid,
                    size = ButtonSize,
                    active = pinnedAction.isActive,
                    onClick = {
                        haptics.play(if (pinnedAction.isActive) Feel.Off else Feel.On)
                        pinnedAction.onClick()
                    },
                    onLongClick = pinnedAction.onLongClick?.let { longClick ->
                        {
                            haptics.play(Feel.Hold)
                            longClick()
                        }
                    },
                )
            }

            if (hasSecondaryActions) {
                Spacer(modifier = Modifier.width(12.dp))
                secondaryActions.forEachIndexed { index, action ->
                    Box(
                        modifier = Modifier
                            .width(ButtonSize * menuProgress)
                            .height(ButtonSize)
                            .graphicsLayer {
                                clip = true
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (actionsExpanded || menuProgress > 0.01f) {
                            FoldGlassButton(
                                icon = action.icon,
                                label = action.label,
                                solid = solid,
                                modifier = Modifier.requiredSize(ButtonSize).graphicsLayer {
                                    alpha = menuProgress.coerceIn(0f, 1f)
                                    scaleX = 0.86f + 0.14f * menuProgress
                                    scaleY = scaleX
                                },
                                size = ButtonSize,
                                active = action.isActive,
                                onClick = {
                                    haptics.play(if (action.isActive) Feel.Off else Feel.On)
                                    action.onClick()
                                },
                                onLongClick = action.onLongClick?.let { longClick ->
                                    {
                                        haptics.play(Feel.Hold)
                                        longClick()
                                    }
                                },
                            )
                        }
                    }

                    if (index != secondaryActions.lastIndex) {
                        Spacer(modifier = Modifier.width(12.dp * menuProgress))
                    }
                }
                Spacer(modifier = Modifier.width(12.dp * menuProgress))
            }

            if (hasSecondaryActions) {
                FoldGlassButton(
                    icon = Icons.Default.MoreHoriz,
                    label = actionsMenuLabel,
                    solid = solid,
                    size = ButtonSize,
                    active = actionsExpanded,
                ) {
                    actionsExpanded = !actionsExpanded
                }
            }
        }
    }
}

/** What a title page offers to do: to play it, and [others], the most used ones first. */
@Immutable
internal class DetailDeeds(
    val playLabel: String,
    val playEnabled: Boolean,
    /** How much of it there still is to see, if it was begun. */
    val left: String?,
    val onPlay: () -> Unit,
    val onPlayHold: (() -> Unit)?,
    val others: List<DetailSecondaryAction>,
)

@Composable
internal fun detailDeeds(
    playLabel: String,
    playEnabled: Boolean,
    left: String?,
    isSaved: Boolean,
    isWatched: Boolean,
    shuffleEnabled: Boolean,
    onPlayClick: () -> Unit,
    onPlayLongClick: (() -> Unit)?,
    onShuffleClick: (() -> Unit)?,
    onWatchedClick: () -> Unit,
    onSaveClick: () -> Unit,
    onSaveLongClick: (() -> Unit)?,
    onTrailerClick: (() -> Unit)?,
    onDownloadClick: () -> Unit,
): DetailDeeds {
    val save = DetailSecondaryAction(
        label = stringResource(if (isSaved) Res.string.hero_remove_from_library else Res.string.hero_add_to_library),
        icon = if (isSaved) Icons.Default.Bookmark else Icons.Default.Add,
        word = stringResource(if (isSaved) Res.string.action_saved else Res.string.action_save),
        isActive = isSaved,
        onClick = onSaveClick,
        onLongClick = onSaveLongClick,
    )
    val trailer = onTrailerClick?.let {
        DetailSecondaryAction(label = stringResource(Res.string.detail_tab_trailer), icon = Icons.Rounded.Movie, onClick = it)
    }
    val watched = DetailSecondaryAction(
        label = stringResource(if (isWatched) Res.string.hero_mark_unwatched else Res.string.hero_mark_watched),
        icon = if (isWatched) Icons.Default.CheckCircle else Icons.Default.CheckCircleOutline,
        word = stringResource(Res.string.episodes_cd_watched),
        isActive = isWatched,
        onClick = onWatchedClick,
    )
    val download = DetailSecondaryAction(label = stringResource(Res.string.fold_dl_title), icon = Icons.Rounded.Download, onClick = onDownloadClick)
    val shuffle = onShuffleClick?.let {
        DetailSecondaryAction(
            label = stringResource(if (shuffleEnabled) Res.string.shuffle_stop else Res.string.random_episode_title),
            icon = Icons.Default.Shuffle,
            word = stringResource(Res.string.random_episode_title),
            isActive = shuffleEnabled,
            onClick = it,
        )
    }
    return DetailDeeds(
        playLabel = if (playEnabled) playLabel else stringResource(Res.string.fold_details_play_unavailable),
        playEnabled = playEnabled,
        left = left.takeIf { playEnabled },
        onPlay = onPlayClick,
        onPlayHold = onPlayLongClick,
        // While shuffle is on, the page is about it.
        others = listOfNotNull(shuffle.takeIf { shuffleEnabled }, save, trailer, watched, download, shuffle.takeIf { !shuffleEnabled }),
    )
}

/** Play, the first of the others beside it, and the rest behind the last button. */
@Composable
internal fun DetailActions(deeds: DetailDeeds, isTablet: Boolean) = DetailActionButtons(
    playLabel = deeds.playLabel,
    playEnabled = deeds.playEnabled,
    pinnedAction = deeds.others.first(),
    secondaryActions = deeds.others.drop(1),
    isTablet = isTablet,
    onPlayClick = deeds.onPlay,
    onPlayLongClick = deeds.onPlayHold,
)

private val ButtonSize = 56.dp
