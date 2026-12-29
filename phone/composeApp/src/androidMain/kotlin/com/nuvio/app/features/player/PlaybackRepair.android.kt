package com.nuvio.app.features.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer

private val DecoderErrors = setOf(
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
)

/** A sound output that refuses the format, as when it is passed through undecoded. */
private val SoundOutputErrors = setOf(
    PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED,
)

/** What other decoders may cure about this error, or null when it is not about decoding. */
@OptIn(UnstableApi::class)
internal fun PlaybackException.repairableProblem(): PlaybackProblem? = when (errorCode) {
    in SoundOutputErrors -> PlaybackProblem.Sound
    in DecoderErrors -> {
        val format = (this as? ExoPlaybackException)?.rendererFormat
        if (MimeTypes.isAudio(format?.sampleMimeType)) PlaybackProblem.Sound else PlaybackProblem.Picture
    }
    else -> null
}

private val PlaybackProblem.trackType: Int
    get() = if (this == PlaybackProblem.Picture) C.TRACK_TYPE_VIDEO else C.TRACK_TYPE_AUDIO

/** There are such tracks, and no decoder even claims one of them. */
@OptIn(UnstableApi::class)
internal fun Tracks.lacksDecoderFor(problem: PlaybackProblem): Boolean =
    containsType(problem.trackType) && !isTypeSupported(problem.trackType, /* allowExceedsCapabilities = */ true)

@OptIn(UnstableApi::class)
internal fun Tracks.repairTraits(): PlaybackTraits {
    val video = mainFormat(C.TRACK_TYPE_VIDEO)
    val audio = mainFormat(C.TRACK_TYPE_AUDIO)
    return playbackTraits(
        videoMime = video?.sampleMimeType,
        videoCodecs = video?.codecs,
        height = video?.height ?: 0,
        hdr = video?.hdrFormats().orEmpty(),
        audioMime = audio?.sampleMimeType,
        audioCodecs = audio?.codecs,
        channels = audio?.channelCount ?: 0,
    )
}

/** The track that plays, or the first when none does. */
private fun Tracks.mainFormat(type: Int): Format? {
    val tracks = groups.filter { it.type == type }.flatMap { group -> (0 until group.length).map { group to it } }
    val (group, index) = tracks.firstOrNull { (group, index) -> group.isTrackSelected(index) } ?: tracks.firstOrNull() ?: return null
    return group.getTrackFormat(index)
}

/** A playable sound track in a group other than the one that plays, in the same language if there is one. */
@OptIn(UnstableApi::class)
internal fun ExoPlayer.otherSoundTrack(): TrackSelectionOverride? {
    val language = currentTracks.mainFormat(C.TRACK_TYPE_AUDIO)?.language
    return currentTracks.groups
        .filter { it.type == C.TRACK_TYPE_AUDIO && !it.isSelected }
        .mapNotNull { group -> (0 until group.length).firstOrNull(group::isTrackSupported)?.let { group to it } }
        .maxByOrNull { (group, index) -> group.getTrackFormat(index).language == language }
        ?.let { (group, index) -> TrackSelectionOverride(group.mediaTrackGroup, index) }
}

internal fun ExoPlayer.selectOtherSoundTrack(): Boolean {
    val other = otherSoundTrack() ?: return false
    trackSelectionParameters = trackSelectionParameters.buildUpon().setOverrideForType(other).build()
    return true
}
