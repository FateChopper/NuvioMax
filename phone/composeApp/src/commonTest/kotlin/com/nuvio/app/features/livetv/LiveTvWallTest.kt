package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertEquals

class LiveTvWallTest {
    @Test
    fun picturesAreAsLargeAsTheScreenAllows() {
        assertEquals(1, wallColumns(1, 2000, 1000))
        assertEquals(1, wallColumns(2, 1840, 2208)) // two wide pictures above each other on an unfolded screen
        assertEquals(2, wallColumns(2, 2400, 1080))
        assertEquals(2, wallColumns(4, 2208, 1840))
    }

    @Test
    fun noPictureLiesOverABend() {
        assertEquals(2, wallColumns(3, 900, 840, bentDown = true))
        assertEquals(1, wallColumns(2, 900, 840, bentDown = true))
        assertEquals(2, wallColumns(2, 840, 900, bentAcross = true))
        assertEquals(1, wallColumns(1, 840, 900, bentAcross = true))
    }

    @Test
    fun tilesStayClearOfTheHinge() {
        assertEquals(listOf(0 until 48, 52 until 100), wallParts(100, 2, 4, null))
        assertEquals(listOf(0 until 45, 55 until 100), wallParts(100, 2, 4, 45 until 55))
        assertEquals(3, wallParts(100, 3, 4, 45 until 55).size)
    }

    @Test
    fun aChannelIsOnTheWallOnce() {
        assertEquals(listOf("a", "b"), listOf("a").withWallTile(-1, "b"))
        assertEquals(listOf("c", "b"), listOf("a", "b").withWallTile(0, "c"))
        assertEquals(listOf("b", "a"), listOf("a", "b").withWallTile(0, "b"))
        assertEquals(4, listOf("a", "b", "c", "d").withWallTile(-1, "e").size)
    }
}
