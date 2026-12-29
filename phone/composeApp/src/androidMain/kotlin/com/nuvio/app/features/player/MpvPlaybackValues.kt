package com.nuvio.app.features.player

import kotlin.math.roundToInt

/** mpv's native sub-scale: the ASS style's scale (only when overriding by scale) times the window's "Size on this screen". */
internal fun mpvSubScale(assOverride: String?, assScale: Double, classScale: Double): Double =
    (if (assOverride == "scale") assScale else 1.0) * classScale

/** [px] in mpv's unit for text, a 720th of the height it draws on, [heightPx]. */
internal fun mpvSubtitleUnits(px: Float, heightPx: Int): Double = px * 720.0 / heightPx

/** mpv sizes text by the whole line, and Android by the letters without the room above and below them. */
internal const val MPV_LINE_PER_LETTER = 1.17

/**
 * Whether mpv hides its own text subtitles and hands them to the Compose overlay (the below-hinge band or the styled
 * overlay), which applies the window's size itself. Then mpv's sub-scale draws nothing, so the size is applied once.
 */
internal fun mpvTextInOverlay(lowerCaptions: Boolean, styledOverlay: Boolean, codec: String): Boolean =
    (lowerCaptions || styledOverlay) && SubtitleRendering.supportsTextOverlay(codec) || lowerCaptions && SubtitleRendering.isAss(codec)

/**
 * Volume normalization in mpv, by FFmpeg's own filter: about the loudness of [LoudnessLeveler.TARGET_LUFS], at most
 * 12 dB louder, and nothing quieter than -48 dB is raised. It looks 1.4 seconds ahead, which mpv makes up for.
 */
internal const val MPV_VOLUME_NORMALIZATION = "lavfi=[dynaudnorm=f=250:g=11:r=0.12:p=0.89:m=4:t=0.004]"

/**
 * mpv's `af`: surround mixed down to [layout] as by [DownmixProcessor], then the volume normalization. The downmix knows
 * the channels by name, so it fits every format, and leaves mono and stereo as they are.
 */
internal fun mpvAudioFilters(layout: SpeakerLayout?, normalizesVolume: Boolean): String {
    val levels = when (layout?.unpacked) {
        null, SpeakerLayout.Dolby51 -> null
        SpeakerLayout.Surround51 -> "5.1|FL=FL|FR=FR|FC=FC|LFE=LFE|BL=BL+SL+0.7071*BC|BR=BR+SR+0.7071*BC"
        SpeakerLayout.Stereo ->
            "stereo|FL=FL+0.7071*FC+0.5*LFE+0.7071*BL+0.7071*SL+0.5*BC|FR=FR+0.7071*FC+0.5*LFE+0.7071*BR+0.7071*SR+0.5*BC"
    }
    val downmix = levels?.let { "lavfi=[pan=$it,alimiter=limit=0.98:level=0]" }
    return listOfNotNull(downmix, MPV_VOLUME_NORMALIZATION.takeIf { normalizesVolume }).joinToString(",")
}

/** mpv's `volume` percentage for an amplification of [amplificationDb] scaled by the output [gain]. */
internal fun mpvVolume(amplificationDb: Int, gain: Float): Double =
    100.0 * audioAmplificationGain(amplificationDb) * gain.coerceIn(0f, 1f)

/** The amplification and output gain behind mpv's `volume`: each setter keeps the other and returns the new percentage. */
internal class MpvVolume {
    private var amplificationDb = 0
    private var gain = 1f

    fun withAmplification(db: Int): Double {
        amplificationDb = db
        return mpvVolume(amplificationDb, gain)
    }

    fun withGain(gain: Float): Double {
        this.gain = gain
        return mpvVolume(amplificationDb, gain)
    }
}

/** Paused, mpv reports nothing to wait for even before the file is open, so an unopened file always counts as loading. */
internal fun mpvIsLoading(fileLoaded: Boolean, ended: Boolean, pausedForCache: Boolean, waiting: Boolean): Boolean =
    pausedForCache || (!ended && (!fileLoaded || waiting))

/** The margin mpv itself keeps under subtitles, as a part of the picture's height. */
private const val MPV_SUBTITLE_MARGIN = 0.03f

/** mpv's "sub-pos" for a style [bottomOffset] thousandths higher than usual, above controls that cover [floor] of the height. */
internal fun mpvSubPos(bottomOffset: Int, floor: Float): Int {
    val raised = subtitleBottomFraction(MPV_SUBTITLE_MARGIN, floor, 0f, 1f) - MPV_SUBTITLE_MARGIN
    return minOf(100 - bottomOffset / 10, 100 - (raised * 100).roundToInt()).coerceIn(0, 100)
}
