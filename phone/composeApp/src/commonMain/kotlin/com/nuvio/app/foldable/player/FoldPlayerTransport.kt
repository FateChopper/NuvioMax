package com.nuvio.app.foldable.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.Feel
import com.nuvio.app.features.livetv.LocalPlayerLiveChannels

/** The skip buttons' share of the play button. */
internal const val FoldSkipShare = 0.72f

internal class FoldTransportActions(val back: () -> Unit, val toggle: () -> Unit, val forward: () -> Unit)

/** ⟲10 ⏸ ⟳10 around a [play]-sized button; [upright] stacks them. Time runs left to right in every language. */
@Composable
internal fun FoldPlayerTransport(
    playing: Boolean,
    loading: Boolean,
    actions: FoldTransportActions,
    glass: FoldPlayerGlass,
    play: Dp,
    gap: Dp,
    modifier: Modifier = Modifier,
    upright: Boolean = false,
) {
    val skip = (play * FoldSkipShare).coerceAtLeast(48.dp)
    // A live channel has nothing to skip to.
    val skips = LocalPlayerLiveChannels.current == null
    val buttons = @Composable {
        if (skips) SkipButton(forward = false, glass, skip, actions.back)
        FoldPlayerButton(glass, play, actions.toggle, feel = Feel.Main) { PlayPauseIcon(playing, loading, play / 2) }
        if (skips) SkipButton(forward = true, glass, skip, actions.forward)
    }
    if (upright) {
        Column(modifier, Arrangement.spacedBy(gap), Alignment.CenterHorizontally) { buttons() }
    } else {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(modifier, Arrangement.spacedBy(gap), Alignment.CenterVertically) { buttons() }
        }
    }
}

@Composable
private fun SkipButton(forward: Boolean, glass: FoldPlayerGlass, size: Dp, onClick: () -> Unit) {
    val turn = rememberSkipTurn(forward)
    val skip = {
        turn.kick()
        onClick()
    }
    FoldPlayerButton(glass, size, skip) { SkipIcon(forward, turn, size / 2) }
}
