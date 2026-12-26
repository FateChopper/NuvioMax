package com.nuvio.app.features.player.upscale

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MpvPictureTest {
    private var nowMs = 0L
    private val writes = mutableMapOf<String, String>()
    private var dropped = 0
    private val mpv = object : MpvProperties {
        override fun get(name: String) = "$dropped"
        override fun set(name: String, value: String) {
            writes[name] = value
        }
    }
    private val picture = MpvPicture { nowMs }

    private fun play(droppedPerStep: Int, upscaling: Boolean = false) = repeat(6) {
        nowMs += 5_000
        dropped += droppedPerStep
        picture.update(mpv, upscaling)
    }

    @Test
    fun `stays fine while frames arrive in time`() {
        play(droppedPerStep = 0)
        assertTrue(writes.isEmpty())
    }

    @Test
    fun `turns plain when frames keep dropping`() {
        play(droppedPerStep = 20)
        assertEquals(MpvPicture.Plain, writes)
    }

    @Test
    fun `leaves dropped frames to the upscaler while it works`() {
        play(droppedPerStep = 20, upscaling = true)
        assertTrue(writes.isEmpty())
    }

    @Test
    fun `plain undoes what costs time`() {
        assertTrue(MpvPicture.Fine.keys.containsAll(MpvPicture.Plain.keys))
    }
}
