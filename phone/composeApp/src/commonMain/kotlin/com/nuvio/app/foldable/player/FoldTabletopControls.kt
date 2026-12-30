package com.nuvio.app.foldable.player

import com.nuvio.app.core.ui.icons.rememberVectorPainter
import com.nuvio.app.foldable.motion.ComesAndGoes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.FoldOptions
import com.nuvio.app.core.ui.Feel
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.features.player.FoldMoments
import com.nuvio.app.features.player.PlayerBadges
import com.nuvio.app.features.player.PlayerChapter
import com.nuvio.app.features.player.PlayerChapterTitle
import com.nuvio.app.features.player.PlayerChapters
import com.nuvio.app.features.player.PlayerControlAction
import com.nuvio.app.features.player.PlayerGestureController
import com.nuvio.app.features.player.PlayerPlaybackSnapshot
import com.nuvio.app.features.player.PlayerTimeline
import com.nuvio.app.features.player.PromptRoom
import com.nuvio.app.features.player.ScrubTracking
import com.nuvio.app.features.player.formatPlaybackTime
import com.nuvio.app.features.streams.StreamBadge
import com.nuvio.app.features.themestore.LocalSkin
import com.nuvio.app.features.themestore.SkinPlayer
import com.nuvio.app.features.themestore.cinematic
import com.nuvio.app.foldable.motion.FoldMotion
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.roundToInt

private val EdgeInset = TabletopRow.Edge
private val PlayMax = 120.dp
private val PlayMin = 64.dp

/** The times below the bar, whose touch target they share a little of. */
private val TimesTop = 36.dp

/** Below this height (a caption band above them) the controls draw closer together and the times join the bar's line. */
private val RoomyHeight = 400.dp

/** The row at the top of the controls, with what plays between back and the lock: [inset] from the top, as high as a [button]. */
internal class TabletopRow private constructor(val inset: Dp, val button: Dp) {
    companion object {
        val Edge = 24.dp

        fun of(room: Dp) = if (room >= RoomyHeight) TabletopRow(24.dp, 56.dp) else TabletopRow(8.dp, 48.dp)
    }
}

/** In the middle of [row], at most [width] wide and [aside] of its centre. [aside] is read in the layout phase only. */
internal fun Modifier.inTabletopRow(box: BoxScope, row: TabletopRow, width: Dp, aside: Density.() -> Float): Modifier =
    with(box) { align(Alignment.TopCenter) }.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(maxWidth = width.roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)))
        layout(placeable.width, placeable.height) {
            val y = (row.inset + row.button / 2).roundToPx() - placeable.height / 2
            placeable.place(aside().roundToInt(), y.coerceAtLeast(0))
        }
    }

/**
 * The controls below a tabletop hinge, lit by the title's art ([foldPlayerLit]): what plays between back and the lock, a big
 * transport between brightness and volume, the timeline, and one bar of tools that also holds the saved moments.
 */
@Composable
internal fun FoldTabletopControls(
    title: FoldPlayerTitle,
    momentsKey: String?,
    badges: List<StreamBadge>,
    snapshot: PlayerPlaybackSnapshot,
    clock: FoldPlayerClock,
    chapters: List<PlayerChapter>,
    actions: List<PlayerControlAction>,
    transport: FoldTransportActions,
    scrub: ScrubTracking,
    partyActive: Boolean,
    modalOpen: Boolean,
    dimmed: Boolean,
    previewScrub: Boolean,
    showPreviewChapter: Boolean,
    remaining: Boolean,
    onRemainingClick: () -> Unit,
    onInteraction: () -> Unit,
    onBack: () -> Unit,
    onLockToggle: () -> Unit,
    sleepTimerLabel: String?,
    onSleepTimerClick: (() -> Unit)?,
    gestureController: PlayerGestureController?,
    onWake: () -> Unit,
    horizontalSafePadding: Dp,
    modifier: Modifier = Modifier,
    promptRoom: PromptRoom = PromptRoom.None,
) {
    val glass = foldGlassOverLight()
    // The title and the transport make way, in place, for the seek preview while scrubbing and for an open panel.
    val present = animateFloatAsState(if (scrub.scrubbing || modalOpen) 0f else 1f, FoldMotion.fade(), label = "tabletopPresent")
    val makingWay = Modifier.graphicsLayer { alpha = present.value }
    // A prompt of the player stands in the title's place, or in that of the whole row.
    val titleThere = animateFloatAsState(if (promptRoom == PromptRoom.None) 1f else 0f, FoldMotion.fade(), label = "titleThere")
    val rowThere = animateFloatAsState(if (promptRoom == PromptRoom.Row) 0f else 1f, FoldMotion.fade(), label = "rowThere")
    val interact: (() -> Unit) -> () -> Unit = { action ->
        {
            onInteraction()
            action()
        }
    }
    val canJump = clock.durationMs > 0L && !partyActive
    val saved = remember(momentsKey, title.key) { FoldMomentsState(momentsKey) }
    val momentsShown = saved.open && canJump
    val jump: (Long) -> Unit = { to ->
        onInteraction()
        scrub.onFinished(saved.jump(clock.positionMs(), to, clock.durationMs))
    }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .foldPlayerLit()
            .wakeFirst(dimmed, onWake)
            .then(if (dimmed && FoldOptions.subtitles) Modifier.wakeOnly(onWake) else Modifier)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)),
    ) {
        val room = maxHeight
        val roomy = room >= RoomyHeight
        val row = TabletopRow.of(room)
        val button = row.button
        val tools = if (roomy) 84.dp else 72.dp
        val timeline = if (roomy) TimesTop + 48.dp else 48.dp
        val inset = row.inset
        val gap = if (roomy) 14.dp else 4.dp
        val width = maxWidth - (EdgeInset + horizontalSafePadding) * 2
        val levels = if (gestureController != null) (FoldLevelWidth + 12.dp) * 2 else 0.dp
        val play = minOf(
            PlayMax,
            room - inset * 2 - button - tools - timeline - gap * 3,
            (width - levels - 24.dp) / (1f + 2 * FoldSkipShare),
        ).coerceAtLeast(PlayMin)

        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = room)
                .padding(horizontal = EdgeInset + horizontalSafePadding, vertical = inset),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(Modifier.fillMaxWidth().graphicsLayer { alpha = rowThere.value }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                FoldPlayerButton(
                    rememberVectorPainter(Icons.AutoMirrored.Rounded.KeyboardArrowLeft), stringResource(Res.string.compose_player_close),
                    glass, button, { if (promptRoom != PromptRoom.Row) onBack() },
                )
                Crossfade(previewScrub && clock.durationMs > 0L, Modifier.weight(1f), FoldMotion.fade(), label = "scrubPreview") { scrubs ->
                    if (scrubs) {
                        ScrubPreview(clock, scrub.originMs, if (showPreviewChapter) chapters else emptyList(), Modifier.fillMaxWidth().heightIn(min = button))
                    } else {
                        TabletopTitle(title, badges, large = roomy && width >= 480.dp, Modifier.fillMaxWidth().then(makingWay).graphicsLayer { alpha = titleThere.value })
                    }
                }
                FoldPlayerButton(
                    rememberVectorPainter(Icons.Rounded.Lock), stringResource(Res.string.compose_player_lock_controls),
                    glass, button, { if (promptRoom != PromptRoom.Row) onLockToggle() }, feel = Feel.On,
                )
            }

            Row(
                Modifier.fillMaxWidth().padding(vertical = gap).height(play).then(makingWay),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically,
            ) {
                if (gestureController != null) {
                    FoldLevelCapsule(
                        { Icons.Rounded.LightMode }, stringResource(Res.string.compose_player_brightness), glass, active = !dimmed,
                        read = gestureController::currentBrightness, write = gestureController::setBrightness, onInteraction = onInteraction,
                    )
                }
                Box(Modifier.weight(1f), Alignment.Center) {
                    FoldPlayerTransport(
                        snapshot.isPlaying, snapshot.isLoading, transport, glass, play,
                        gap = ((width - levels - play * (1f + 2 * FoldSkipShare)) / 2).coerceIn(4.dp, 40.dp),
                        white = LocalSkin.current.skin.cinematic || LocalSkin.current.skin.pages.player == SkinPlayer.Capsule,
                    )
                }
                if (gestureController != null) {
                    FoldLevelCapsule(
                        { if (it <= 0.001f) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp },
                        stringResource(Res.string.compose_player_volume), glass, active = !dimmed,
                        read = { gestureController.currentVolume()?.fraction }, write = { gestureController.setVolume(it)?.fraction },
                        onInteraction = onInteraction,
                    )
                }
            }

            val note = @Composable {
                PromptWords(momentsShown) { if (it) MomentsStatus(saved) else PlayerChapterTitle(chapters, clock.positionMs) }
            }
            val kind = LocalSkin.current.skin.pages.player
            // A capsule holds the bar with the times as well as the tools.
            Column(if (kind == SkinPlayer.Capsule) Modifier.foldPlayerGlass(glass, corner = 36.dp).padding(horizontal = 16.dp) else Modifier) {
                if (roomy) {
                    TabletopTimeline(clock, chapters, saved.moments.marks, scrub, remaining, onInteraction, interact(onRemainingClick), note)
                } else {
                    note()
                    FoldTimeRow(
                        clock, chapters, scrub, remaining, onInteraction, interact(onRemainingClick),
                        showScrubTime = false, moments = saved.moments.marks,
                    )
                }

                FoldToolsBar(
                    if (momentsShown) {
                        foldMomentTools(clock, saved, interact, jump)
                    } else {
                        foldTabletopTools(clock, saved, canJump, chapters, actions, sleepTimerLabel, onSleepTimerClick, interact, jump)
                    },
                    glass,
                    tools,
                    page = momentsShown,
                    modifier = if (kind == SkinPlayer.Capsule) Modifier else Modifier.padding(top = gap),
                    kind = kind,
                )
            }
        }
    }
}

@Composable
private fun TabletopTitle(title: FoldPlayerTitle, badges: List<StreamBadge>, large: Boolean, modifier: Modifier) =
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        PromptWords(title.title) {
            Text(
                it,
                color = Color.White,
                style = MaterialTheme.nuvioTypeScale.titleLg.copy(
                    fontSize = if (large) 28.sp else 20.sp, lineHeight = if (large) 34.sp else 25.sp, fontWeight = FontWeight.Bold,
                ),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        ComesAndGoes(title.detail(), upright = true) { detail -> PromptWords(detail) { PlayerDetail(it) } }
        ComesAndGoes(badges.takeIf { it.isNotEmpty() }, upright = true) { PlayerBadges(it, Modifier.padding(top = 4.dp)) }
    }

/** The bar across the whole pane with the times under its ends and [note] between them. */
@Composable
private fun TabletopTimeline(
    clock: FoldPlayerClock,
    chapters: List<PlayerChapter>,
    moments: List<Long>,
    scrub: ScrubTracking,
    remaining: Boolean,
    onInteraction: () -> Unit,
    onRemainingClick: () -> Unit,
    note: @Composable () -> Unit,
) = Box(Modifier.fillMaxWidth()) {
    PlayerTimeline(
        durationMs = clock.durationMs,
        displayedPositionMs = clock.positionMs,
        bufferedPositionMs = clock.bufferedMs,
        chapters = chapters,
        moments = moments,
        onScrubChange = scrub.onChange,
        onScrubFinished = {
            onInteraction()
            scrub.onFinished(it)
        },
        // [ScrubPreview] shows the scrub time in the title's place.
        showScrubTime = false,
        trackHeight = 10.dp,
        knobSize = 26.dp,
    )
    Row(Modifier.fillMaxWidth().padding(top = TimesTop), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        FoldElapsedTime(clock)
        note()
        FoldTotalTime(clock, remaining, onRemainingClick, Alignment.CenterEnd)
    }
}

@Composable
private fun MomentsStatus(state: FoldMomentsState) = Text(
    if (state.editing) {
        stringResource(Res.string.fold_moments_edit_hint)
    } else {
        stringResource(Res.string.fold_moments_status, state.moments.marks.size, FoldMoments.Max)
    },
    color = Color.White.copy(alpha = 0.9f),
    style = MaterialTheme.nuvioTypeScale.bodyMd,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
)

/** While the bar is dragged: the time it is at, how far that is from [originMs], and the chapter there with what is left of it. */
@Composable
private fun ScrubPreview(clock: FoldPlayerClock, originMs: Long, chapters: List<PlayerChapter>, modifier: Modifier) {
    val duration = clock.durationMs
    val target = clock.positionMs().coerceIn(0L, duration)
    val delta = target - originMs.coerceIn(0L, duration)
    val index = PlayerChapters.indexAt(chapters, target)
    val chapter = chapters.getOrNull(index)
    val start = chapter?.startMs ?: 0L
    val end = (chapters.getOrNull(index + 1)?.startMs ?: duration).coerceIn(target, duration)
    val inChapter = chapter != null && start in 0L..target && end > start
    val fraction = if (inChapter) (target - start).toFloat() / (end - start) else target.toFloat() / duration
    val progress = "${(fraction * 100).roundToInt()}%"
    val progressInChapter = stringResource(Res.string.fold_chapter_progress, progress)
    Column(
        modifier
            .semantics(mergeDescendants = true) { if (inChapter) stateDescription = progressInChapter }
            .drawBehind {
                val from = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width
                val at = Offset(from + (size.width - 2 * from) * fraction.coerceIn(0f, 1f), size.height)
                drawLine(Color.White.copy(alpha = 0.3f), Offset(0f, at.y), Offset(size.width, at.y), 2.dp.toPx())
                drawLine(Color.White, Offset(from, at.y), at, 2.dp.toPx())
            }
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        FoldTimeText("${formatPlaybackTime(target)}  •  ${if (delta < 0L) "−" else "+"}${formatPlaybackTime(abs(delta))}")
        PlayerDetail(
            if (chapter == null) {
                progress
            } else {
                val name = chapter.title?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.compose_player_chapter_number, index + 1)
                "$name • ${stringResource(Res.string.compose_player_chapter_remaining, formatPlaybackTime(end - target))}"
            },
        )
    }
}

/** Every touch keeps the controls awake; while [dimmed], the first one only wakes them. */
@Composable
private fun Modifier.wakeFirst(dimmed: Boolean, onWake: () -> Unit): Modifier {
    val currentOnWake by rememberUpdatedState(onWake)
    val currentDimmed by rememberUpdatedState(dimmed)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val wakeOnly = currentDimmed
            currentOnWake()
            if (wakeOnly) {
                down.consume()
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
            }
        }
    }
}

@Composable
private fun Modifier.wakeOnly(onWake: () -> Unit): Modifier {
    val label = stringResource(Res.string.fold_player_show_controls)
    return clearAndSetSemantics {
        contentDescription = label
        onClick {
            onWake()
            true
        }
    }
}
