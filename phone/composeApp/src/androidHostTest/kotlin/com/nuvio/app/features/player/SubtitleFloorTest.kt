package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals

class SubtitleFloorTest {
    @Test
    fun `they stay where the style puts them while no controls show`() {
        assertEquals(0.05f, subtitleBottomFraction(0.05f, floor = 0f, below = 0f, height = 800f))
        assertEquals(98, mpvSubPos(bottomOffset = 20, floor = 0f))
    }

    @Test
    fun `they move up above the controls`() {
        assertEquals(0.25f, subtitleBottomFraction(0.05f, floor = 200f, below = 0f, height = 800f))
        assertEquals(78, mpvSubPos(bottomOffset = 20, floor = 0.25f))
    }

    @Test
    fun `a picture that ends above the window's bottom needs less`() =
        assertEquals(0.125f, subtitleBottomFraction(0.05f, floor = 200f, below = 100f, height = 800f))

    @Test
    fun `subtitles already higher than the controls don't move`() =
        assertEquals(0.3f, subtitleBottomFraction(0.3f, floor = 200f, below = 0f, height = 800f))

    @Test
    fun `controls over most of a low window leave them on the picture`() =
        assertEquals(0.6f, subtitleBottomFraction(0.05f, floor = 190f, below = 0f, height = 200f))
}
