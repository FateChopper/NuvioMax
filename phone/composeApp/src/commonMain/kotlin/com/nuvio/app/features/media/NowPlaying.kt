package com.nuvio.app.features.media

import com.nuvio.app.core.ui.chosenFill
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import com.nuvio.app.core.ui.icons.Icon
import nuvio.composeapp.generated.resources.media_lyrics
import nuvio.composeapp.generated.resources.media_more_of
import nuvio.composeapp.generated.resources.media_queue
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
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import com.nuvio.app.core.ui.IconButton
import androidx.compose.material3.MaterialTheme
import com.nuvio.app.core.ui.Slider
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
import nuvio.composeapp.generated.resources.compose_player_panel_sources
import androidx.compose.material.icons.rounded.CloudQueue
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
import nuvio.composeapp.generated.resources.media_sleep_minutes
import nuvio.composeapp.generated.resources.media_sleep_off
import nuvio.composeapp.generated.resources.media_sleep_short
import nuvio.composeapp.generated.resources.media_speed
import nuvio.composeapp.generated.resources.media_speed_value
import nuvio.composeapp.generated.resources.media_track_failed
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.foldable.motion.sinks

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
    val requested by AudioPlayer.sourceRequest.collectAsStateWithLifecycle()
    val state = open?.takeUnless { hidden }
    if (state == null) {
        // The next song starts with the bar, not with a player left open an hour ago.
        if (open == null) expanded = false
        if (!hidden) requested?.let { MusicSourceSheet(it, AudioPlayer::dismissSources) }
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
    requested?.let { MusicSourceSheet(it, AudioPlayer::dismissSources) }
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
            // While it plays the next song is what is wanted; at rest, to have it gone.
            val skips = state.playing && state.hasNext
            IconButton(if (skips) AudioPlayer::next else AudioPlayer::stop, Modifier.size(48.dp)) {
                Icon(
                    if (skips) Icons.Rounded.SkipNext else Icons.Rounded.Close,
                    stringResource(if (skips) Res.string.media_next else Res.string.media_close_player),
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

/** What the lower part of the player has opened. */
private enum class PlayerTool { Speed, Sleep }

/** What can be seen instead of the cover, or next to it. */
private enum class PlayerView { Queue, Lyrics }

/**
 * The whole player. The cover takes what room the buttons leave, and gives it to the list or the lyrics when they are asked for. A wide
 * window has both, side by side, so that a fold runs between them.
 */
@Composable
internal fun NowPlayingPanel(state: AudioState, modifier: Modifier = Modifier) {
    var wanted by rememberSaveable(state.track.id) { mutableStateOf<PlayerView?>(null) }
    var automatic by rememberSaveable(state.track.id) { mutableStateOf(true) }
    val lyrics = if (!state.isSpoken && !state.track.isStation) rememberPlayerLyrics(state.track) else null
    val choose: (PlayerView?) -> Unit = { automatic = false; wanted = it }
    val views = listOfNotNull(
        PlayerView.Queue.takeIf { state.queue.tracks.size > 1 },
        PlayerView.Lyrics.takeIf { !state.isSpoken && !state.track.isStation },
    )
    val view = if (automatic && lyrics?.shown?.timed == true) PlayerView.Lyrics else wanted?.takeIf { it in views }
    val shown: @Composable (PlayerView) -> Unit = {
        when (it) {
            PlayerView.Queue -> QueueList(state, Modifier.fillMaxSize())
            PlayerView.Lyrics -> if (lyrics != null) LyricsPane(state, Modifier.fillMaxSize(), lyrics)
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 20.dp), Alignment.Center) {
        // As high whether it shows the cover or the list, so that nothing jumps from under the finger.
        val height = minOf(maxHeight, maxWidth + ControlsHeight)
        val beside = view ?: views.firstOrNull { it == PlayerView.Queue }
        if (maxWidth >= SideBySideWidth && beside != null) {
            Row(Modifier.height(minOf(maxHeight, SideBySideHeight)), Arrangement.spacedBy(28.dp)) {
                PlayerColumn(state, Modifier.weight(1f), views.takeIf { it.size > 1 || view != null }.orEmpty(), beside, choose) { Cover(state) }
                Box(Modifier.weight(1f).fillMaxHeight()) { shown(beside) }
            }
        } else {
            PlayerColumn(
                state,
                Modifier.widthIn(max = CoverPaneMaxWidth).height(height),
                views,
                view,
                onView = choose,
            ) { if (view != null) shown(view) else Cover(state) }
        }
    }
}

@Composable
private fun PlayerColumn(
    state: AudioState,
    modifier: Modifier,
    views: List<PlayerView>,
    view: PlayerView?,
    onView: (PlayerView?) -> Unit,
    picture: @Composable () -> Unit,
) {
    var tool by remember { mutableStateOf<PlayerTool?>(null) }
    var more by remember { mutableStateOf<AudioTrack?>(null) }
    more?.let { SongSheet(it, onDismiss = { more = null }) }
    Column(modifier.padding(bottom = 12.dp)) {
        Box(Modifier.fillMaxWidth().weight(1f).padding(top = 4.dp, bottom = 12.dp), Alignment.Center) { picture() }
        // Very large letters on a small screen need more room than there is.
        Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            PlayerTitle(state, onMore = { more = state.track })
            DiscoveryStatus(state.track)
            if (state.failed) {
                Text(
                    stringResource(Res.string.media_track_failed),
                    Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    color = MaterialTheme.nuvio.colors.textSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else PlaceSlider(state)
            PlayerButtons(state)
            when (tool) {
                PlayerTool.Speed -> Choices(Speeds, state.speed, { AudioPlayer.setSpeed(it) }) { speedLabel(it) }
                PlayerTool.Sleep -> Choices(SleepTimers, state.sleep, AudioPlayer::setSleep) { sleepLabel(it, state.queue.kind) }
                null -> Unit
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                val toggle = { wanted: PlayerTool -> tool = wanted.takeIf { it != tool } }
                if (state.isSpoken) ToolButton(Icons.Rounded.Speed, stringResource(Res.string.media_speed), speedLabel(state.speed), tool == PlayerTool.Speed || state.speed != 1f) { toggle(PlayerTool.Speed) }
                ToolButton(
                    Icons.Rounded.Bedtime,
                    stringResource(Res.string.media_sleep),
                    state.sleep?.let { sleepLabel(it, state.queue.kind) } ?: stringResource(Res.string.media_sleep_short),
                    tool == PlayerTool.Sleep || state.sleep != null,
                    Modifier.weight(1f, fill = false),
                ) { toggle(PlayerTool.Sleep) }
                if (!state.isSpoken && !state.track.isStation) {
                    val name = stringResource(Res.string.compose_player_panel_sources)
                    ToolButton(Icons.Rounded.CloudQueue, name, name, false, Modifier.weight(1f)) { AudioPlayer.showSources(state.track) }
                }
                for (it in views.asReversed()) {
                    val name = when (it) {
                        PlayerView.Queue -> stringResource(state.queue.kind.word(Res.string.media_queue, Res.string.media_chapters, Res.string.media_episodes))
                        PlayerView.Lyrics -> stringResource(Res.string.media_lyrics)
                    }
                    ToolButton(if (it == PlayerView.Queue) Icons.AutoMirrored.Rounded.QueueMusic else Icons.Rounded.Lyrics, name, name, it == view, Modifier.weight(1f)) { onView(it.takeIf { it != view }) }
                }
            }
        }
    }
}

/** The picture, as large as fits. A swipe goes to the song before or after. */
@Composable
private fun Cover(state: AudioState) = BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
    val size = minOf(maxWidth, maxHeight)
    if (size < SmallestCover) return@BoxWithConstraints
    val forward = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1 else -1
    Artwork(
        state.track.artworkUrl,
        state.queue.kind,
        Modifier.size(size).clip(RoundedCornerShape(24.dp)).pointerInput(forward) {
            var moved = 0f
            detectHorizontalDragGestures(
                onDragStart = { moved = 0f },
                onDragEnd = {
                    val far = moved * forward
                    if (far > SwipeDistance.toPx()) AudioPlayer.next() else if (far < -SwipeDistance.toPx()) AudioPlayer.previousTrack()
                },
            ) { _, by -> moved += by }
        },
        large = true,
    )
}

@Composable
private fun PlayerTitle(state: AudioState, onMore: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    // The whole width is for the title: next to the buttons, little of a long one would show.
    Text(
        state.track.title,
        Modifier.fillMaxWidth().semantics { heading() },
        color = tokens.colors.textPrimary,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val second = listOfNotNull(state.track.artist.ifEmpty { null }, state.queue.source?.title.takeIf { it != state.track.artist }).joinToString(" · ")
            if (second.isNotEmpty()) Text(second, color = tokens.colors.textSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (state.isBook) SourceNote(stringResource(Res.string.media_chapter_of, state.index + 1, state.queue.tracks.size))
            val quality = state.track.qualityLabel()
            if (quality.isNotEmpty()) SourceNote(quality) else if (state.track.isLossless) LosslessSign()
        }
        rememberDownloadToggle(state.track, state.queue.source)?.let { DownloadButton(state.track, it) }
        if (!state.isSpoken) {
            val library by MediaRepository.library.collectAsStateWithLifecycle()
            SaveButton(state.track.title, library.hasSong(state.track.id)) { MediaRepository.toggle(state.track) }
            IconButton(onMore) { Icon(Icons.Rounded.MoreVert, stringResource(Res.string.media_more_of, state.track.title), tint = tokens.colors.textSecondary) }
        }
    }
}

@Composable
private fun PlayerButtons(state: AudioState) {
    val colors = MaterialTheme.nuvio.colors
    Row(Modifier.fillMaxWidth().widthIn(max = 420.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        if (state.isSpoken) RoundButton(Icons.Rounded.SkipPrevious, stringResource(Res.string.media_previous), AudioPlayer::previous)
        else ModeButton(Icons.Rounded.Shuffle, stringResource(Res.string.media_shuffle), state.shuffled) { AudioPlayer.setShuffled(!state.shuffled) }
        // Within a song the slider will do.
        if (state.isSpoken) RoundButton(Icons.Rounded.FastRewind, stringResource(Res.string.media_back_seconds), { AudioPlayer.seekBy(-StepMs) })
        else RoundButton(Icons.Rounded.SkipPrevious, stringResource(Res.string.media_previous), AudioPlayer::previous)
        Box(Modifier.size(68.dp).clip(CircleShape).background(colors.accent), Alignment.Center) { PlayButton(state, colors.onAccent, 68.dp) }
        if (state.isSpoken) RoundButton(Icons.Rounded.FastForward, stringResource(Res.string.media_forward_seconds), { AudioPlayer.seekBy(StepMs) })
        else RoundButton(Icons.Rounded.SkipNext, stringResource(Res.string.media_next), AudioPlayer::next, enabled = state.hasNext)
        if (state.isSpoken) RoundButton(Icons.Rounded.SkipNext, stringResource(Res.string.media_next), AudioPlayer::next, enabled = state.hasNext)
        else RepeatButton(state.repeat, AudioPlayer::setRepeat)
    }
}

/** Stack player actions so all four labels fit on a narrow cover display. */
@Composable
private fun ToolButton(icon: ImageVector, name: String, value: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    val tint = if (on) colors.accent else colors.textSecondary
    Column(
        modifier.sinks().clip(RoundedCornerShape(14.dp))
            .clickable(onClickLabel = name, role = Role.Button, onClick = onClick)
            .semantics { selected = on }.heightIn(min = 52.dp).widthIn(min = 48.dp).padding(horizontal = 3.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = name.takeIf { it != value }, Modifier.size(22.dp), tint = tint)
        Text(value, color = tint, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** What plays now and what comes after, opened at what plays now. */
@Composable
private fun QueueList(state: AudioState, modifier: Modifier) {
    val place = rememberLazyListState(initialFirstVisibleItemIndex = (state.index - 1).coerceAtLeast(0))
    LaunchedEffect(state.index) {
        if (place.layoutInfo.visibleItemsInfo.isNotEmpty() && place.layoutInfo.visibleItemsInfo.none { it.index == state.index }) place.animateScrollToItem((state.index - 1).coerceAtLeast(0))
    }
    LazyColumn(modifier.clip(RowShape), place, contentPadding = PaddingValues(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        itemsIndexed(state.queue.tracks, key = { _, track -> track.id }, contentType = { _, _ -> "track" }) { index, track ->
            Box(Modifier.animateItem()) {
                TrackRow(
                    track,
                    playing = index == state.index,
                    number = if (state.isBook) index + 1 else null,
                    onRemove = if (state.isSpoken || index == state.index) null else ({ AudioPlayer.removeFromQueue(track.id) }),
                    onClick = { AudioPlayer.open(index) },
                )
            }
        }
    }
}

@Composable
private fun speedLabel(speed: Float) = stringResource(Res.string.media_speed_value, speed.toString().removeSuffix(".0"))

@Composable
private fun sleepLabel(sleep: SleepTimer?, kind: AudioKind) = when (sleep) {
    null -> stringResource(Res.string.media_sleep_off)
    is SleepTimer.After -> stringResource(Res.string.media_sleep_minutes, sleep.minutes)
    SleepTimer.EndOfTrack -> stringResource(kind.word(Res.string.media_sleep_end_song, Res.string.media_sleep_end_chapter, Res.string.media_sleep_end_episode))
}

/** What the title, slider and buttons take below the cover. */
private val ControlsHeight = 300.dp
private val CoverPaneMaxWidth = 480.dp
private val SideBySideWidth = 540.dp
private val SideBySideHeight = 600.dp
private val SmallestCover = 72.dp
private val SwipeDistance = 56.dp
private val Speeds = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
private val SleepTimers = listOf(null, SleepTimer.EndOfTrack) + listOf(15, 30, 45, 60).map(SleepTimer::After)
private const val StepMs = 15_000L

@Composable
private fun <T> Choices(choices: List<T>, selected: T, onChoose: (T) -> Unit, label: @Composable (T) -> String) =
    Box(Modifier.padding(vertical = 8.dp)) { ChipRow(margin = 0.dp) { items(choices) { Chip(label(it), it == selected, onClick = { onChoose(it) }) } } }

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
    IconButton(onClick, Modifier.size(44.dp).clip(CircleShape).chosenFill(on, colors.accent.copy(alpha = 0.22f)).semantics { selected = on }) { Icon(icon, label, Modifier.size(26.dp), tint = if (on) colors.accent else colors.textSecondary) }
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
        )
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(mediaTime(shown), color = tokens.colors.textMuted, style = MaterialTheme.typography.bodySmall)
            if (state.durationMs > 0) Text(mediaTime(state.durationMs), color = tokens.colors.textMuted, style = MaterialTheme.typography.bodySmall)
        }
    }
}
