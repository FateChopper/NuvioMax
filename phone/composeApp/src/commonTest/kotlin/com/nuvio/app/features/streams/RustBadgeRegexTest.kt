package com.nuvio.app.features.streams

import com.nuvio.app.core.rust.BrokenRustEngine
import com.nuvio.app.core.rust.RustEngine
import com.nuvio.app.core.rust.rustEngine
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class RustBadgeRegexTest {
    private val before = rustEngine
    private var passes = 0
    private var isBroken = false

    @BeforeTest
    fun setUp() {
        rustEngine = Fake()
    }

    @AfterTest
    fun tearDown() {
        rustEngine = before
    }

    @Test
    fun `one pass finds a whole pack and Kotlin matches what Rust leaves`() {
        val patterns = listOf("HDR", "(?x)R E M U X", "Atmos", "(open")
        val filters = StreamBadgeMatcher.compile(
            StreamBadgeRules(listOf(StreamBadgeImport("https://example.test/badges.json", patterns.map { StreamBadgeFilter(name = it, pattern = it) }))),
        )
        assertEquals(patterns.take(3), filters.map { it.name })

        fun names(vararg texts: String) = StreamBadgeMatcher.matchedBadges(texts.toList(), filters).map { it.name }
        assertEquals(listOf("HDR", "(?x)R E M U X"), names("Movie REMUX", "Movie HDR"))
        assertEquals(listOf("Atmos"), names("Movie Atmos"))
        assertEquals(2, passes)
        isBroken = true
        assertEquals(listOf("HDR", "(?x)R E M U X"), names("Movie REMUX", "Movie HDR"))
    }

    @Test
    fun `Kotlin matches a pack that Rust could not read`() {
        isBroken = true
        assertEquals(listOf(true), compileBadgeRegexes(listOf("H.R")).map { it?.containsMatchIn("HDR") })
        assertEquals(0, passes)
    }

    /** Finds plain words and leaves the rest to Kotlin. */
    private inner class Fake : RustEngine by BrokenRustEngine {
        private lateinit var patterns: Array<String>

        override fun loadBadges(patterns: Array<String>, unsupported: IntArray): Int {
            if (isBroken) return -1
            this.patterns = patterns
            patterns.forEachIndexed { i, pattern -> if ('(' in pattern) unsupported[i] = 1 }
            return 0
        }

        override fun findBadges(pack: Int, texts: Array<String>): IntArray? {
            if (isBroken) return null
            passes++
            return patterns.indices.filter { i -> texts.any { patterns[i] in it } }.toIntArray()
        }
    }
}
