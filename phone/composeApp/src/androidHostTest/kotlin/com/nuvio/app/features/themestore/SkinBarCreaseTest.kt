package com.nuvio.app.features.themestore

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class SkinBarCreaseTest {
    private val sizes = intArrayOf(100, 100, 100, 100, 50)

    @Test
    fun `a tab on the crease goes behind it, and the profile stays at the end`() {
        assertContentEquals(intArrayOf(0, 110, 220, 345, 750), tabStarts(800, sizes, spacing = 10, profileLast = true, crease = 350..350, clear = 5))
        assertContentEquals(intArrayOf(0, 110, 220, 330, 750), tabStarts(800, sizes, spacing = 10, profileLast = true, crease = null, clear = 5))
    }

    @Test
    fun `tabs beside the crease stay where they are`() {
        assertContentEquals(intArrayOf(0, 110, 220, 330, 750), tabStarts(800, sizes, spacing = 10, profileLast = true, crease = 325..325, clear = 5))
    }

    @Test
    fun `without room for a gap the tabs stay together`() {
        assertContentEquals(intArrayOf(0, 110, 220, 330, 445), tabStarts(495, sizes, spacing = 10, profileLast = true, crease = 380..380, clear = 5))
    }

    @Test
    fun `a pill of tabs takes the shorter way off the crease`() {
        val starts = intArrayOf(0, 100, 200)
        val three = intArrayOf(100, 100, 100)
        assertEquals(25, stepAside(starts, three, crease = 130..130, clear = 5))
        assertEquals(-25, stepAside(starts, three, crease = 170..170, clear = 5))
        assertEquals(0, stepAside(starts, three, crease = 200..200, clear = 5))
    }
}
