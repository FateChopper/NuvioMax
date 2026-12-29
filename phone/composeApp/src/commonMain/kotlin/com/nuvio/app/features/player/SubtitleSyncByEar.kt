package com.nuvio.app.features.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.foldable.motion.pressScale
import com.nuvio.app.foldable.player.foldGlassOverVideo
import com.nuvio.app.foldable.player.foldPlayerGlass
import com.nuvio.app.foldable.player.foldPromptEnter
import com.nuvio.app.foldable.player.foldPromptExit
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

// Sets the subtitle delay from two taps: one when a line is heard, one when it is seen, in either order. A person
// taps equally late both times, so the reaction time cancels out. The idea is from Nuvio Enhanced (GPL-3.0).

/** Opens sync by ear from the subtitle panel; null where there is no player behind it. */
internal val LocalSyncByEar = staticCompositionLocalOf<(() -> Unit)?> { null }

internal data class SyncByEar(val heardMs: Long? = null, val sawMs: Long? = null) {
    /** The delay both taps give on top of [delayMs], once there are two of them. */
    fun delayFrom(delayMs: Int): Int? {
        if (heardMs == null || sawMs == null) return null
        return (delayMs + heardMs - sawMs).coerceIn(SUBTITLE_DELAY_MIN_MS.toLong(), SUBTITLE_DELAY_MAX_MS.toLong()).toInt()
    }
}

internal fun PlayerScreenRuntime.startSyncByEar() {
    showSubtitleModal = false
    controlsVisible = false
    syncByEar = SyncByEar()
}

private fun PlayerScreenRuntime.tapSyncByEar(next: SyncByEar) {
    val delay = next.delayFrom(subtitleDelayMs)
    if (delay != null) setSubtitleDelay(delay)
    syncByEar = if (delay != null) SyncByEar() else next
}

@Composable
internal fun PlayerScreenRuntime.SyncByEarCard(modifier: Modifier = Modifier) {
    val taps = syncByEar
    AnimatedVisibility(taps != null, modifier, foldPromptEnter, foldPromptExit) {
        val current = taps ?: SyncByEar()
        Column(
            Modifier
                .widthIn(max = 380.dp)
                .foldPlayerGlass(foldGlassOverVideo(), corner = 26.dp)
                .padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(Res.string.player_sync_by_ear),
                    Modifier.weight(1f),
                    color = Color.White,
                    style = MaterialTheme.nuvioTypeScale.bodyLg.copy(fontWeight = FontWeight.SemiBold),
                )
                IconButton({ syncByEar = null }, Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.Close, stringResource(Res.string.action_close), tint = Color.White)
                }
            }
            Column(Modifier.padding(end = 12.dp), Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(
                        when {
                            current.heardMs != null -> Res.string.player_sync_by_ear_wait_saw
                            current.sawMs != null -> Res.string.player_sync_by_ear_wait_heard
                            else -> Res.string.player_sync_by_ear_hint
                        },
                    ),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = Color.White.copy(alpha = 0.78f),
                    style = MaterialTheme.nuvioTypeScale.bodyMd,
                )
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                    TapButton(Icons.Rounded.Hearing, stringResource(Res.string.player_sync_by_ear_heard), current.heardMs != null, Modifier.weight(1f)) {
                        tapSyncByEar(current.copy(heardMs = currentPlaybackPositionMs()))
                    }
                    TapButton(Icons.Rounded.Visibility, stringResource(Res.string.player_sync_by_ear_saw), current.sawMs != null, Modifier.weight(1f)) {
                        tapSyncByEar(current.copy(sawMs = currentPlaybackPositionMs()))
                    }
                }
                Text(
                    stringResource(Res.string.player_sync_by_ear_delay, formatSubtitleDelay(subtitleDelayMs)),
                    color = Color.White.copy(alpha = 0.78f),
                    style = MaterialTheme.nuvioTypeScale.labelSm,
                )
            }
        }
    }
}

@Composable
private fun TapButton(icon: ImageVector, label: String, tapped: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    val ink = if (tapped) scheme.onPrimary else Color.White
    Row(
        modifier
            .pressScale(press)
            .clip(RoundedCornerShape(16.dp))
            .background(if (tapped) scheme.primary else Color.White.copy(alpha = 0.12f))
            .clickable(press, LocalIndication.current, role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 12.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = ink)
        Text(label, color = ink, style = MaterialTheme.nuvioTypeScale.bodyMd.copy(fontWeight = FontWeight.SemiBold))
    }
}
