package com.nuvio.app.features.streams

import com.nuvio.app.core.rust.RustEngine
import com.nuvio.app.core.rust.rustEngine

/** A pattern that Rust matches together with the rest of its pack, which takes one pass over each text. */
internal class RustBadgeRegex(private val pack: Pack, private val index: Int) : BadgeRegex {
    override fun containsMatchIn(input: String): Boolean = index in pack.find(listOf(input))

    internal class Pack(private val rust: RustEngine, private val patterns: Array<String>) {
        private val unsupported = IntArray(patterns.size)
        private val id = rust.loadBadges(patterns, unsupported)

        /** For when Rust fails. */
        private val inKotlin by lazy { patterns.indices.map { if (it in this) compileBadgeRegex(patterns[it]) else null } }

        operator fun contains(index: Int): Boolean = id >= 0 && unsupported[index] == 0

        fun find(texts: List<String>): IntArray = rust.findBadges(id, texts.toTypedArray())
            ?: patterns.indices.filter { i -> inKotlin[i]?.let { texts.any(it::containsMatchIn) } == true }.toIntArray()
    }

    companion object {
        /**
         * For each of [filters], whether it is found in any of [texts]. [ensureActive] runs before each filter that is
         * matched on its own.
         */
        fun matches(filters: List<CompiledStreamBadgeFilter>, texts: List<String>, ensureActive: () -> Unit = {}): BooleanArray {
            val found = HashMap<Pack, Set<Int>>()
            return BooleanArray(filters.size) { i ->
                val regex = filters[i].regex
                if (regex is RustBadgeRegex) {
                    regex.index in found.getOrPut(regex.pack) { regex.pack.find(texts).toHashSet() }
                } else {
                    ensureActive()
                    texts.any(regex::containsMatchIn)
                }
            }
        }
    }
}

/** Compiles [patterns] in order, with null for each one that isn't valid. */
internal fun compileBadgeRegexes(patterns: List<String>): List<BadgeRegex?> {
    val pack = rustEngine?.takeIf { patterns.isNotEmpty() }?.let { RustBadgeRegex.Pack(it, patterns.toTypedArray()) }
    return patterns.mapIndexed { index, pattern ->
        if (pack != null && index in pack) RustBadgeRegex(pack, index) else compileBadgeRegex(pattern)
    }
}
