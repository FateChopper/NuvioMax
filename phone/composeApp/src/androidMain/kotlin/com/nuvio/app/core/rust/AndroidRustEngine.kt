package com.nuvio.app.core.rust

/** Implemented in rust/crates/android. The class and method names are part of the names of the native functions. */
internal object AndroidRustEngine : RustEngine {
    /** This engine, or null when the app has no library for this device. */
    fun load(): RustEngine? = try {
        System.loadLibrary("nuvio_rust")
        this
    } catch (_: UnsatisfiedLinkError) {
        null
    }

    external override fun loadSpeech(weights: ByteArray): Boolean

    external override fun hearSpeech(state: FloatArray, samples: FloatArray, offset: Int): Float

    external override fun correlate(
        fromFrames: IntArray, lengths: IntArray, probabilities: FloatArray, startsMs: LongArray, endsMs: LongArray,
        scales: DoubleArray, minLag: Int, maxLag: Int, perSegment: Boolean,
    ): DoubleArray?

    external override fun loadBadges(patterns: Array<String>, unsupported: IntArray): Int

    external override fun findBadges(pack: Int, texts: Array<String>): IntArray?

    external override fun saveGuide(
        source: String, destination: String, header: String, ids: String, names: String,
        nowMs: Long, aheadMs: Long, maxPerChannel: Int,
    ): Boolean
}
