package com.nuvio.app.features.player.motion

import com.nuvio.app.features.player.upscale.MotionState
import com.nuvio.app.features.player.upscale.UpscaleVideo
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExoMotionTest {
    private val film = UpscaleVideo(1920, 1080, 24f, hdr = false)

    /** An unfolded phone. */
    private val screen = MotionScreen(2440, 2268)

    private fun times(frameUs: Long, rate: Float, speed: Float = 1f) = motionPictures(1_000_000, 1_000_000 + frameUs, rate, speed).size

    @Test
    fun `each frame becomes as many pictures as the screen shows meanwhile`() {
        assertEquals(5, times(41_708, 120f))
        assertEquals(4, times(33_367, 120f))
        assertEquals(10, times(41_708, 240f))
        assertEquals(2, times(16_683, 120f))
        assertEquals(1, times(16_683, 60f))
        assertEquals(1, times(41_708, 0f))
    }

    @Test
    fun `times in whole milliseconds and a screen just under its rate give an even count`() {
        for (rate in listOf(119.88f, 119.99f, 119.99999f, 120f, 120.00001f)) {
            for (frameUs in listOf(41_000L, 42_000L)) assertEquals(5, times(frameUs, rate), "$frameUs at $rate")
            for (frameUs in listOf(16_000L, 17_000L)) assertEquals(2, times(frameUs, rate), "$frameUs at $rate")
            assertEquals(2, times(33_000, 60f))
        }
    }

    @Test
    fun `a film that does not fit the screen gets a picture at each of its beats`() {
        for ((frameUs, rate) in listOf(41_708L to 60f, 41_667L to 60f, 40_000L to 60f, 40_000L to 90f, 41_708L to 144f)) {
            val pictures = (0L until 240).flatMap { motionPictures(it * frameUs, (it + 1) * frameUs, rate, 1f) }
            val stepUs = 1_000_000 / rate
            assertEquals(240 * frameUs / stepUs, pictures.size.toFloat(), 1.5f, "$frameUs at $rate")
            pictures.zipWithNext { a, b -> assertEquals(stepUs, (b.timeUs - a.timeUs).toFloat(), stepUs * 0.05f, "$frameUs at $rate") }
            assertTrue(pictures.all { it.between in 0f..1f })
        }
    }

    @Test
    fun `a film played faster needs fewer pictures`() {
        assertEquals(1, times(16_683, 120f, speed = 2f))
        val pictures = (0L until 100).sumOf { motionPictures(it * 41_708, (it + 1) * 41_708, 120f, 2f).size }
        assertEquals(250f, pictures.toFloat(), 2f)
    }

    @Test
    fun `a jump in the film is left alone`() {
        for (frameUs in listOf(0L, -41_708L, 2_000_000L)) assertEquals(1, times(frameUs, 120f))
    }

    @Test
    fun `any number is rounded to one the screen can show evenly`() {
        assertEquals(60f, motionRate(120f, 60))
        assertEquals(120f, motionRate(120f, 240))
        assertEquals(72f, motionRate(144f, 60))
        assertEquals(60f, motionRate(60f, 90))
        assertEquals(119.88f, motionRate(119.88f, 120))
    }

    @Test
    fun `a slow device gets half as many pictures or none`() {
        assertEquals(120f, MotionCost(search = 2f, picture = 1f).affordable(120f, 24f))
        assertEquals(60f, MotionCost(search = 5f, picture = 4f).affordable(120f, 24f))
        assertEquals(0f, MotionCost(search = 20f, picture = 10f).affordable(120f, 24f))
    }

    @Test
    fun `picking a version it is not made for stops it`() {
        val motion = ExoMotion(120f, 240, screen) { false }
        assertTrue(motion.onVideoSelected(listOf(film)))
        assertFalse(motion.onVideoSelected(listOf(film)))
        assertTrue(motion.onVideoSelected(listOf(film.copy(hdr = true))))
        assertTrue(motion.effects().isEmpty())
    }

    @Test
    fun `only films this is made for get it`() {
        fun asked(video: UpscaleVideo, rate: Float = 120f, rest: Boolean = false) = ExoMotion(rate, 240, screen) { rest }.onVideoSelected(listOf(video))
        assertTrue(asked(film))
        assertFalse(asked(film.copy(hdr = true)))
        assertTrue(asked(film.copy(hdr = true, keepsHdr = true)))
        assertFalse(asked(film.copy(frameRate = 60f), rate = 60f))
        assertFalse(asked(film, rest = true))
    }

    @Test
    fun `the player is built anew for a version in HDR, and for one without`() {
        val motion = ExoMotion(120f, 240, screen) { false }
        val hdr = film.copy(hdr = true, keepsHdr = true)
        assertTrue(motion.onVideoSelected(listOf(film)))
        assertEquals(false, motion.request?.hdr)
        assertTrue(motion.onVideoSelected(listOf(hdr)))
        assertEquals(true, motion.request?.hdr)
        assertFalse(motion.onVideoSelected(listOf(hdr)))
        assertTrue(motion.onVideoSelected(listOf(film)))
        assertEquals(false, motion.request?.hdr)
    }

    @Test
    fun `shaders that do not know HDR are not used for it`() {
        val shaders = MotionShaders.parse(File("src/androidMain/assets/upscale/motion.glsl").readText())
        val hdr = shaders.forHdr()
        assertTrue(hdr != null && hdr.all.all { it.startsWith("#version 300 es\n#define HDR\n") })
        assertFalse(shaders.all.any { "#define HDR" in it })
        val old = File("src/androidMain/assets/upscale/motion.glsl").readText().replace("#ifdef HDR", "#ifdef OLD")
        assertNull(MotionShaders.parse(old).forHdr())
    }

    @Test
    fun `the upscaler counts the pictures filled in`() {
        val motion = ExoMotion(120f, 240, screen) { false }
        assertEquals(24f, motion.filled(film).frameRate)
        motion.onVideoSelected(listOf(film))
        assertEquals(120f, motion.filled(film).frameRate)
        val slower = ExoMotion(120f, 60, screen) { false }
        slower.onVideoSelected(listOf(film))
        assertEquals(60f, slower.filled(film).frameRate)
    }

    @Test
    fun `pictures are counted for a file that does not say how many it has`() {
        val motion = ExoMotion(120f, 240, screen) { false }
        val silent = film.copy(frameRate = 0f)
        assertTrue(motion.onVideoSelected(listOf(silent)))
        assertEquals(silent.copy(frameRate = 120f, filledIn = true), motion.filled(silent))
    }

    @Test
    fun `it stops for good when the device needs rest`() {
        var hot = false
        val motion = ExoMotion(120f, 240, screen) { hot }
        motion.onVideoSelected(listOf(film))
        assertEquals(2, motion.effects().size)
        assertFalse(motion.stopIfRestNeeded())
        hot = true
        assertTrue(motion.stopIfRestNeeded())
        hot = false
        assertFalse(motion.onVideoSelected(listOf(film)))
        assertTrue(motion.effects().isEmpty())
    }

    @Test
    fun `a film in 4K is made as small as the screen, and left alone on one that shows all of it`() {
        assertEquals(1920 to 1080, motionSize(1920, 1080, 1600, 720))
        assertEquals(2440 to 1373, motionSize(3840, 2160, screen.long, screen.short))
        assertEquals(1373 to 2440, motionSize(2160, 3840, screen.long, screen.short))
        assertNull(motionSize(3840, 2160, 3840, 2160))
        val large = film.copy(width = 3840, height = 2160)
        assertTrue(ExoMotion(120f, 240, screen) { false }.onVideoSelected(listOf(large)))
        assertFalse(ExoMotion(120f, 240, MotionScreen(3840, 2160)) { false }.onVideoSelected(listOf(large)))
    }

    @Test
    fun `the viewer can read why a film is left as it is`() {
        fun state(video: UpscaleVideo, rest: Boolean = false) =
            ExoMotion(60f, 60, MotionScreen(3840, 2160)) { rest }.also { it.onVideoSelected(listOf(video)) }.state
        assertNull(state(film))
        assertEquals(MotionState.Hdr, state(film.copy(hdr = true)))
        assertEquals(MotionState.TooLarge, state(film.copy(width = 3840, height = 2160)))
        assertEquals(MotionState.Enough, state(film.copy(frameRate = 60f)))
        assertEquals(MotionState.Resting, state(film, rest = true))
    }

    @Test
    fun `the file of the AI model holds every layer`() {
        assertEquals(MotionModel.SIZE, MotionLayer.fileNumbers * 2)
        assertEquals(listOf(0f, 1f, -2f, 0.5f, 65504f, 1 / 16777216f), listOf(0, 0x3c00, 0xc000, 0x3800, 0x7bff, 1).map(::wholeNumber))
    }

    @Test
    fun `only the whole model is kept`() {
        val folder = createTempDirectory().toFile()
        val to = File(folder, "motion/model.bin")
        val model = ByteArray(200_000) { it.toByte() }
        val sum = MessageDigest.getInstance("SHA-256").digest(model).joinToString("") { "%02x".format(it) }
        for (wrong in listOf(model.copyOf(1000), model + 1, model.copyOf().also { it[7] = 0 })) {
            assertFailsWith<IOException> { keepMotionModel(wrong.inputStream(), to, model.size, sum) {} }
            assertTrue(to.parentFile!!.list()!!.isEmpty())
        }
        val told = mutableListOf<Int>()
        keepMotionModel(model.inputStream(), to, model.size, sum, told::add)
        assertTrue(model.contentEquals(to.readBytes()))
        assertEquals(100, told.last())
        folder.deleteRecursively()
    }
}
