package com.nuvio.app.foldable.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.features.player.PlayerChapter
import com.nuvio.app.features.player.ScrubTracking
import com.nuvio.app.foldable.motion.DeviceScreen
import com.nuvio.app.foldable.motion.FoldMotion
import com.nuvio.app.foldable.motion.FoldTurnKind
import com.nuvio.app.foldable.motion.ScreenMoves
import com.nuvio.app.foldable.motion.pressScale
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.player_listening
import nuvio.composeapp.generated.resources.player_listening_watch
import nuvio.composeapp.generated.resources.player_next_episode
import org.jetbrains.compose.resources.stringResource

/** The screen of the device that shows the app; null where nothing tells. */
internal val LocalDeviceScreen = compositionLocalOf<DeviceScreen?> { null }

/** Whether the player on screen only sounds. */
internal object ListeningNow {
    var on by mutableStateOf(false)

    /** The phone may turn its screen off, as it does anywhere else. */
    var screenRests by mutableStateOf(false)
}

/** Calls [onShut] when the phone is folded onto its cover, and [onOpen] when it is opened again. */
@Composable
internal fun FollowFolding(onShut: () -> Unit, onOpen: () -> Unit) {
    val screen = LocalDeviceScreen.current ?: return
    val moves = remember { ScreenMoves() }
    val shut by rememberUpdatedState(onShut)
    val open by rememberUpdatedState(onOpen)
    LaunchedEffect(screen) {
        when (moves.to(screen)) {
            FoldTurnKind.Shut -> shut()
            FoldTurnKind.Open -> open()
            null -> Unit
        }
    }
}

/** What the remote on the cover shows and does. */
internal class FoldRemote(
    val title: String,
    val episode: String?,
    val art: String?,
    val playing: Boolean,
    val loading: Boolean,
    val clock: FoldPlayerClock,
    val chapters: List<PlayerChapter>,
    val transport: FoldTransportActions,
    val scrub: ScrubTracking,
    val remaining: Boolean,
    val onRemainingClick: () -> Unit,
    val onNext: (() -> Unit)?,
    val onWatch: () -> Unit,
)

/** The cover of a phone that was folded while a video played: its sound goes on, and this is the remote for it. */
@Composable
internal fun FoldListening(shown: Boolean, screenRests: Boolean = true, onTouch: () -> Unit = {}, remote: () -> FoldRemote) {
    val touched by rememberUpdatedState(onTouch)
    // Without the service behind it, Android would silence the app soon after the screen went off.
    val rests = shown && screenRests && AppFeaturePolicy.mediaPlaybackForegroundServiceEnabled
    DisposableEffect(shown, rests) {
        ListeningNow.on = shown
        ListeningNow.screenRests = rests
        onDispose {
            ListeningNow.on = false
            ListeningNow.screenRests = false
        }
    }
    AnimatedVisibility(shown, enter = fadeIn(FoldMotion.fade()), exit = fadeOut(FoldMotion.fade())) {
        val watchTouches = Modifier.pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                touched()
            }
        }
        FoldRemoteScreen(remote(), watchTouches)
    }
}

@Composable
private fun FoldRemoteScreen(remote: FoldRemote, modifier: Modifier) = BoxWithConstraints(
    // Opaque to touches too: the player's own gestures lie below.
    modifier.fillMaxSize().foldPlayerLit().pointerInput(Unit) { detectTapGestures { } }
        .windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 20.dp, vertical = 12.dp),
    contentAlignment = Alignment.Center,
) {
    if (maxWidth > maxHeight) {
        val art = minOf(maxHeight, maxWidth * 0.32f)
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
            RemoteArt(remote.art, Modifier.size(art))
            RemoteControls(remote, Modifier.weight(1f).widthIn(max = 640.dp))
        }
    } else {
        val art = minOf(maxWidth, maxHeight * 0.42f)
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
            RemoteArt(remote.art, Modifier.size(art))
            RemoteControls(remote, Modifier.widthIn(max = 560.dp))
        }
    }
}

@Composable
private fun RemoteArt(art: String?, modifier: Modifier) {
    val shape = RoundedCornerShape(28.dp)
    AsyncImage(
        model = art,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier.aspectRatio(1f).foldPlayerGlass(foldGlassOverLight(), corner = 28.dp).clip(shape),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemoteControls(remote: FoldRemote, modifier: Modifier) = Column(
    modifier,
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    val glass = foldGlassOverLight()
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Headphones, null, Modifier.size(18.dp), Color.White.copy(alpha = 0.78f))
        Text(stringResource(Res.string.player_listening), color = Color.White.copy(alpha = 0.78f), style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
    Text(
        remote.title,
        color = Color.White,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    remote.episode?.let {
        Text(
            it,
            color = Color.White.copy(alpha = 0.78f),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    FoldTimeRow(
        clock = remote.clock,
        chapters = remote.chapters,
        scrub = remote.scrub,
        remaining = remote.remaining,
        onInteraction = {},
        onRemainingClick = remote.onRemainingClick,
    )
    FoldPlayerTransport(remote.playing, remote.loading, remote.transport, glass, play = 72.dp, gap = 24.dp)
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RemoteButton(Icons.Rounded.Tv, stringResource(Res.string.player_listening_watch), glass, remote.onWatch)
        remote.onNext?.let { RemoteButton(Icons.Rounded.SkipNext, stringResource(Res.string.player_next_episode), glass, it) }
    }
}

@Composable
private fun RemoteButton(icon: ImageVector, label: String, glass: FoldPlayerGlass, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Row(
        Modifier.pressScale(press).foldPlayerGlass(glass, corner = 24.dp).clip(CircleShape)
            .clickable(press, LocalIndication.current, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp), Color.White)
        Text(label, color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}
