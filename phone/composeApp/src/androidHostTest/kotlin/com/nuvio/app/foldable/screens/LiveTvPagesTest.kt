package com.nuvio.app.foldable.screens

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.performScrollToNode
import com.nuvio.app.AppEnvironment
import com.nuvio.app.foldable.glass.FoldPageGlass
import com.nuvio.app.foldable.glass.foldScreenBackground
import android.app.Application
import android.os.LocaleList
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasText as withText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvPlace
import com.nuvio.app.features.livetv.LiveTvRepository
import com.nuvio.app.features.livetv.LiveTvScreen
import com.nuvio.app.features.themestore.SkinRepository
import com.nuvio.app.features.themestore.Skins
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The pages of Live TV with enough channels for each part of them, all made up. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [32], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveTvPagesTest(private val device: FoldDevice) {
    @get:Rule
    val publisher = WindowLayoutInfoPublisherRule()

    @get:Rule
    val compose = createEmptyComposeRule()

    private val liveTv = FixtureLiveTv(many = true)
    private val locale = Locale.getDefault()
    private val watched = mutableListOf<LiveTvChannel>()
    private var walls = 0

    @Before
    fun start() {
        liveTv.start()
        LiveTvPlace.forget()
        LiveTvPlace.choose("GB")
        liveTv.addPlaylist()
    }

    @After
    fun stop() {
        SkinRepository.apply(Skins.decode(null))
        LiveTvPlace.forget()
        liveTv.stop()
        Locale.setDefault(locale)
        LocaleList.setDefault(LocaleList(locale))
    }

    private fun onPage(skin: String? = null, language: String = "en", block: FoldWindow.() -> Unit) = FoldWindow(compose, publisher, device).use {
        val chosen = Locale.forLanguageTag(language)
        RuntimeEnvironment.setQualifiers("+$language")
        Locale.setDefault(chosen)
        LocaleList.setDefault(LocaleList(chosen))
        SkinRepository.apply(Skins.decode(skin))
        it.show { AppEnvironment { FoldPageGlass {
            CompositionLocalProvider(LocalLayoutDirection provides if (language == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr) {
                Box(Modifier.fillMaxSize().foldScreenBackground(MaterialTheme.colorScheme.background)) {
                    LiveTvScreen(onChannelClick = { watched += it }, onPlaylistsClick = {}, onWallClick = { walls++ }, Modifier.fillMaxSize())
                }
            }
        } } }
        // The channels are gone through on another thread.
        val deadline = System.currentTimeMillis() + 10_000
        do {
            it.advance(200)
            Thread.sleep(20)
        } while (compose.onAllNodes(hasText("54") or hasText("56")).fetchSemanticsNodes().isEmpty() && System.currentTimeMillis() < deadline)
        it.advance(600)
        it.block()
    }

    private fun FoldWindow.typed(text: String) {
        compose.onAllNodes(hasSetTextAction())[0].performTextInput(text)
        advance(800)
    }

    /** Scrolls a list to [text] where it isn't in view, as on a phone held sideways. */
    private fun FoldWindow.see(text: String) {
        if (hasText(text)) return
        val lists = compose.onAllNodes(hasScrollToNodeAction())
        // Scrolling waits for the next frame, which a clock that stands still never brings.
        compose.mainClock.autoAdvance = true
        for (index in lists.fetchSemanticsNodes().indices) {
            if (runCatching { lists[index].performScrollToNode(withText(text)) }.isSuccess) break
        }
        compose.mainClock.autoAdvance = false
        advance(300)
        assertTrue(hasText(text), text)
    }

    @Test
    fun start_dark() = onPage {
        listOf("Your channels", "Sports", "Live now: 2", "News", "Movies", "Kids", "Music", "All channels").forEach { see(it) }
        capture("live-page-start")
        see("Sports")
        tapText("Sports")
        advance(1_000)
        assertTrue(hasText("City v Rovers"))
        capture("live-page-sport")
        back()
        advance(600)
        see("All channels")
        tapText("All channels")
        advance(1_000)
        assertTrue(hasText("Every group"))
        capture("live-page-all")
        tapText("Every group")
        advance(1_000)
        capture("live-page-groups")
        typed("films")
        assertTrue(hasText("UK | Films"))
        assertFalse(hasText("UK | News"))
        see("UK | Films")
        tapText("UK | Films")
        advance(1_000)
        assertTrue(hasText("Meridian Films"))
        assertFalse(hasText("Copper Comedy"))
        repeat(3) {
            back()
            advance(600)
        }
        assertTrue(hasText("Name or number") || hasText("Your channels") || hasText("All channels"), "Back goes through the pages")
        assertFalse(hasText("Every group"))
    }

    @Test
    fun light() = onPage(skin = "plaza") {
        capture("live-page-start-plaza")
        tapText("Sports")
        advance(1_000)
        capture("live-page-sport-plaza")
    }

    @Test
    fun glass() = onPage(skin = "liquid-glass") { capture("live-page-start-glass") }

    @Test
    fun german() = onPage(language = "de") { capture("live-page-start-de") }

    @Test
    fun tamil() = onPage(language = "ta") { capture("live-page-start-ta") }

    @Test
    fun arabic() = onPage(language = "ar") { capture("live-page-start-ar") }

    @Test
    fun search() = onPage {
        typed("har")
        listOf("Harbour News", "Old Harbour TV", "101").forEach { assertTrue(hasText(it), it) }
        assertFalse(hasText("Copper Comedy"))
        capture("live-page-search")
        // Another letter goes to the same field.
        typed("bour new")
        assertFalse(hasText("Old Harbour TV"))
    }

    @Test
    fun hold() = onPage {
        compose.onAllNodes(hasContentDescription("Harbour News, Morning Table"))[0].performTouchInput { longClick() }
        advance(1_000)
        assertTrue(hasText("Watch"))
        capture("live-page-hold")
        listOf("Remove from your channels", "Add to side by side", "Later", "The Long Coast", "Remove from your channels").forEach { see(it) }
        tapText("Remove from your channels")
        advance(500)
        assertTrue(hasText("Add to your channels"))
        see("Add to side by side")
        tapText("Add to side by side")
        advance(1_000)
        assertEquals(1, walls)
        assertEquals("Harbour News", LiveTvRepository.channel(LiveTvRepository.state.value.library.wall.single())?.name)
    }

    @Test
    fun menuAndGuide() {
        onPage {
            tap("More")
            advance(600)
            listOf("Everywhere", "Guide", "Side by side", "Playlists", "Reminders", "Country").forEach { assertTrue(hasText(it), it) }
            capture("live-page-menu")
            tapText("Guide")
            advance(1_500)
            assertTrue(hasText("Morning Table"))
            capture("live-page-guide")
        }
        assertTrue(LiveTvPlace.opensGuide, "Live TV opens with the guide again")
    }

    @Test
    fun everywhere() = onPage {
        assertFalse(hasText("Everywhere"))
        LiveTvPlace.showEverywhere(true)
        advance(1_000)
        Thread.sleep(300)
        advance(1_000)
        assertTrue(compose.onAllNodes(hasText("Everywhere", substring = true)).fetchSemanticsNodes().isNotEmpty())
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun devices(): List<Array<Any>> = listOf(FoldDevice.FoldCover, FoldDevice.FoldInnerFlat, FoldDevice.FoldInnerBook, FoldDevice.FoldInnerTabletop, FoldDevice.PhoneLandscape).map { arrayOf(it) }
    }
}
