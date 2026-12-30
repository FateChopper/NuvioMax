package com.nuvio.app.features.aisearch

import kotlin.math.sqrt

/**
 * A small language model that turns a text into a point, so that texts about the same thing lie close together. It
 * needs a fraction of a millisecond, so every search uses it, also on phones without the large model.
 *
 * The numbers are those of minishlab/potion-retrieval-32M (MIT), 128 per word part, in 8 bits. The file holds the
 * count of word parts, the numbers for each, the length of the word list, that list, a scale for each word part, and
 * the numbers. It understands English best.
 */
internal class Meaning(private val file: ByteArray) {
    private val size = int(4)
    private val scales = 12 + int(8)
    private val numbers = scales + int(0) * 4
    private val words: Map<String, Int> =
        file.decodeToString(12, scales).split('\n').withIndex().associate { (at, word) -> word to at }

    init {
        require(file.size == numbers + int(0) * size) { "The model is cut off" }
    }

    /** Null when it knows none of the words. */
    fun of(text: String): FloatArray? {
        val sum = FloatArray(size)
        parts(text).forEach { word ->
            val scale = Float.fromBits(int(scales + word * 4))
            val start = numbers + word * size
            for (at in 0 until size) sum[at] += file[start + at] * scale
        }
        val length = sqrt(sum.fold(0f) { total, number -> total + number * number })
        if (length == 0f) return null
        for (at in sum.indices) sum[at] /= length
        return sum
    }

    /** Splits a text into the parts of words that the model has numbers for, the longest first. */
    internal fun parts(text: String): List<Int> = split(text.lowercase()).flatMap { word ->
        val found = mutableListOf<Int>()
        var from = 0
        while (from < word.length) {
            val lead = if (from == 0) "" else "##"
            val to = (word.length downTo from + 1).firstOrNull { lead + word.substring(from, it) in words }
                ?: return@flatMap emptyList()
            found += words.getValue(lead + word.substring(from, to))
            from = to
        }
        found
    }

    private fun split(text: String): List<String> = buildList {
        val word = StringBuilder()
        fun end() {
            if (word.length in 1..LONGEST_WORD) add(word.toString())
            word.clear()
        }
        for (letter in text) {
            when {
                letter.isLetterOrDigit() && !letter.standsAlone() -> word.append(plainLetter(letter))
                letter.category.code.startsWith("M") -> Unit
                else -> {
                    end()
                    if (!letter.isWhitespace() && !letter.isISOControl()) add(letter.toString())
                }
            }
        }
        end()
    }

    private fun int(at: Int): Int =
        (0..3).sumOf { (file[at + it].toInt() and 0xff) shl (8 * it) }

    private companion object {
        const val LONGEST_WORD = 100
    }
}

/** 1 for the same meaning, about 0 for nothing in common. */
internal infix fun FloatArray.near(other: FloatArray): Float {
    var sum = 0f
    for (at in indices) sum += this[at] * other[at]
    return sum
}

/** Chinese characters are words of their own. */
private fun Char.standsAlone() = this in '\u3400'..'\u4dbf' || this in '\u4e00'..'\u9fff' || this in '\uf900'..'\ufaff'

private const val ACCENTED = "àáâãäåçèéêëìíîïñòóôõöùúûüýÿāăąćĉċčďēĕėęěĝğġģĥĩīĭįĵķĺļľńņňōŏőŕŗřśŝşšţťũūŭůűųŵŷźżžơưǎǐǒǔșț"
private const val PLAIN = "aaaaaaceeeeiiiinooooouuuuyyaaaccccdeeeeegggghiiiijklllnnnooorrrssssttuuuuuuwyzzzouaioust"

internal fun plainLetter(letter: Char): Char = ACCENTED.indexOf(letter).let { if (it < 0) letter else PLAIN[it] }
