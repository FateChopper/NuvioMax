package com.nuvio.app.features.player.translation

import com.nuvio.app.core.rust.BrokenRustEngine
import com.nuvio.app.core.rust.RustEngine
import com.nuvio.app.core.rust.rustEngine
import com.nuvio.app.features.autosync.AutoSyncDetails
import com.nuvio.app.features.autosync.AutoSyncPlayerController
import com.nuvio.app.features.autosync.AutoSyncSegment
import com.nuvio.app.features.autosync.AutoSyncSubtitleCandidate
import com.nuvio.app.features.autosync.AutoSyncVia
import com.nuvio.app.features.player.setAutoSyncSubtitleCandidates
import com.nuvio.app.features.player.reportingSeeksTo
import com.nuvio.app.features.player.asA
import com.nuvio.app.features.player.TranslatingPlayerController
import com.nuvio.app.features.player.AbruptEndGuard
import com.nuvio.app.features.player.PlayerEngineController
import com.nuvio.app.features.player.SubtitleSyncCue
import com.nuvio.app.features.player.SubtitleTranslation
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class TranslatingControllerTest {
    private val before = rustEngine
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val inner = mockk<PlayerEngineController>(relaxed = true)
    private val autoSync = mockk<AutoSyncPlayerController>(relaxed = true)
    private val screen = Screen()
    private var betterFiles: String? = null
    private var betterLoads = true
    private val greek = SubtitleTranslation.subtitle("el").url

    private inner class Screen : TranslationScreen {
        val opened = mutableListOf<TranslationSource>()
        var unreadable = emptySet<String>()
        var shown: Map<String, String> = emptyMap()
        var closed = 0
        var starts = listOf(0L, 1_000L)
        private val cues by lazy { listOf("One.", "Two.").zip(starts) { it, start -> SubtitleSyncCue(start, start + 900, it) } }
        override val positionMs = 0L
        override var tracks: List<TranslationSource.Track> = emptyList()
        override val isGrowing = false
        override suspend fun open(source: TranslationSource): Boolean {
            opened += source
            return source.name !in unreadable
        }
        override suspend fun lines() = TranslationLines(cues, cues)
        override suspend fun show(translations: Translations, isNew: Boolean) {
            shown = translations.entries.associate { (it.key as SubtitleSyncCue).text to it.value }
        }
        override fun close() {
            closed++
        }
    }

    private val controller by lazy {
        TranslatingController(RuntimeEnvironment.getApplication(), scope, inner, autoSync, screen)
    }

    @BeforeTest
    fun setUp() {
        rustEngine = object : RustEngine by BrokenRustEngine {
            override fun translationLanguage(name: String, text: String) = name.takeIf { it in setOf("en", "el", "fr") }

            // One that takes no download.
            override fun translationFiles(from: String, to: String, better: Boolean) =
                if (better) betterFiles else if (from == to) "" else "https://example.com/model ${"0".repeat(64)} 0"
            override fun loadTranslation(from: String, to: String, folder: String, better: Boolean) = !better || betterLoads
            override fun translate(
        startsMs: LongArray, endsMs: LongArray, texts: Array<String>, threads: Int, better: Boolean,
    ) =
                Array(texts.size) { if (better) "good ${texts[it]}" else "el ${texts[it]}" }
        }
    }

    @AfterTest
    fun tearDown() {
        scope.cancel()
        rustEngine = before
        SubtitleTranslation.publish(null)
    }

    private fun wait(until: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000
        while (!until()) {
            check(System.nanoTime() < end) { "waited in vain" }
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
            Thread.sleep(5)
        }
    }

    private fun file(name: String, language: String) = AutoSyncSubtitleCandidate("https://example.com/$name.srt", language, name)

    @Test
    fun `the player finds the translations of a controller that reports its seeks`() {
        val wrapped: PlayerEngineController = controller.reportingSeeksTo(AbruptEndGuard())
        wrapped.setAutoSyncSubtitleCandidates(listOf(file("a", "en")))
        assertTrue(wrapped.asA<TranslatingPlayerController>()!!.canTranslateTo("el"))
        assertNull(inner.reportingSeeksTo(AbruptEndGuard()).asA<TranslatingPlayerController>())
    }

    @Test
    fun `the film's own English comes first, then an English file, then other languages`() {
        screen.tracks = listOf(
            TranslationSource.Track("fr", "French"),
            TranslationSource.Track("en", "English SDH"),
            TranslationSource.Track("en", "English"),
            TranslationSource.Track("en", "English forced"),
            TranslationSource.Track("el", "Greek"),
        )
        controller.setAutoSyncSubtitleCandidates(listOf(file("a", "fr"), file("b", "en")))
        screen.unreadable = setOf("English", "English SDH", "b", "French")
        controller.setSubtitleUri(greek)
        wait { screen.shown.size == 2 }
        assertEquals(listOf("English", "English SDH", "b", "French", "a"), screen.opened.map { it.name })
        assertEquals(mapOf("One." to "el One.", "Two." to "el Two."), screen.shown)
        assertEquals(SubtitleTranslation.Status.Working, SubtitleTranslation.status.value)
    }

    @Test
    fun `a better model takes over for the lines that are still to come`() {
        // The first is being read already.
        screen.starts = listOf(0L, 10_000L)
        betterFiles = "https://example.com/large ${"1".repeat(64)} 0"
        controller.setAutoSyncSubtitleCandidates(listOf(file("a", "en")))
        controller.setSubtitleUri(greek)
        wait { screen.shown["Two."] == "good Two." }
        assertEquals("el One.", screen.shown["One."])
    }

    @Test
    fun `a better model that can't be read leaves the small one`() {
        screen.starts = listOf(0L, 10_000L)
        betterFiles = "https://example.com/large ${"1".repeat(64)} 0"
        betterLoads = false
        controller.setAutoSyncSubtitleCandidates(listOf(file("a", "en")))
        controller.setSubtitleUri(greek)
        wait { screen.shown.size == 2 }
        repeat(20) { shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300)); Thread.sleep(5) }
        assertEquals("el Two.", screen.shown["Two."])
        assertEquals(SubtitleTranslation.Status.Working, SubtitleTranslation.status.value)
    }

    @Test
    fun `another choice ends the translation`() {
        controller.setAutoSyncSubtitleCandidates(listOf(file("a", "en")))
        controller.setSubtitleUri(greek)
        wait { screen.shown.isNotEmpty() }
        controller.setSubtitleUriWithAutoSync(greek)
        assertEquals(1, screen.opened.size)
        val closed = screen.closed
        controller.selectSubtitleTrack(3)
        assertTrue(screen.closed > closed)
        assertNull(SubtitleTranslation.status.value)
        verify { inner.selectSubtitleTrack(3) }
        controller.setSubtitleUriWithSelectedAutoSync("https://example.com/b.srt")
        verify { autoSync.setSubtitleUriWithSelectedAutoSync("https://example.com/b.srt") }
        verify(exactly = 0) { inner.setSubtitleUri(greek) }
    }

    @Test
    fun `what AutoSync says about the source is said about the translation`() {
        val listener = slot<(String, Int) -> Unit>()
        every { autoSync.setAutoSyncAppliedListener(capture(listener)) } returns Unit
        val applied = mutableListOf<String>()
        controller.setAutoSyncAppliedListener { url, _ -> applied += url }
        controller.setAutoSyncSubtitleCandidates(listOf(file("a", "en")))
        listener.captured("https://example.com/a.srt", 0)
        controller.setSubtitleUri(greek)
        wait { screen.shown.isNotEmpty() }
        listener.captured("https://example.com/a.srt", 0)
        assertEquals(listOf("https://example.com/a.srt", greek), applied)
    }

    @Test
    fun `without anything to translate it says so`() {
        controller.setAutoSyncSubtitleCandidates(listOf(file("a", "el"), file("b", "xx")))
        screen.unreadable = setOf("b")
        assertTrue(controller.canTranslateTo("el"))
        assertFalse(controller.canTranslateTo("el", withoutAsking = true))
        controller.setSubtitleUri(greek)
        wait { SubtitleTranslation.status.value == SubtitleTranslation.Status.NoSource }
        controller.setAutoSyncSubtitleCandidates(emptyList())
        assertFalse(controller.canTranslateTo("el"))
    }

    @Test
    fun `mpv's file has the times that AutoSync found`() {
        val timing = AutoSyncDetails(
            url = "", via = AutoSyncVia.AUDIO,
            segments = listOf(AutoSyncSegment(0, 1.0, 1_500.0), AutoSyncSegment(3_600_000, 1.0, -500.0)),
        )
        val cues = listOf(SubtitleSyncCue(1_000, 2_000, "Ένα\n\nδύο"), SubtitleSyncCue(3_700_000, 3_701_234, "Τρία"))
        assertEquals(
            "1\n00:00:02,500 --> 00:00:03,500\nΈνα\nδύο\n\n2\n01:01:39,500 --> 01:01:40,734\nΤρία\n\n",
            cues.toSrt(timing),
        )
        assertTrue(cues.toSrt(null).startsWith("1\n00:00:01,000 --> 00:00:02,000\n"))
    }
}
