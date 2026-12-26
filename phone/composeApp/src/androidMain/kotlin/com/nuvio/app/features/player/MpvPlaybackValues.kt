package com.nuvio.app.features.player

/** mpv's native sub-scale: the ASS style's scale (only when overriding by scale) times the window's "Size on this screen". */
internal fun mpvSubScale(assOverride: String?, assScale: Double, classScale: Double): Double =
    (if (assOverride == "scale") assScale else 1.0) * classScale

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
