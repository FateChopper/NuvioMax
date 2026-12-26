package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SmartStreamRankingTest {
    private val screen = SmartScreenInfo(
        longSidePx = 2184,
        shortSidePx = 1968,
        hdrFormats = setOf(SmartHdr.HDR10),
        hevcHardware = true,
        av1Hardware = true,
        decodes4k = true,
        externalDisplay = false,
        memoryMb = 12_000,
    )
    private val fold = SmartDeviceProfile(screen = screen, onWifi = true)

    private fun stream(name: String, addon: String = "a", source: String? = null) =
        StreamItem(name = name, url = "https://x/${name.hashCode()}", addonName = addon, addonId = addon, sourceName = source)

    private fun state(vararg streams: StreamItem) = StreamsUiState(
        groups = streams.groupBy { it.addonId }.map { (id, list) -> AddonStreamGroup(addonName = id, addonId = id, streams = list) },
    )

    private fun compute(
        state: StreamsUiState,
        settings: SmartStreamSettings = SmartStreamSettings(),
        query: String = "",
        pinned: List<String> = emptyList(),
        device: SmartDeviceProfile = fold,
    ) = SmartStreamRanking.compute(state, settings, query, pinned, StreamTitleFacts(), device, debridEnabled = false)

    private val cam = stream("Film 2160p HDCAM x264 20 GB")
    private val fullHd = stream("Film 1080p WEB-DL H264 6 GB")
    private val fourK = stream("Film 2160p WEB-DL HEVC HDR10 18 GB", addon = "b")
    private val small = stream("Film 720p WEBRip x264 1.2 GB", addon = "b")

    @Test
    fun `the default leaves the addons' own order alone`() {
        val state = state(cam, fullHd, fourK, small)
        val result = compute(state)
        assertNull(result.sortedStreams)
        assertEquals(state.groups, result.groups)
        assertEquals(4, result.shownCount)
    }

    @Test
    fun `the best stream is never a cinema recording while there is a real one`() {
        assertEquals(fourK, compute(state(cam, fullHd, fourK, small)).best?.stream)
        assertEquals(fullHd, compute(state(cam, fullHd)).best?.stream)
    }

    @Test
    fun `a phone with little memory gets 1080p rather than 4K`() {
        val weak = SmartDeviceProfile(screen = screen.copy(memoryMb = 3_000, decodes4k = false), onWifi = true)
        assertEquals(fullHd, compute(state(fullHd, fourK), device = weak).best?.stream)
    }

    @Test
    fun `mobile data prefers the light stream unless told otherwise`() {
        val mobile = SmartDeviceProfile(screen = screen, onWifi = false)
        val light = stream("Film 1080p WEB-DL HEVC 3 GB")
        val heavy = stream("Film 2160p BluRay REMUX HEVC 60 GB")
        assertEquals(light, compute(state(light, heavy), device = mobile).best?.stream)
    }

    @Test
    fun `a screen without HDR gets the film without it, but not a worse film`() {
        val plain = SmartDeviceProfile(screen = screen.copy(hdrFormats = emptySet()), onWifi = true)
        val vision = stream("Film 2160p WEB-DL HEVC DV 18 GB")
        val hdr = stream("Film 2160p WEB-DL HEVC HDR10 18 GB")
        val ordinary = stream("Film 2160p WEB-DL HEVC 18 GB")
        assertEquals(ordinary, compute(state(vision, hdr, ordinary), device = plain).best?.stream)
        assertEquals(hdr, compute(state(vision, hdr), device = plain).best?.stream)
        assertEquals(hdr, compute(state(hdr, small), device = plain).best?.stream)
    }

    @Test
    fun `one stream alone gets no best button`() = assertNull(compute(state(fullHd)).best)

    @Test
    fun `sorting by size puts unknown sizes last`() {
        val unknown = stream("Film 1080p")
        val streams = state(unknown, fullHd, fourK, small)
        assertEquals(listOf(small, fullHd, fourK, unknown), compute(streams, SmartStreamSettings(SmartSortMode.SMALLEST_FILE)).sortedStreams)
        assertEquals(listOf(fourK, fullHd, small, unknown), compute(streams, SmartStreamSettings(SmartSortMode.LARGEST_FILE)).sortedStreams)
    }

    @Test
    fun `filters combine and an empty list says why`() {
        val streams = state(cam, fullHd, fourK, small)
        val only4k = SmartStreamSettings(filters = SmartStreamFilters(resolutions = setOf(SmartResolution.UHD4K), hideLowQuality = true))
        assertEquals(listOf(fourK), compute(streams, only4k).groups.flatMap { it.streams })
        val nothing = compute(streams, SmartStreamSettings(filters = SmartStreamFilters(maxSizeGb = 1)))
        assertTrue(nothing.emptyBecauseOfFilters)
        assertEquals(4, nothing.totalCount)
        assertFalse(compute(state()).emptyBecauseOfFilters)
    }

    @Test
    fun `every word of a search has to match`() {
        val streams = state(cam, fullHd, fourK, small)
        assertEquals(listOf(fourK), compute(streams, query = "2160p hevc").groups.flatMap { it.streams })
        assertEquals(4, compute(streams, query = "  ").shownCount)
    }

    @Test
    fun `pinned sources come first in the order they were pinned`() {
        val one = stream("One", addon = "a", source = "Alpha")
        val two = stream("Two", addon = "a", source = "Beta")
        val three = stream("Three", addon = "b")
        val groups = compute(state(one, two, three), pinned = listOf("b", "a|Beta")).groups
        assertEquals(listOf(listOf(three), listOf(two), listOf(one)), groups.map { it.streams })
        assertEquals("Beta", groups[1].addonName)
    }

    @Test
    fun `a pin that has nothing here changes nothing`() {
        val groups = state(fullHd, fourK).groups
        assertEquals(groups, PinnedStreamSources.arrange(groups, listOf("gone")))
    }

    @Test
    fun `the preferred language beats a sharper foreign copy`() {
        val greek = SmartStreamLanguages(codes = setOf("el"), multiAudio = false)
        val french = SmartStreamLanguages(codes = setOf("fr"), multiAudio = false)
        assertTrue(SmartStreamRanking.languageScore(greek, listOf("el", "en")) > SmartStreamRanking.languageScore(french, listOf("el", "en")))
        assertEquals(0.0, SmartStreamRanking.languageScore(french, emptyList()))
    }

    @Test
    fun `auto-play order puts the best first and cinema recordings last`() {
        val ordered = SmartStreamRanking.bestFirst(listOf(cam, small, fullHd, fourK), SmartStreamSettings(), StreamTitleFacts(), fold)
        assertEquals(fourK, ordered.first())
        assertEquals(cam, ordered.last())
        assertEquals(4, ordered.size)
    }

    @Test
    fun `auto-play leaves the add-ons' order alone unless asked`() {
        val streams = listOf(small, fourK)
        assertEquals(streams, SmartAutoPlay.arrange(streams, StreamAutoPlayMode.REGEX_MATCH, isEpisode = false))
        assertFalse(SmartStreamSettings().autoPlayBest)
    }
}
