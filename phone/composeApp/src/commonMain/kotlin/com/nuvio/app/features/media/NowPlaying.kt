package com.nuvio.app.features.media

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioBottomNavigationBarInsets
import com.nuvio.app.foldable.FoldMiniPlayerGap
import com.nuvio.app.foldable.FoldMiniPlayerMaxWidth
import com.nuvio.app.foldable.foldMiniPlayerBottomPadding
import com.nuvio.app.foldable.foldMiniPlayerPane
import com.nuvio.app.foldable.foldVideoCardInset
import com.nuvio.app.foldable.glass.FoldGlassBackdrop
import com.nuvio.app.foldable.glass.FoldGlassSurface
import com.nuvio.app.foldable.glass.FoldGlassTier
import com.nuvio.app.foldable.glass.FoldGlassTokens
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.media_back_seconds
import nuvio.composeapp.generated.resources.media_chapter_of
import nuvio.composeapp.generated.resources.media_chapters
import nuvio.composeapp.generated.resources.media_close_player
import nuvio.composeapp.generated.resources.media_episodes
import nuvio.composeapp.generated.resources.media_forward_seconds
import nuvio.composeapp.generated.resources.media_next
import nuvio.composeapp.generated.resources.media_open_player
import nuvio.composeapp.generated.resources.media_pause
import nuvio.composeapp.generated.resources.media_play
import nuvio.composeapp.generated.resources.media_position
import nuvio.composeapp.generated.resources.media_previous
import nuvio.composeapp.generated.resources.media_repeat_all
import nuvio.composeapp.generated.resources.media_repeat_off
import nuvio.composeapp.generated.resources.media_repeat_one
import nuvio.composeapp.generated.resources.media_shuffle
import nuvio.composeapp.generated.resources.media_sleep
import nuvio.composeapp.generated.resources.media_sleep_end_chapter
import nuvio.composeapp.generated.resources.media_sleep_end_episode
import nuvio.composeapp.generated.resources.media_sleep_end_song
import nuvio.composeapp.generated.resources.media_song_more
import nuvio.composeapp.generated.resources.media_sleep_minutes
import nuvio.composeapp.generated.resources.media_sleep_off
import nuvio.composeapp.generated.resources.media_speed
import nuvio.composeapp.generated.resources.media_speed_value
import nuvio.composeapp.generated.resources.media_track_failed
import nuvio.composeapp.generated.resources.media_up_next
import org.jetbrains.compose.resources.stringResource

/** What the bar takes from the bottom of a page while it shows. Only [NowPlayingHost] writes it. */
private val barHeight = mutableStateOf(0.dp)

@Composable
internal fun nowPlayingContentInset(): Dp = barHeight.value.let { if (it > 0.dp) it + FoldMiniPlayerGap else 0.dp }

/**
 * The song or book that is open, in a bar above the tabs of every page, and above the card of a film left halfway. A tap
 * opens the whole player. Hidden where a video has the screen.
 */
@Composable
internal fun NowPlayingHost(hidden: Boolean, bottomBarHeight: Dp, dockInset: PaddingValues, modifier: Modifier = Modifier) {
    val open by AudioPlayer.state.collectAsStateWithLifecycle()
    var expanded by rememberSaveable { mutableStateOf(false) }
    val state = open?.takeUnless { hidden }
    if (state == null) {
        // The next song starts with the bar, not with a player left open an hour ago.
        if (open == null) expanded = false
        return
    }
    DisposableEffect(Unit) { onDispose { barHeight.value = 0.dp } }
    val density = LocalDensity.current
    val motion = MaterialTheme.nuvio.motion
    val bottom by animateDpAsState(
        foldMiniPlayerBottomPadding(bottomBarHeight, nuvioBottomNavigationBarInsets().asPaddingValues().calculateBottomPadding()) + foldVideoCardInset(),
        tween(motion.normalMillis, easing = motion.standard),
    )
    NowPlayingBar(
        state = state,
        onOpen = { expanded = true },
        modifier = modifier
            .padding(dockInset)
            .padding(horizontal = MaterialTheme.nuvio.spacing.screenHorizontal)
            .padding(bottom = bottom.coerceAtLeast(0.dp))
            .foldMiniPlayerPane()
            .onSizeChanged { barHeight.value = with(density) { it.height.toDp() } },
    )
    if (expanded) NowPlayingSheet(state, onDismiss = { expanded = false })
}

@Composable
internal fun NowPlayingBar(state: AudioState, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val backdrop by FoldGlassBackdrop.current
    FoldGlassSurface(
        style = FoldGlassTokens.E2,
        hazeState = backdrop,
        modifier = modifier.widthIn(max = FoldMiniPlayerMaxWidth).fillMaxWidth(),
        requested = if (backdrop == null) FoldGlassTier.Solid else FoldGlassTier.Liquid,
    ) {
        Row(Modifier.clickable(onClickLabel = stringResource(Res.string.media_open_player), onClick = onOpen).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(state.track.artworkUrl, state.queue.kind, Modifier.size(44.dp).clip(CircleShape))
            Column(Modifier.weight(1f).padding(horizontal = FoldGlassTokens.TextEdgeInset)) {
                Text(state.track.title, color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val second = if (state.isSpoken) state.queue.source?.title.orEmpty() else state.track.artist
                if (second.isNotEmpty()) {
                    Text(
                        text = second,
                        color = Color.White.copy(alpha = FoldGlassTokens.SecondaryContentAlpha),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            PlayButton(state, Color.White, 48.dp)
            IconButton(AudioPlayer::stop, Modifier.size(48.dp)) {
                Icon(
                    Icons.Rounded.Close,
                    stringResource(Res.string.media_close_player),
                    tint = Color.White.copy(alpha = FoldGlassTokens.SecondaryContentAlpha),
                )
            }
        }
    }
}

@Composable
private fun PlayButton(state: AudioState, tint: Color, size: Dp) {
    IconButton(AudioPlayer::toggle, Modifier.size(size)) {
        if (state.playing && state.loading) CircularProgressIndicator(Modifier.size(size * 0.75f), color = tint.copy(alpha = 0.5f), strokeWidth = 2.dp)
        Icon(
            if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            stringResource(if (state.playing) Res.string.media_pause else Res.string.media_play),
            modifier = Modifier.size(size * 0.55f),
            tint = tint,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NowPlayingSheet(state: AudioState, onDismiss: () -> Unit) {
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        NowPlayingPanel(state)
    }
}

/** The whole player: the picture, the place, the buttons, speed and sleep timer, and the list it plays from. */
@Composable
internal fun NowPlayingPanel(state: AudioState, modifier: Modifier = Modifier) {
    val tokens = MaterialTheme.nuvio
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = 0)
    var adding by remember { mutableStateOf<AudioTrack?>(null) }
    adding?.let { AddToPlaylistSheet(it, onDismiss = { adding = null }) }
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item(key = "about") {
            Row(Modifier.fillMaxWidth().heightIn(min = 96.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Artwork(state.track.artworkUrl, state.queue.kind, Modifier.size(96.dp).clip(RoundedCornerShape(16.dp)))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = state.track.title,
                        color = tokens.colors.textPrimary,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val second = listOfNotNull(state.queue.source?.title, state.track.artist.ifEmpty { null }).joinToString(" · ")
                    if (second.isNotEmpty()) {
                        Text(second, color = tokens.colors.textSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (state.isBook) SourceNote(stringResource(Res.string.media_chapter_of, state.index + 1, state.queue.tracks.size))
                }
            }
        }
        item(key = "place") {
            if (state.failed) {
                Text(stringResource(Res.string.media_track_failed), color = tokens.colors.textSecondary, style = MaterialTheme.typography.bodyMedium)
            } else {
                PlaceSlider(state)
            }
        }
        item(key = "buttons") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!state.isSpoken) ModeButton(Icons.Rounded.Shuffle, stringResource(Res.string.media_shuffle), state.shuffled) { AudioPlayer.setShuffled(!state.shuffled) }
                RoundButton(Icons.Rounded.SkipPrevious, stringResource(Res.string.media_previous), AudioPlayer::previous)
                // Within a song the slider will do.
                if (state.isSpoken) RoundButton(Icons.Rounded.FastRewind, stringResource(Res.string.media_back_seconds), { AudioPlayer.seekBy(-StepMs) })
                PlayButton(state, tokens.colors.accent, 72.dp)
                if (state.isSpoken) RoundButton(Icons.Rounded.FastForward, stringResource(Res.string.media_forward_seconds), { AudioPlayer.seekBy(StepMs) })
                RoundButton(Icons.Rounded.SkipNext, stringResource(Res.string.media_next), AudioPlayer::next, enabled = state.hasNext)
                if (!state.isSpoken) RepeatButton(state.repeat, AudioPlayer::setRepeat)
            }
        }
        if (!state.isSpoken) item(key = "playlist") {
            MediaActionRow(Icons.Rounded.MoreHoriz, stringResource(Res.string.media_song_more)) { adding = state.track }
        }
        if (state.isSpoken) item(key = "speed") {
            Choices(stringResource(Res.string.media_speed), Speeds, state.speed, AudioPlayer::setSpeed) { speed ->
                stringResource(Res.string.media_speed_value, speed.toString().removeSuffix(".0"))
            }
        }
        item(key = "sleep") {
            Choices(stringResource(Res.string.media_sleep), SleepTimers, state.sleep, AudioPlayer::setSleep) { sleep ->
                when (sleep) {
                    null -> stringResource(Res.string.media_sleep_off)
                    is SleepTimer.After -> stringResource(Res.string.media_sleep_minutes, sleep.minutes)
                    SleepTimer.EndOfTrack -> stringResource(state.queue.kind.word(Res.string.media_sleep_end_song, Res.string.media_sleep_end_chapter, Res.string.media_sleep_end_episode))
                }
            }
        }
        if (state.queue.tracks.size > 1) {
            item(key = "list") {
                SectionTitle(stringResource(state.queue.kind.word(Res.string.media_up_next, Res.string.media_chapters, Res.string.media_episodes)), Modifier.fillMaxWidth())
            }
            itemsIndexed(state.queue.tracks, key = { _, track -> track.id }) { index, track ->
                TrackRow(track, playing = index == state.index, number = index + 1, onRemove = if (state.isSpoken || index == state.index) null else ({ AudioPlayer.removeFromQueue(track.id) }), onClick = { AudioPlayer.open(index) })
            }
        }
    }
}

private val Speeds = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
private val SleepTimers = listOf(null, SleepTimer.EndOfTrack) + listOf(15, 30, 45, 60).map(SleepTimer::After)
private const val StepMs = 15_000L

@Composable
private fun <T> Choices(title: String, choices: List<T>, selected: T, onChoose: (T) -> Unit, label: @Composable (T) -> String) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(title)
        ChipRow { items(choices) { Chip(label(it), it == selected, onClick = { onChoose(it) }) } }
    }
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, onClick: () -> Unit, enabled: Boolean = true) {
    val tint = MaterialTheme.nuvio.colors.textPrimary
    IconButton(onClick, Modifier.size(52.dp), enabled = enabled) {
        Icon(icon, label, Modifier.size(32.dp), tint = if (enabled) tint else tint.copy(alpha = 0.3f))
    }
}

/** A button that stays lit while what it stands for is on. */
@Composable
internal fun ModeButton(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    IconButton(onClick, Modifier.size(44.dp).clip(CircleShape).background(if (on) colors.accent.copy(alpha = 0.22f) else Color.Transparent).semantics { selected = on }) { Icon(icon, label, Modifier.size(26.dp), tint = if (on) colors.accent else colors.textSecondary) }
}

@Composable
internal fun RepeatButton(repeat: Repeat, onChange: (Repeat) -> Unit) {
    val label = when (repeat) {
        Repeat.Off -> Res.string.media_repeat_off
        Repeat.All -> Res.string.media_repeat_all
        Repeat.One -> Res.string.media_repeat_one
    }
    ModeButton(if (repeat == Repeat.One) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, stringResource(label), repeat != Repeat.Off) {
        onChange(Repeat.entries[(repeat.ordinal + 1) % Repeat.entries.size])
    }
}

/** Follows the player twice a second, and the finger while it is held. */
@Composable
private fun PlaceSlider(state: AudioState) {
    val tokens = MaterialTheme.nuvio
    var position by remember(state.track.id) { mutableLongStateOf(AudioPlayer.positionMs) }
    var held by remember(state.track.id) { mutableStateOf(false) }
    var target by remember(state.track.id) { mutableFloatStateOf(0f) }
    LaunchedEffect(state.track.id, state.playing) {
        while (true) {
            position = AudioPlayer.positionMs
            if (!state.playing) break
            delay(500)
        }
    }
    val length = state.durationMs.coerceAtLeast(1)
    val shown = if (held) target.toLong() else position.coerceAtMost(length)
    val name = stringResource(Res.string.media_position)
    Column(Modifier.fillMaxWidth()) {
        Slider(
            value = shown.toFloat(),
            onValueChange = {
                held = true
                target = it
            },
            onValueChangeFinished = {
                AudioPlayer.seekTo(target.toLong())
                position = target.toLong()
                held = false
            },
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = name
                stateDescription = mediaTime(shown)
            },
            enabled = state.durationMs > 0,
            valueRange = 0f..length.toFloat(),
            colors = SliderDefaults.colors(thumbColor = tokens.colors.accent, activeTrackColor = tokens.colors.accent),
        )
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(mediaTime(shown), color = tokens.colors.textMuted, style = MaterialTheme.typography.bodySmall)
            if (state.durationMs > 0) Text(mediaTime(state.durationMs), color = tokens.colors.textMuted, style = MaterialTheme.typography.bodySmall)
        }
    }
}
