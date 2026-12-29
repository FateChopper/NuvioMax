package com.nuvio.app.features.livetv

import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.scaleIn
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.foldable.motion.FoldMotion
import com.nuvio.app.foldable.motion.TurnsInto
import com.nuvio.app.foldable.motion.ComesAndGoes
import com.nuvio.app.foldable.motion.Still
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import com.nuvio.app.core.ui.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.LocalFold
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.player.HidePlayerSystemBars
import com.nuvio.app.features.player.LoadingAnimation
import com.nuvio.app.foldable.motion.LocalPlaybackFlight
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_back
import nuvio.composeapp.generated.resources.action_retry
import nuvio.composeapp.generated.resources.live_tv_wall_add
import nuvio.composeapp.generated.resources.live_tv_wall_change
import nuvio.composeapp.generated.resources.live_tv_wall_empty
import nuvio.composeapp.generated.resources.live_tv_wall_failed
import nuvio.composeapp.generated.resources.live_tv_wall_fullscreen
import nuvio.composeapp.generated.resources.live_tv_wall_listen
import nuvio.composeapp.generated.resources.live_tv_wall_remove
import nuvio.composeapp.generated.resources.live_tv_wall_resume
import nuvio.composeapp.generated.resources.live_tv_wall_title
import org.jetbrains.compose.resources.stringResource

/** Up to [MaxWallTiles] live channels at once. A tap moves the sound to a tile and shows what can be done with it. */
@Composable
internal fun LiveTvWallScreen(onBack: () -> Unit, onFullscreen: (LiveTvChannel) -> Unit) {
    val state by LiveTvRepository.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { LiveTvRepository.open() }
    val ids = state.library.wall
    val channels = remember(state.channels, ids) {
        val byId = state.channels.filter { it.id in ids }.associateBy(LiveTvChannel::id)
        ids.mapNotNull(byId::get)
    }
    var soundId by rememberSaveable { mutableStateOf<String?>(null) }
    val heard = soundId?.takeIf { id -> channels.any { it.id == id } } ?: channels.firstOrNull()?.id
    var playing by remember { mutableStateOf(true) }
    var controls by remember { mutableStateOf(true) }
    // Any touch counts up, which starts the time until the controls go again.
    var touches by remember { mutableIntStateOf(0) }
    /** The tile to change, or -1 for a new one. */
    var picking by rememberSaveable { mutableStateOf<Int?>(null) }

    HidePlayerSystemBars()
    LiveTvWallAudio(playing && channels.isNotEmpty()) { playing = it }
    LaunchedEffect(controls, touches, channels.isEmpty(), playing) {
        if (!controls || channels.isEmpty() || !playing) return@LaunchedEffect
        delay(ControlsMs)
        controls = false
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        LiveTvWallGrid(Modifier.fillMaxSize()) {
            channels.forEachIndexed { index, channel ->
                key(channel.id) {
                    WallTile(
                        channel = channel,
                        sound = channel.id == heard,
                        playing = playing,
                        marked = channels.size > 1,
                        controls = controls,
                        onTap = {
                            controls = !controls || channel.id != heard
                            soundId = channel.id
                            touches++
                        },
                        onFullscreen = { onFullscreen(channel) },
                        onChange = { picking = index },
                        onRemove = { LiveTvRepository.setWall(channels.map { it.id } - channel.id) },
                    )
                }
            }
        }
        AnimatedVisibility(channels.isEmpty(), enter = fadeIn(FoldMotion.fade()), exit = fadeOut(FoldMotion.press())) {
            Column(
                // Below a hinge across the screen, where the hands are.
                modifier = Modifier.fillMaxSize().padding(top = LocalFold.current?.bottom ?: 0.dp).padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // The channels of the last time are on their way while their playlist is read.
                TurnsInto(ids.isNotEmpty() && state.busy.isNotEmpty(), Modifier.fillMaxWidth(), alignment = Alignment.Center) { loading -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { if (loading) {
                    LoadingAnimation()
                } else {
                    Text(
                        text = stringResource(Res.string.live_tv_wall_empty, MaxWallTiles),
                        modifier = Modifier.padding(bottom = 20.dp),
                        color = Color.White,
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                    )
                    Box(Modifier.widthIn(max = 320.dp)) {
                        NuvioPrimaryButton(text = stringResource(Res.string.live_tv_wall_add), onClick = { picking = -1 })
                    }
                } } }
            }
        }
        AnimatedVisibility(visible = controls || channels.isEmpty(), enter = fadeIn(FoldMotion.fade()), exit = fadeOut(FoldMotion.press())) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)))
                    .safeDrawingPadding()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WallButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(Res.string.action_back), onBack)
                Text(
                    text = stringResource(Res.string.live_tv_wall_title),
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ComesAndGoes(Unit.takeIf { channels.size in 1 until MaxWallTiles }) {
                    WallButton(Icons.Rounded.Add, stringResource(Res.string.live_tv_wall_add)) { picking = -1 }
                }
            }
        }
        AnimatedVisibility(
            visible = !playing && channels.isNotEmpty(),
            modifier = Modifier.align(Alignment.Center),
            enter = fadeIn(FoldMotion.fade()) + scaleIn(FoldMotion.lively(), 0.8f),
            exit = fadeOut(FoldMotion.press()),
        ) {
            Box(Modifier.background(Color.Black.copy(alpha = 0.6f), MaterialTheme.shapes.extraLarge)) {
                WallButton(Icons.Rounded.PlayArrow, stringResource(Res.string.live_tv_wall_resume)) { playing = true }
            }
        }
    }
    picking?.let { tile ->
        WallChannelPicker(
            onPick = { channel ->
                LiveTvRepository.setWall(channels.map { it.id }.withWallTile(tile, channel.id))
                picking = null
                controls = true
                touches++
            },
            onDismiss = { picking = null },
        )
    }
}

/** The wall with [id] in place of the tile at [index], or as a new one. A channel already there only moves. */
internal fun List<String>.withWallTile(index: Int, id: String): List<String> {
    val replaced = getOrNull(index)
    val changed = when {
        replaced == null -> this - id + id
        id in this -> map { if (it == replaced) id else if (it == id) replaced else it }
        else -> map { if (it == replaced) id else it }
    }
    return changed.take(MaxWallTiles)
}

@Composable
private fun WallTile(
    channel: LiveTvChannel,
    sound: Boolean,
    playing: Boolean,
    marked: Boolean,
    controls: Boolean,
    onTap: () -> Unit,
    onFullscreen: () -> Unit,
    onChange: () -> Unit,
    onRemove: () -> Unit,
) {
    var tileState by remember { mutableStateOf(WallTileState.Loading) }
    var attempt by remember { mutableIntStateOf(0) }
    var ready by remember { mutableStateOf<LiveTvChannel?>(null) }
    LaunchedEffect(attempt) {
        tileState = WallTileState.Loading
        ready = null
        try {
            ready = LiveTvPlayback.start(channel)
        } catch (_: LiveTvException) {
            tileState = WallTileState.Failed
        }
    }
    Box(
        modifier = Modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = Still,
                onClickLabel = stringResource(Res.string.live_tv_wall_listen, channel.name),
                onClick = onTap,
            )
            .semantics { selected = sound },
    ) {
        ready?.let { LiveTvWallPicture(it, attempt, sound, playing, { new -> tileState = new }, Modifier.fillMaxSize()) }
        // The first picture comes out of the dark. Later it stays while more is loaded.
        var seen by remember(attempt) { mutableStateOf(false) }
        LaunchedEffect(tileState) { if (tileState == WallTileState.Playing) seen = true }
        val dark by animateFloatAsState(if (seen) 0f else 1f, FoldMotion.fade())
        Box(Modifier.fillMaxSize().drawBehind { if (dark > 0f) drawRect(Color.Black, alpha = dark) })
        TurnsInto(tileState, Modifier.align(Alignment.Center), alignment = Alignment.Center) { now -> when (now) {
            WallTileState.Loading -> LoadingAnimation()
            WallTileState.Failed -> Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(Res.string.live_tv_wall_failed, channel.name),
                    modifier = Modifier.padding(bottom = 12.dp),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
                Box(Modifier.widthIn(max = 200.dp)) {
                    NuvioPrimaryButton(text = stringResource(Res.string.action_retry), onClick = { attempt++ })
                }
            }
            WallTileState.Playing -> Unit
        } }
        val accent = MaterialTheme.nuvio.colors.accent
        val frame by animateColorAsState(if (sound && marked) accent else accent.copy(alpha = 0f), FoldMotion.fade())
        Box(Modifier.fillMaxSize().border(2.dp, frame))
        AnimatedVisibility(visible = controls, modifier = Modifier.align(Alignment.BottomCenter), enter = fadeIn(FoldMotion.fade()), exit = fadeOut(FoldMotion.press())) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
                    .padding(start = 12.dp, top = 24.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ComesAndGoes(Unit.takeIf { sound }, Modifier.padding(end = 8.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, Modifier.size(20.dp), tint = Color.White)
                }
                Text(
                    text = channel.name,
                    modifier = Modifier.weight(1f),
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                WallButton(Icons.Rounded.SwapHoriz, stringResource(Res.string.live_tv_wall_change, channel.name), onChange)
                WallButton(Icons.Rounded.Fullscreen, stringResource(Res.string.live_tv_wall_fullscreen, channel.name), onFullscreen)
                WallButton(Icons.Rounded.Close, stringResource(Res.string.live_tv_wall_remove, channel.name), onRemove)
            }
        }
    }
}

@Composable
private fun WallButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick) { Icon(icon, label, tint = Color.White) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WallChannelPicker(onPick: (LiveTvChannel) -> Unit, onDismiss: () -> Unit) {
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        // Nothing flies into a player from here: the picked channel appears in its tile.
        CompositionLocalProvider(LocalLiveTvSwitch provides onPick, LocalPlaybackFlight provides null) {
            LiveTvPlayerChannels(playingId = null, modifier = Modifier.fillMaxHeight(0.9f))
        }
    }
}

private const val ControlsMs = 4_000L
