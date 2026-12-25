package com.nuvio.app.features.player.motion

import com.nuvio.app.features.player.upscale.UpscaleVideo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExoMotionTest {
    private val film = UpscaleVideo(1920, 1080, 24f, hdr = false)

    @Test
    fun `each frame becomes as many pictures as the screen shows meanwhile`() {
        assertEquals(5, motionPicturesPerFrame(41_708, 120f, 5))
        assertEquals(4, motionPicturesPerFrame(33_367, 120f, 5))
        assertEquals(2, motionPicturesPerFrame(41_708, 60f, 5))
        assertEquals(2, motionPicturesPerFrame(16_683, 120f, 5))
        assertEquals(1, motionPicturesPerFrame(16_683, 60f, 5))
        assertEquals(2, motionPicturesPerFrame(41_708, 120f, 2))
    }

    @Test
    fun `times in whole milliseconds and a screen just under its rate give an even count`() {
        for (rate in listOf(119.88f, 119.99f, 119.99999f, 120f, 120.00001f)) {
            for (frameUs in listOf(41_000L, 42_000L)) assertEquals(5, motionPicturesPerFrame(frameUs, rate, 5), "$frameUs at $rate")
            for (frameUs in listOf(16_000L, 17_000L)) assertEquals(2, motionPicturesPerFrame(frameUs, rate, 5), "$frameUs at $rate")
            assertEquals(4, motionPicturesPerFrame(40_000, rate, 5))
        }
    }

    @Test
    fun `a film played faster needs fewer pictures`() {
        assertEquals(2, motionPicturesPerFrame(41_708, 120f, 5, speed = 2f))
        assertEquals(1, motionPicturesPerFrame(16_683, 120f, 5, speed = 2f))
    }

    @Test
    fun `picking a version it is not made for stops it`() {
        val motion = ExoMotion(120f) { false }
        assertTrue(motion.onVideoSelected(listOf(film)))
        assertFalse(motion.onVideoSelected(listOf(film)))
        assertTrue(motion.onVideoSelected(listOf(film.copy(hdr = true))))
        assertNull(motion.effect())
    }

    @Test
    fun `a jump in the film is left alone`() {
        assertEquals(1, motionPicturesPerFrame(0, 120f, 5))
        assertEquals(1, motionPicturesPerFrame(-41_708, 120f, 5))
        assertEquals(1, motionPicturesPerFrame(2_000_000, 120f, 5))
    }

    @Test
    fun `only films this is made for get it`() {
        fun asked(video: UpscaleVideo, rate: Float = 120f, rest: Boolean = false) = ExoMotion(rate) { rest }.onVideoSelected(listOf(video))
        assertTrue(asked(film))
        assertFalse(asked(film.copy(hdr = true)))
        assertFalse(asked(film.copy(width = 3840, height = 2160)))
        assertFalse(asked(film.copy(frameRate = 60f), rate = 60f))
        assertFalse(asked(film, rest = true))
    }

    @Test
    fun `the upscaler counts the pictures filled in`() {
        val motion = ExoMotion(120f) { false }
        assertEquals(24f, motion.filled(film).frameRate)
        motion.onVideoSelected(listOf(film))
        assertEquals(120f, motion.filled(film).frameRate)
    }

    @Test
    fun `it stops for good when the device needs rest`() {
        var hot = false
        val motion = ExoMotion(120f) { hot }
        motion.onVideoSelected(listOf(film))
        assertNotNull(motion.effect())
        assertFalse(motion.stopIfRestNeeded())
        hot = true
        assertTrue(motion.stopIfRestNeeded())
        hot = false
        assertFalse(motion.onVideoSelected(listOf(film)))
        assertNull(motion.effect())
    }
}
