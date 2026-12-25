package com.nuvio.app.core.rust

/** Loads the speech network and then fails in every function. */
internal object BrokenRustEngine : RustEngine {
    override fun loadSpeech(weights: ByteArray) = true
    override fun hearSpeech(state: FloatArray, samples: FloatArray, offset: Int) = Float.NaN
    override fun correlate(
        fromFrames: IntArray, lengths: IntArray, probabilities: FloatArray, startsMs: LongArray, endsMs: LongArray,
        scales: DoubleArray, minLag: Int, maxLag: Int, perSegment: Boolean,
    ): DoubleArray? = null
    override fun loadBadges(patterns: Array<String>, unsupported: IntArray) = -1
    override fun findBadges(pack: Int, texts: Array<String>): IntArray? = null
    override fun saveGuide(
        source: String, destination: String, header: String, ids: String, names: String,
        nowMs: Long, aheadMs: Long, maxPerChannel: Int,
    ) = false
}
