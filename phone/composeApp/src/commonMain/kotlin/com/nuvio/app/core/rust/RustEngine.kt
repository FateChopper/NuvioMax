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

    /** The codes of the languages that subtitles can be translated to and from, one per line. Null after a failure. */
    fun translationLanguages(): String?

    /** The code of the language that a subtitle is marked with, or that its [text] is clearly in. Null when neither says. */
    fun translationLanguage(name: String, text: String): String?

    /**
     * The files that translate [from] one language [to] another, with the address, SHA-256 and size of each on a line.
     * Empty when they are the same language, null when there is no way. The [better] ones have a larger model in them,
     * and are null when there is none or this device can't take it.
     */
    fun translationFiles(from: String, to: String, better: Boolean = false): String?

    /**
     * Reads those files from [folder], where each has its SHA-256 as its name. False when one is missing or broken.
     * The [better] ones are loaded after the others and stay beside them.
     */
    fun loadTranslation(from: String, to: String, folder: String, better: Boolean = false): Boolean

    /** Gives back the memory of [loadTranslation], or only that of what is [better]. */
    fun unloadTranslation(better: Boolean = false)

    /** Translates lines that follow each other, each into as many lines of text as fit. Null after a failure. */
    fun translate(
        startsMs: LongArray, endsMs: LongArray, texts: Array<String>, threads: Int, better: Boolean = false,
    ): Array<String>?

    /** The file of the network that tells faces apart: its name, SHA-256 and size. */
    fun facesFile(): String?

    /** Reads that [file] for [threads] processor cores. False when it is missing or broken. */
    fun loadFaces(file: String, threads: Int): Boolean

    /** Gives back the memory of [loadFaces]. */
    fun unloadFaces()

    /** What the face in a photo of one person looks like in numbers. Null when there is none to be told. */
    fun learnFace(rgba: ByteArray, width: Int, height: Int): FloatArray?

    /**
     * Who is in a picture, the surest first. [known] holds what [learnFace] said about photos, one after another, and
     * [owners] whose each is. [pq] says that it is from an HDR film. Null after a failure.
     */
    fun findFaces(rgba: ByteArray, width: Int, height: Int, pq: Boolean, known: FloatArray, owners: IntArray): IntArray?
}

/** Set once when the Android app starts. Where it is null, the Kotlin code does the same work. */
@Volatile
internal var rustEngine: RustEngine? = null
