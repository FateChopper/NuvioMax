package com.nuvio.app.features.player.upscale

import com.nuvio.app.features.player.models.AppModels
import kotlin.test.Test
import kotlin.test.assertEquals

class MpvUpscalerTest {
    private val device = UpscaleDevice(AppModels.upscaling.all.associateWith { if (it.id.startsWith("ArtCnn")) 6f else 1f }, Long.MAX_VALUE, AppModels.upscaling, fsr = 0.5f)
    private var nowMs = 0L
    private var hot = false

    private class FakeMpv(vararg properties: Pair<String, String>) : MpvProperties {
        val values = mutableMapOf(*properties)
        val writes = mutableListOf<Pair<String, String>>()
        override fun get(name: String) = values[name]
        override fun set(name: String, value: String) {
            values[name] = value
            writes += name to value
        }
    }

    private fun mpv() = FakeMpv(
        "video-params/w" to "1280", "video-params/h" to "720", "video-params/gamma" to "bt.1886",
        "container-fps" to "23.976", "osd-width" to "2160", "osd-height" to "1856",
        "hwdec-current" to "mediacodec", "frame-drop-count" to "0",
    )

    private fun upscaler(mode: UpscaleMode = UpscaleMode.Auto) = MpvUpscaler(
        UpscaleRequest(mode, anime = true, 0, 0, device), hardwareDecodingEnabled = true, { plan -> plan.models.map { "/models/${it.id}" } + listOfNotNull(plan.fsr?.let { "/fsr" }) }, { hot }, { nowMs },
    )

    @Test
    fun `turns on once, with frames mpv can read`() {
        val mpv = mpv()
        val upscaler = upscaler()
        repeat(3) { upscaler.update(mpv) }
        assertEquals(listOf("hwdec" to "mediacodec-copy", "glsl-shaders" to "/models/ArtCnn"), mpv.writes)
    }

    @Test
    fun `the maximum gives mpv every shader in order, and only once`() {
        val mpv = mpv()
        val upscaler = upscaler(UpscaleMode.Maximum)
        upscaler.update(mpv)
        mpv.values["osd-width"] = "2150"
        upscaler.update(mpv)
        assertEquals(listOf("hwdec" to "mediacodec-copy", "glsl-shaders" to "/models/ArtCnnSharp:/fsr"), mpv.writes)
    }

    @Test
    fun `turns off in a small window and on again when unfolded`() {
        val mpv = mpv()
        val upscaler = upscaler()
        upscaler.update(mpv)
        mpv.values["osd-width"] = "600"
        upscaler.update(mpv)
        assertEquals("", mpv.values["glsl-shaders"])
        assertEquals("auto", mpv.values["hwdec"])
        mpv.values["osd-width"] = "2160"
        upscaler.update(mpv)
        assertEquals("/models/ArtCnn", mpv.values["glsl-shaders"])
    }

    @Test
    fun `upscales HDR, and leaves files that are still opening alone`() {
        val hdr = mpv().apply { values["video-params/gamma"] = "pq" }
        upscaler().update(hdr)
        assertEquals("/models/ArtCnn", hdr.values["glsl-shaders"])
        val opening = FakeMpv("osd-width" to "2160", "osd-height" to "1856")
        upscaler().update(opening)
        assertEquals(emptyList(), opening.writes)
    }

    @Test
    fun `stops when the phone gets hot and stays off for the rest of the video`() {
        val mpv = mpv()
        val upscaler = upscaler()
        upscaler.update(mpv)
        hot = true
        upscaler.update(mpv)
        hot = false
        upscaler.update(mpv)
        assertEquals("", mpv.values["glsl-shaders"])
        assertEquals(UpscaleChoice.Resting, upscaler.choice)
    }

    @Test
    fun `repeated dropped frames bring a lighter model`() {
        val mpv = mpv()
        val upscaler = upscaler()
        upscaler.update(mpv)
        listOf(20, 40).forEach { dropped ->
            nowMs += 10_000
            mpv.values["frame-drop-count"] = "$dropped"
            upscaler.update(mpv)
        }
        assertEquals("/models/Anime4kMedium", mpv.values["glsl-shaders"])
    }
}
