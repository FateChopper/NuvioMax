package com.nuvio.app.features.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.core.ui.nuvio
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/** One of the qualities an adaptive stream (HLS, DASH) offers. [id] belongs to the engine that listed it. */
data class PlayerVideoQuality(
    val id: String,
    val width: Int,
    val height: Int,
    val bitrate: Int,
    val frameRate: Float = 0f,
)

/**
 * The qualities worth a menu: best first and each picture once, at its highest bitrate. Streams name wide films by
 * their cropped height, so 1920 x 800 is still 1080p.
 */
internal fun List<PlayerVideoQuality>.forMenu(): List<PlayerVideoQuality> =
    filter { it.height > 0 || it.bitrate > 0 }
        .sortedWith(compareByDescending<PlayerVideoQuality> { it.lines }.thenByDescending { it.frameRate }.thenByDescending { it.bitrate })
        .distinctBy { if (it.lines > 0) it.label() else it.id }
        .takeIf { it.size > 1 }
        .orEmpty()

private val PlayerVideoQuality.lines: Int
    get() = StandardLines.firstOrNull { height >= it * 0.97 || width >= it * 16 / 9 * 0.97 } ?: height

internal fun PlayerVideoQuality.label(): String = when {
    lines <= 0 -> bitrateLabel()
    lines >= 2160 -> "4K"
    else -> "${lines}p"
} + if (frameRate >= 48f) " ${frameRate.roundToInt()}" else ""

internal fun PlayerVideoQuality.bitrateLabel(): String = when {
    bitrate <= 0 -> ""
    bitrate >= 9_950_000 -> "${(bitrate / 1_000_000f).roundToInt()} Mbps"
    else -> (bitrate / 100_000f).roundToInt().coerceAtLeast(1).let { "${it / 10}.${it % 10} Mbps" }
}

private val StandardLines = listOf(2160, 1440, 1080, 720, 576, 480, 360, 240, 144)

/** Lists the qualities once the stream has loaded. A single file has none, and the button stays away. */
@Composable
internal fun PlayerScreenRuntime.BindVideoQualities() {
    LaunchedEffect(playerController, activeSourceUrl, initialLoadCompleted) {
        videoQualities = emptyList()
        videoQualityId = null
        showQualityPanel = false
        val controller = playerController?.takeIf { initialLoadCompleted } ?: return@LaunchedEffect
        // An engine can finish reading the playlist just after the first picture.
        for (waitMs in listOf(0L, 1_000L, 3_000L)) {
            delay(waitMs)
            videoQualities = controller.getVideoQualities().forMenu()
            if (videoQualities.isNotEmpty()) return@LaunchedEffect
        }
    }
}

internal fun PlayerScreenRuntime.selectVideoQuality(quality: PlayerVideoQuality?) {
    videoQualityId = quality?.id
    playerController?.selectVideoQuality(quality)
    showQualityPanel = false
    controlsVisible = true
}

@Composable
internal fun PlayerScreenRuntime.videoQualityAction(): PlayerControlAction? {
    if (videoQualities.isEmpty()) return null
    val chosen = videoQualities.firstOrNull { it.id == videoQualityId }?.label() ?: stringResource(Res.string.player_quality_auto)
    return PlayerControlAction(
        stringResource(Res.string.player_quality_button, chosen),
        onClick = {
            showQualityPanel = true
            controlsVisible = false
        },
        icon = Icons.Rounded.HighQuality,
        label = chosen,
        button = PlayerButton.Quality,
    )
}

@Composable
internal fun PlayerQualityPanel(
    visible: Boolean,
    qualities: List<PlayerVideoQuality>,
    selectedId: String?,
    onSelect: (PlayerVideoQuality?) -> Unit,
    onDismiss: () -> Unit,
) {
    PlayerSidePanel(visible = visible, onDismiss = onDismiss) {
        Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(16.dp)) {
            PlayerPanelHeader(stringResource(Res.string.player_quality_title)) {
                PlayerDialogButton(label = stringResource(Res.string.action_close), onClick = onDismiss)
            }
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                QualityRow(
                    stringResource(Res.string.player_quality_auto),
                    stringResource(Res.string.player_quality_auto_description),
                    selected = selectedId == null,
                ) { onSelect(null) }
                qualities.forEach { quality ->
                    val detail = quality.bitrateLabel().takeIf { it != quality.label() }.orEmpty()
                    QualityRow(quality.label(), detail, selected = quality.id == selectedId) { onSelect(quality) }
                }
            }
        }
    }
}

@Composable
private fun QualityRow(title: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surfaceCard)
            .then(if (selected) Modifier.border(2.dp, colors.focusRing, shape) else Modifier)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = colors.textPrimary, style = MaterialTheme.typography.titleSmall)
            if (detail.isNotEmpty()) Text(detail, color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
        }
        if (selected) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary)
    }
}
