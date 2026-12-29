package com.nuvio.app.features.player

import com.nuvio.app.foldable.motion.ComesAndGoes
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.features.library.localizedStringOrDefault
import com.nuvio.app.features.player.upscale.MotionState
import com.nuvio.app.features.player.upscale.UpscaleChoice
import com.nuvio.app.foldable.rememberFrameRateSample
import kotlin.math.roundToInt
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun StreamInfoOverlay(
    visible: Boolean,
    addonName: String,
    addonLogo: String?,
    streamName: String,
    streamDescription: String?,
    playbackEngine: AndroidPlaybackEngine?,
    serverPlayback: String?,
    mediaInfo: PlayerMediaInfo,
    audioTrack: AudioTrack?,
    subtitleTrack: SubtitleTrack?,
    addonSubtitle: AddonSubtitle?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PlayerOverlayScaffold(
        visible = visible,
        onDismiss = onDismiss,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 44.dp, vertical = 20.dp),
    ) {
        // Hidden: a long press shows the display's frame rate until the overlay closes.
        var showFrameRate by remember { mutableStateOf(false) }
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .pointerInput(onDismiss) {
                    detectTapGestures(onLongPress = { showFrameRate = !showFrameRate }, onTap = { onDismiss() })
                }
                .verticalScroll(rememberScrollState()),
        ) {
            StreamInfoSection(stringResource(Res.string.stream_info_section_source)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!addonLogo.isNullOrBlank()) {
                        AsyncImage(
                            model = addonLogo,
                            contentDescription = addonName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(32.dp).clip(RoundedCornerShape(6.dp)),
                        )
                        Spacer(Modifier.width(12.dp))
                    }
                    Column {
                        Text(
                            text = addonName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (streamName.isNotBlank() && streamName != addonName) {
                            StreamInfoSecondaryText(streamName)
                        }
                    }
                }
                if (!streamDescription.isNullOrBlank()) {
                    StreamInfoSecondaryText(streamDescription, Modifier.padding(top = 2.dp))
                }
                if (playbackEngine != null || serverPlayback != null) {
                    Spacer(Modifier.height(6.dp))
                    StreamInfoRow {
                        StreamInfoItem(stringResource(Res.string.stream_info_player_engine), playbackEngine?.label)
                        StreamInfoItem(stringResource(Res.string.stream_info_server), serverPlayback)
                    }
                }
            }

            ComesAndGoes(Unit.takeIf { mediaInfo.videoCodec != null || mediaInfo.videoWidth != null || mediaInfo.videoFrameRate != null }, Modifier.padding(top = 12.dp), upright = true) {
                StreamInfoSection(stringResource(Res.string.stream_info_section_video)) {
                    StreamInfoRow {
                        StreamInfoItem(stringResource(Res.string.stream_info_codec), mediaInfo.videoCodec)
                        StreamInfoItem(
                            stringResource(Res.string.stream_info_resolution),
                            if (mediaInfo.videoWidth != null && mediaInfo.videoHeight != null) {
                                formatResolution(mediaInfo.videoWidth, mediaInfo.videoHeight)
                            } else null,
                        )
                        StreamInfoItem(
                            stringResource(Res.string.stream_info_frame_rate),
                            mediaInfo.videoFrameRate?.let { "${formatDecimal(it.toDouble(), 3)} fps" },
                        )
                        StreamInfoItem(
                            stringResource(Res.string.stream_info_bitrate),
                            mediaInfo.videoBitrate?.let(::formatBitrate),
                        )
                        StreamInfoItem(
                            stringResource(Res.string.settings_playback_upscaling),
                            mediaInfo.upscaling?.localizedLabel(),
                        )
                        StreamInfoItem(
                            stringResource(Res.string.settings_playback_smooth_motion),
                            mediaInfo.motion?.localizedLabel(),
                        )
                    }
                }
            }

            ComesAndGoes(Unit.takeIf { mediaInfo.audioCodec != null || mediaInfo.audioChannels != null || audioTrack?.language != null }, Modifier.padding(top = 12.dp), upright = true) {
                StreamInfoSection(stringResource(Res.string.stream_info_section_audio)) {
                    StreamInfoRow {
                        StreamInfoItem(stringResource(Res.string.stream_info_codec), mediaInfo.audioCodec)
                        StreamInfoItem(
                            stringResource(Res.string.stream_info_channels),
                            mediaInfo.audioChannels?.let(::formatChannelLayout),
                        )
                        StreamInfoItem(
                            stringResource(Res.string.stream_info_sample_rate),
                            mediaInfo.audioSampleRate?.let { "${formatDecimal(it / 1000.0, 1)} kHz" },
                        )
                        StreamInfoItem(
                            stringResource(Res.string.stream_info_language),
                            audioTrack?.language?.takeIf { it.isNotBlank() }?.let { languageLabelForCode(it) },
                        )
                    }
                }
            }

            ComesAndGoes(Unit.takeIf { addonSubtitle != null || subtitleTrack != null }, Modifier.padding(top = 12.dp), upright = true) {
                StreamInfoSection(stringResource(Res.string.stream_info_section_subtitle)) {
                    StreamInfoRow {
                        StreamInfoItem(
                            stringResource(Res.string.stream_info_name),
                            addonSubtitle?.display ?: subtitleTrack?.let {
                                localizedTrackDisplayName(it.label, it.language, it.index)
                            },
                        )
                        StreamInfoItem(
                            stringResource(Res.string.stream_info_language),
                            (addonSubtitle?.language ?: subtitleTrack?.language)
                                ?.takeIf { it.isNotBlank() }
                                ?.let { languageLabelForCode(it) },
                        )
                        StreamInfoItem(
                            stringResource(Res.string.stream_info_source),
                            stringResource(
                                if (addonSubtitle != null) {
                                    Res.string.stream_info_subtitle_source_addon
                                } else {
                                    Res.string.stream_info_subtitle_source_embedded
                                },
                            ),
                        )
                    }
                }
            }

            ComesAndGoes(Unit.takeIf { showFrameRate }, Modifier.padding(top = 12.dp), upright = true) { DisplayFrameRateSection() }
        }
    }
}

@Composable
private fun DisplayFrameRateSection() {
    val sample = rememberFrameRateSample() ?: return
    StreamInfoSection(stringResource(Res.string.fold_stream_info_section_display)) {
        StreamInfoRow {
            StreamInfoItem(stringResource(Res.string.fold_stream_info_refresh_rate), "${sample.refreshHz.roundToInt()} Hz")
            StreamInfoItem(
                stringResource(Res.string.fold_stream_info_late_frames),
                stringResource(Res.string.fold_stream_info_late_of_total, sample.late, sample.frames),
            )
        }
    }
}

@Composable
private fun StreamInfoSection(
    title: String,
    content: @Composable () -> Unit,
) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = Color.White.copy(alpha = 0.8f),
        )
        Spacer(Modifier.height(4.dp))
        content()
    }
}

@Composable
private fun StreamInfoRow(content: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(28.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        content()
    }
}

@Composable
private fun StreamInfoItem(
    label: String,
    value: String?,
    modifier: Modifier = Modifier,
) {
    if (value == null) return
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.5f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun StreamInfoSecondaryText(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text.replace("\n", " · "),
        style = MaterialTheme.typography.bodyMedium,
        color = Color.White.copy(alpha = 0.7f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
private fun UpscaleChoice.localizedLabel(): String = when (this) {
    is UpscaleChoice.Use -> stringResource(Res.string.stream_info_upscaling_on, plan.label)
    UpscaleChoice.SharpEnough -> stringResource(Res.string.stream_info_upscaling_sharp_enough)
    UpscaleChoice.Hdr -> stringResource(Res.string.stream_info_upscaling_hdr)
    UpscaleChoice.TooSlow -> stringResource(Res.string.stream_info_upscaling_too_slow)
    UpscaleChoice.Resting -> stringResource(Res.string.stream_info_upscaling_resting)
}

@Composable
private fun MotionState.localizedLabel(): String = when (this) {
    is MotionState.Filled -> stringResource(if (byAi) Res.string.stream_info_motion_ai else Res.string.stream_info_motion_on, rate)
    MotionState.Enough -> stringResource(Res.string.stream_info_motion_enough)
    MotionState.Hdr -> stringResource(Res.string.stream_info_motion_hdr)
    MotionState.TooLarge -> stringResource(Res.string.stream_info_motion_too_large)
    MotionState.TooSlow -> stringResource(Res.string.stream_info_upscaling_too_slow)
    MotionState.Resting -> stringResource(Res.string.stream_info_upscaling_resting)
}

private fun formatResolution(width: Int, height: Int): String {
    val maxDimension = maxOf(width, height)
    val label = when {
        maxDimension >= 3600 -> "4K"
        maxDimension >= 2400 -> "1440p"
        maxDimension >= 1800 -> "1080p"
        maxDimension >= 1200 -> "720p"
        maxDimension >= 800 -> "480p"
        else -> "${minOf(width, height)}p"
    }
    return "$width × $height ($label)"
}

private fun formatBitrate(bitsPerSecond: Int): String =
    when {
        bitsPerSecond >= 1_000_000 -> "${formatDecimal(bitsPerSecond / 1_000_000.0, 1)} Mbps"
        bitsPerSecond >= 1_000 -> "${(bitsPerSecond / 1_000.0).roundToInt()} kbps"
        else -> "$bitsPerSecond bps"
    }

private fun formatChannelLayout(channels: Int): String =
    when (channels) {
        1 -> localizedStringOrDefault(Res.string.audio_channels_mono, "Mono")
        2 -> localizedStringOrDefault(Res.string.audio_channels_stereo, "Stereo")
        6 -> "5.1"
        8 -> "7.1"
        else -> "${channels}ch"
    }

private fun formatDecimal(value: Double, decimals: Int): String {
    var factor = 1.0
    repeat(decimals) { factor *= 10 }
    return ((value * factor).roundToInt() / factor).toString().removeSuffix(".0")
}
