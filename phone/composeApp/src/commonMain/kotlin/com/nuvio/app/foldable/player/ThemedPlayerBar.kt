package com.nuvio.app.foldable.player

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.Feel
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.features.livetv.LocalPlayerLiveChannels
import com.nuvio.app.features.player.PlayerControlAction
import com.nuvio.app.features.player.PlayerControlActions
import com.nuvio.app.features.themestore.LocalSkin
import com.nuvio.app.features.themestore.SkinPlayer
import com.nuvio.app.features.themestore.tileCorner
import com.nuvio.app.foldable.motion.pressScale
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_action_pause
import nuvio.composeapp.generated.resources.detail_btn_play
import org.jetbrains.compose.resources.stringResource

/** Below this width the capsule has its transport and its tools in two rows. */
private val OneRowWidth = 600.dp
private val CapsuleWidth = 720.dp

/** How high the bar at the bottom is in a window [width] wide: the times, and what the theme puts with them. */
internal fun foldPlayerBarHeight(kind: SkinPlayer, width: Dp): Dp = when {
    kind == SkinPlayer.Line -> 100.dp
    kind == SkinPlayer.Bar -> 124.dp
    width < OneRowWidth -> 164.dp
    else -> 116.dp
}

@Composable
internal fun foldPlayerBarHeight(width: Dp): Dp = foldPlayerBarHeight(LocalSkin.current.skin.pages.player, width)

/** The colour of the part that has played: the theme's [accent] where it stands out from the rest of the bar, else white. */
internal fun playedColor(accent: Color): Color =
    if ((accent.luminance() + 0.05f) / (TrackLuminance + 0.05f) >= 3f) accent else Color.White

/** All the lower controls in one capsule. [transport] is null while a hand holds it at the side. */
@Composable
internal fun PlayerCapsule(
    times: @Composable () -> Unit,
    transport: (@Composable (Dp) -> Unit)?,
    actions: List<PlayerControlAction>,
    onInteraction: () -> Unit,
    glass: FoldPlayerGlass,
    width: Dp,
) = Box(Modifier.fillMaxWidth(), Alignment.TopCenter) {
    val height = foldPlayerBarHeight(SkinPlayer.Capsule, width)
    Column(
        Modifier.widthIn(max = CapsuleWidth).fillMaxWidth().height(height).foldPlayerGlass(glass, corner = 40.dp).padding(horizontal = 18.dp, vertical = 4.dp),
    ) {
        times()
        if (width < OneRowWidth) {
            Box(Modifier.fillMaxWidth().weight(1f), Alignment.Center) { transport?.invoke(52.dp) }
            PlayerControlActions(actions, onInteraction, atEnd = false, Modifier.fillMaxWidth())
        } else {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                transport?.let { Box(Modifier.align(Alignment.Center)) { it(52.dp) } }
                // Beside the transport, which stays in the capsule's middle, there is half of it for the tools.
                val room = (minOf(width, CapsuleWidth) - 36.dp).let { if (transport == null) it else it / 2 - 104.dp }
                PlayerControlActions(actions, onInteraction, atEnd = true, Modifier.align(if (transport == null) Alignment.Center else Alignment.CenterEnd).widthIn(max = room))
            }
        }
    }
}

/** A console's bar: across the whole edge of the screen, the times above a row of tiles. */
@Composable
internal fun PlayerConsoleBar(
    times: @Composable () -> Unit,
    playing: Boolean,
    loading: Boolean,
    /** Null while a hand holds the transport at the side. */
    transport: FoldTransportActions?,
    actions: List<PlayerControlAction>,
    onInteraction: () -> Unit,
    /** Beside the pictures, where the screen is large enough for them: unfolded, not on a cover screen. */
    words: Boolean,
    edge: Dp,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(LocalSkin.current.skin.tileCorner)
    Column(Modifier.fillMaxSize().background(colors.background.copy(alpha = 0.94f)).padding(horizontal = edge)) {
        times()
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                if (transport != null) {
                    Tile(shape, colors.primary, null, transport.toggle, feel = Feel.Main) {
                        PlayPauseIcon(playing, loading, 26.dp, color = colors.onPrimary)
                        if (words) PromptWords(playing) { TileWord(stringResource(if (it) Res.string.compose_action_pause else Res.string.detail_btn_play), colors.onPrimary) }
                    }
                    // A live channel has nothing to skip to.
                    if (LocalPlayerLiveChannels.current == null) for (forward in listOf(false, true)) {
                        val turn = rememberSkipTurn(forward)
                        val skip = {
                            turn.kick()
                            if (forward) transport.forward() else transport.back()
                        }
                        Tile(shape, colors.surface, null, skip) { SkipIcon(forward, turn, 28.dp) }
                    }
                }
                actions.forEach { action ->
                    val open = {
                        onInteraction()
                        action.onClick()
                    }
                    val hold = action.onLongClick?.let { hold ->
                        {
                            onInteraction()
                            hold()
                        }
                    }
                    Tile(shape, colors.surface, action.description, open, hold) {
                        val icon = Modifier.size(24.dp)
                        if (action.painter != null) Icon(action.painter, null, icon, action.tint)
                        else action.icon?.let { Icon(it, null, icon, action.tint) }
                        if (words) TileWord(action.label, Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun Tile(
    shape: Shape,
    face: Color,
    description: String?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    feel: Feel = Feel.Tap,
    content: @Composable () -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    Row(
        Modifier.pressScale(press, feel).height(56.dp).widthIn(min = 56.dp).clip(shape).background(face)
            .combinedClickable(press, LocalIndication.current, role = Role.Button, onLongClick = onLongClick, onClick = onClick)
            .then(if (description == null) Modifier else Modifier.semantics { contentDescription = description })
            .padding(horizontal = 14.dp),
        Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun TileWord(text: String, color: Color) =
    Text(text, color = color, style = MaterialTheme.typography.labelLarge, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)

/** The light of the unplayed part, white at a quarter over a dark picture. */
private const val TrackLuminance = 0.05f
