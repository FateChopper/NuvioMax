package com.nuvio.app.features.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

/** The variants of an adaptive stream this device can decode, as "group:track". */
@androidx.annotation.OptIn(UnstableApi::class)
internal fun ExoPlayer.videoQualities(): List<PlayerVideoQuality> =
    currentTracks.groups.flatMapIndexed { groupIndex, group ->
        if (group.type != C.TRACK_TYPE_VIDEO) return@flatMapIndexed emptyList()
        (0 until group.length).filter(group::isTrackSupported).map { index ->
            val format = group.getTrackFormat(index)
            PlayerVideoQuality(
                id = "$groupIndex:$index",
                width = format.width.coerceAtLeast(0),
                height = format.height.coerceAtLeast(0),
                bitrate = format.bitrate.takeIf { it != Format.NO_VALUE } ?: 0,
                frameRate = format.frameRate.coerceAtLeast(0f),
            )
        }
    }

/** Pins one variant, or with null lets the player adapt again. It takes effect with the next part it loads. */
internal fun ExoPlayer.selectVideoQuality(quality: PlayerVideoQuality?) {
    val parameters = trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
    val (group, track) = quality?.id?.split(':')?.map(String::toInt) ?: listOf(-1, -1)
    currentTracks.groups.getOrNull(group)?.let { parameters.setOverrideForType(TrackSelectionOverride(it.mediaTrackGroup, track)) }
    trackSelectionParameters = parameters.build()
}
