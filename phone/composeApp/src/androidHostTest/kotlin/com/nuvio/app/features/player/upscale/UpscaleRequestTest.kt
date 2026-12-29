package com.nuvio.app.features.player.upscale

import com.nuvio.app.features.player.models.AppModels
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UpscaleRequestTest {
    private val flagship = UpscaleDevice(
        mapOf(
            AppModels.named("ArtCnn") to 6f,
            AppModels.named("ArtCnnSharp") to 6f,
            AppModels.named("FsrcnnxHigh") to 8f,
            AppModels.named("Fsrcnnx") to 4f,
            AppModels.named("Anime4kMedium") to 2.5f,
            AppModels.named("Anime4kSmall") to 1f,
        ),
        memoryBytes = 400L * 1024 * 1024,
        AppModels.upscaling,
        fsr = 0.5f,
    )
    private val budgetPhone = flagship.copy(speeds = flagship.speeds.mapValues { it.value * 10 })
    private val hd = UpscaleVideo(1280, 720, 24f, hdr = false)

    private fun request(device: UpscaleDevice = flagship, mode: UpscaleMode = UpscaleMode.Auto, anime: Boolean = false) =
        UpscaleRequest(mode, anime, outputWidth = 2160, outputHeight = 1856, device)

    private fun use(vararg ids: String, fsr: UpscaleFsr? = null) = UpscaleChoice.Use(UpscalePlan(ids.map(AppModels::named), fsr))

    @Test
    fun `the maximum adds a second model when there is room for it, and FSR`() {
        val sd = UpscaleVideo(640, 360, 24f, hdr = false)
        assertEquals(use("FsrcnnxHigh", "Fsrcnnx", fsr = UpscaleFsr(2160, 1215, 100)), request(mode = UpscaleMode.Maximum).choose(sd))
        assertEquals(use("ArtCnnSharp", "Anime4kMedium", fsr = UpscaleFsr(2160, 1215, 40)), request(mode = UpscaleMode.Maximum, anime = true).choose(sd))
        // Twice the size leaves a second one nothing to do.
        assertEquals(use("ArtCnnSharp", fsr = UpscaleFsr(2160, 1215, 40)), request(mode = UpscaleMode.Maximum).choose(hd))
        assertEquals(use("ArtCnn32Sharp", fsr = UpscaleFsr(2160, 1215, 40)), request(everything, UpscaleMode.Maximum).choose(hd))
        assertEquals(use("Anime4kSmall", fsr = UpscaleFsr(2160, 1215, 100)), request(budgetPhone, UpscaleMode.Maximum).choose(hd))
    }

    @Test
    fun `at the maximum FSR alone sharpens video that is nearly large enough`() {
        val fullHd = UpscaleVideo(1920, 1080, 24f, hdr = false)
        assertEquals(use(fsr = UpscaleFsr(2160, 1215, 100)), request(mode = UpscaleMode.Maximum).choose(fullHd))
        val exact = request(mode = UpscaleMode.Maximum).copy(outputWidth = 1920, outputHeight = 1080)
        assertEquals(UpscaleChoice.SharpEnough, exact.choose(fullHd))
    }

    @Test
    fun `beside smooth motion the maximum leaves the GPU room for both`() {
        val alone = request(mode = UpscaleMode.Maximum).copy(device = flagship.copy(speeds = flagship.speeds.mapValues { 20f }, fsr = 1f))
        // 18 ms and FSR fit into three quarters of a frame's 42 ms, but not into two fifths.
        assertEquals(1, (alone.choose(hd) as UpscaleChoice.Use).plan.models.size)
        assertEquals(0, (alone.copy(sharesGpu = true).choose(hd) as UpscaleChoice.Use).plan.models.size)
    }

    @Test
    fun `without FSR the maximum still upscales`() {
        assertEquals(use("ArtCnnSharp"), request(flagship.copy(fsr = null), UpscaleMode.Maximum).choose(hd))
    }

    @Test
    fun `after dropped frames comes something clearly lighter`() {
        val first = request(mode = UpscaleMode.Maximum)
        val slow = (first.choose(hd) as UpscaleChoice.Use).plan
        assertEquals(use("Anime4kSmall", fsr = UpscaleFsr(2160, 1215, 100)), first.copy(tooSlow = setOf(slow)).choose(hd))
    }

    @Test
    fun `film and anime get their own models`() {
        assertEquals(use("FsrcnnxHigh"), request().choose(hd))
        assertEquals(use("ArtCnn"), request(anime = true).choose(hd))
    }

    @Test
    fun `slower devices and battery saver get lighter models`() {
        assertEquals(use("Anime4kSmall"), request(budgetPhone).choose(hd))
        assertEquals(use("Fsrcnnx"), request(mode = UpscaleMode.Saver).choose(hd))
        assertEquals(UpscaleChoice.TooSlow, request(budgetPhone, UpscaleMode.Saver).choose(hd))
    }

    @Test
    fun `smoother video leaves less time per frame`() {
        assertEquals(use("Fsrcnnx"), request().choose(hd.copy(frameRate = 60f)))
    }

    @Test
    fun `video close to the screen's size is left alone`() {
        val fullHd = UpscaleVideo(1920, 1080, 24f, hdr = false)
        assertEquals(UpscaleChoice.SharpEnough, request().choose(fullHd))
        val tv = request().copy(outputWidth = 3840, outputHeight = 2160)
        assertEquals(use("Fsrcnnx"), tv.choose(fullHd))
    }

    @Test
    fun `HDR is upscaled where it stays HDR, and sharpened less`() {
        assertEquals(UpscaleChoice.Hdr, request().choose(hd.copy(hdr = true)))
        val hdr = hd.copy(hdr = true, keepsHdr = true)
        assertEquals(request().choose(hd), request().choose(hdr))
        val most = request(everything, UpscaleMode.Maximum).choose(hdr) as UpscaleChoice.Use
        assertEquals(40, most.plan.fsr?.sharpen)
    }

    @Test
    fun `models that need too much memory or dropped frames are skipped`() {
        val smallMemory = flagship.copy(memoryBytes = 80L * 1024 * 1024)
        assertEquals(use("Anime4kSmall"), request(smallMemory).choose(hd))
        val afterDrops = request().copy(tooSlow = setOf(UpscalePlan(listOf(AppModels.named("FsrcnnxHigh")))))
        assertEquals(use("Fsrcnnx"), afterDrops.choose(hd))
    }

    @Test
    fun `a device that runs no model reports that`() {
        assertEquals(UpscaleChoice.TooSlow, request(UpscaleDevice(emptyMap(), Long.MAX_VALUE, AppModels.upscaling)).choose(hd))
    }

    @Test
    fun `one hiccup is forgiven and repeated drops are not`() {
        val watch = DroppedFrameWatch()
        assertFalse(watch.onDropped(40, nowMs = 0))
        assertFalse(watch.onDropped(40, nowMs = 1_000))
        assertFalse(watch.onDropped(5, nowMs = 10_000))
        assertTrue(watch.onDropped(12, nowMs = 20_000))
        assertFalse(watch.onDropped(12, nowMs = 30_000))
    }

    @Test
    fun `measured speeds survive a restart but not an Android update`() {
        val speeds = mapOf("a" to 6.5f, "b" to DOES_NOT_RUN)
        val saved = encodeSpeeds(speeds, "1 build-a")
        assertEquals(speeds, decodeSpeeds(saved, "1 build-a"))
        assertEquals(null, decodeSpeeds(saved, "1 build-b"))
        assertEquals(emptyMap(), decodeSpeeds(encodeSpeeds(emptyMap(), "k"), "k"))
    }

    @Test
    fun `a chosen model runs whatever it takes`() {
        val hd = UpscaleVideo(1280, 720, 24f, hdr = false)
        val chosen = listOf(AppModels.named("ArtCnn32"))
        listOf(1f, 500f).forEach { ms ->
            val device = flagship.copy(speeds = AppModels.upscaling.all.associateWith { ms }, memoryBytes = Long.MAX_VALUE)
            UpscaleMode.entries.filter { it != UpscaleMode.Off }.forEach { mode ->
                val choice = request(device, mode).copy(always = "ArtCnn32").choose(hd) as UpscaleChoice.Use
                assertEquals(chosen, choice.plan.models, "$mode at $ms ms")
            }
        }
        val slow = request(flagship.copy(speeds = AppModels.upscaling.all.associateWith { 500f }), UpscaleMode.Maximum).copy(always = "ArtCnn32")
        val first = slow.choose(hd) as UpscaleChoice.Use
        assertEquals(first, slow.copy(tooSlow = setOf(first.plan)).choose(hd), "dropped frames don't change it")
    }

    @Test
    fun `a chosen model also runs on a video that nearly fits, but not on HDR or at the screen's own size`() {
        val request = request(mode = UpscaleMode.Best).copy(always = "ArtCnn32", outputWidth = 2440, outputHeight = 2268, device = everything)
        val fullHd = UpscaleVideo(1920, 1080, 24f, hdr = false)
        assertEquals(listOf(AppModels.named("ArtCnn32")), (request.choose(fullHd) as UpscaleChoice.Use).plan.models)
        assertEquals(UpscaleChoice.SharpEnough, request.copy(always = "").choose(fullHd))
        assertEquals(UpscaleChoice.Hdr, request.choose(fullHd.copy(hdr = true)))
        assertEquals(UpscaleChoice.SharpEnough, request.copy(outputWidth = 1920, outputHeight = 1080).choose(fullHd))
    }

    @Test
    fun `without the memory, or a GPU that runs it, a chosen model gives way to the automatic one`() {
        val hd = UpscaleVideo(1280, 720, 24f, hdr = false)
        val automatic = request(everything, UpscaleMode.Best)
        val chosen = automatic.copy(always = "ArtCnn32")
        assertEquals(automatic.choose(hd), chosen.copy(device = everything.copy(speeds = everything.speeds - AppModels.named("ArtCnn32"))).choose(hd))
        val small = everything.copy(memoryBytes = 1280L * 720 * 110)
        assertEquals(automatic.copy(device = small).choose(hd), chosen.copy(device = small).choose(hd))
        assertEquals(automatic.choose(hd), automatic.copy(always = "Gone").choose(hd))
    }

    private val everything = UpscaleDevice(AppModels.upscaling.all.associateWith { 1f }, Long.MAX_VALUE, AppModels.upscaling, fsr = 1f)
}
