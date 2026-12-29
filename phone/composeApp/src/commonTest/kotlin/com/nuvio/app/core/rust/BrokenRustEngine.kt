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
    override fun translationLanguages(): String? = null
    override fun translationLanguage(name: String, text: String): String? = null
    override fun translationFiles(from: String, to: String, better: Boolean): String? = null
    override fun loadTranslation(from: String, to: String, folder: String, better: Boolean) = false
    override fun unloadTranslation(better: Boolean) = Unit
    override fun translate(
        startsMs: LongArray, endsMs: LongArray, texts: Array<String>, threads: Int, better: Boolean,
    ): Array<String>? = null
    override fun facesFile(): String? = null
    override fun loadFaces(file: String, threads: Int) = false
    override fun unloadFaces() = Unit
    override fun learnFace(rgba: ByteArray, width: Int, height: Int): FloatArray? = null
    override fun findFaces(rgba: ByteArray, width: Int, height: Int, pq: Boolean, known: FloatArray, owners: IntArray): IntArray? = null
}
