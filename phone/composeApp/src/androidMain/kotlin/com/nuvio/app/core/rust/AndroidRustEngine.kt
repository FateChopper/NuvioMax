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

    external override fun translationLanguages(): String?

    external override fun translationLanguage(name: String, text: String): String?

    external override fun translationFiles(from: String, to: String, better: Boolean): String?

    external override fun loadTranslation(from: String, to: String, folder: String, better: Boolean): Boolean

    external override fun unloadTranslation(better: Boolean)

    external override fun translate(
        startsMs: LongArray, endsMs: LongArray, texts: Array<String>, threads: Int, better: Boolean,
    ): Array<String>?

    external override fun facesFile(): String?

    external override fun loadFaces(file: String, threads: Int): Boolean

    external override fun unloadFaces()

    external override fun learnFace(rgba: ByteArray, width: Int, height: Int): FloatArray?

    external override fun findFaces(rgba: ByteArray, width: Int, height: Int, pq: Boolean, known: FloatArray, owners: IntArray): IntArray?
}
