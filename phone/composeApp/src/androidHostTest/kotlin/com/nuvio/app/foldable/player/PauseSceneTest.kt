package com.nuvio.app.foldable.player

import kotlin.test.Test
import kotlin.test.assertEquals

class PauseSceneTest {
    @Test
    fun `a window taller than the picture has room below it`() {
        assertEquals(165f, barBelowPicture(width = 800f, height = 780f, aspect = 16f / 9f), 0.01f)
    }

    @Test
    fun `a wide window and a picture that fills it have none`() {
        assertEquals(0f, barBelowPicture(width = 900f, height = 400f, aspect = 16f / 9f))
        assertEquals(0f, barBelowPicture(width = 800f, height = 780f, aspect = 0f))
    }
}
