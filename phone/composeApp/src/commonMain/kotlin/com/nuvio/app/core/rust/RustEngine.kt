package com.nuvio.app.core.rust

import kotlin.concurrent.Volatile

/**
 * The parts of the app's engine that are written in Rust (rust/ in the repository), shared with the TV and desktop apps.
 * After a failure in Rust, a function returns the value named here and its caller does the work in Kotlin.
 */
internal interface RustEngine {
    /** Loads the speech network from the app's weight file. False when Rust can't read it. */
    fun loadSpeech(weights: ByteArray): Boolean

    /** The speech probability of 512 samples of 16 kHz audio from [offset] on, or NaN. [state] is the network's memory. */
    fun hearSpeech(state: FloatArray, samples: FloatArray, offset: Int): Float

    /**
     * How well lines fit known speech at every lag from [maxLag] down to [minLag], one row per scale after
     * another. Stretch i starts at frame [fromFrames]`[i]` and takes the next [lengths]`[i]` of [probabilities].
     * Null after a failure.
     */
    fun correlate(
        fromFrames: IntArray, lengths: IntArray, probabilities: FloatArray, startsMs: LongArray, endsMs: LongArray,
        scales: DoubleArray, minLag: Int, maxLag: Int, perSegment: Boolean,
    ): DoubleArray?

    /** Reads badge [patterns] for [findBadges]. Sets [unsupported] to 1 for each one that Kotlin has to match. -1 after a failure. */
    fun loadBadges(patterns: Array<String>, unsupported: IntArray): Int

    /** The indexes of the patterns of [pack], from [loadBadges], that are found in any of [texts]. Null after a failure. */
    fun findBadges(pack: Int, texts: Array<String>): IntArray?

    /**
     * Reads the guide file at [source] and writes the part for the channels with [ids] and [names], one per line, to
     * [destination] as a saved guide that starts with [header]. False when either file is unusable.
     */
    fun saveGuide(
        source: String, destination: String, header: String, ids: String, names: String,
        nowMs: Long, aheadMs: Long, maxPerChannel: Int,
    ): Boolean
}

/** Set once when the Android app starts. Where it is null, the Kotlin code does the same work. */
@Volatile
internal var rustEngine: RustEngine? = null
