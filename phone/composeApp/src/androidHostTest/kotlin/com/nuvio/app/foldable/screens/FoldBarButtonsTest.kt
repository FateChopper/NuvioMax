package com.nuvio.app.foldable.screens

import android.app.Application
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
import com.nuvio.app.features.media.MediaRepository
import com.nuvio.app.features.media.MediaSection
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.settings.NavBarStyle
import com.nuvio.app.features.settings.ThemeSettingsRepository
import com.nuvio.app.features.themestore.SkinRepository
import com.nuvio.app.features.themestore.Skins
import com.nuvio.app.foldable.FoldProfileStorage
import com.nuvio.app.foldable.bar.BarButton
import com.nuvio.app.foldable.bar.BarButtonsRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The buttons somebody chose, as many as a bar holds, in the bar of every theme. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [32], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FoldBarButtonsTest(private val skin: String, private val device: FoldDevice) {
    @get:Rule
    val publisher = WindowLayoutInfoPublisherRule()

    @get:Rule
    val compose = createEmptyComposeRule()

    private val profile get() = ProfileRepository.activeProfileId
    private val name = skin.substringBefore('/').lowercase()

    @Before
    fun start() {
        FoldProfileStorage.initialize(RuntimeEnvironment.getApplication())
        BarButtonsRepository.activate(profile)
        MediaRepository.activate(profile)
    }

    @After
    fun stop() {
        BarButtonsRepository.forgetProfile(profile)
        MediaRepository.forgetProfile(profile)
        SkinRepository.apply(Skins.decode(null))
        ThemeSettingsRepository.setNavBarStyle(NavBarStyle.ADAPTIVE)
    }

    private fun onDevice(test: FoldWindow.() -> Unit) = FoldWindow(compose, publisher, device).use {
        it.warmUpGraphics()
        SkinRepository.apply(Skins.decode(skin.takeIf { skin != "nuvio" }))
        it.test()
    }

    private fun FoldWindow.press(button: String) {
        compose.onAllNodes(hasContentDescription(button) and isSelectable())[0].performClick()
        advance(1_500)
    }

    /** A page may have a button of the same name. */
    private fun assertOn(button: String) = compose.onAllNodes(hasContentDescription(button) and isSelectable())[0].assertIsSelected()

    @Test
    fun chosenButtons() = onDevice {
        BarButtonsRepository.choose(listOf(BarButton.Home, BarButton.YouTube, BarButton.Music, BarButton.Audiobooks, BarButton.Settings))
        showApp()
        val places = listOf("Home", "YouTube", "Music", "Books", "More", "Profile")
            .map { it to compose.onAllNodesWithContentDescription(it)[0].getUnclippedBoundsInRoot() }
        places.forEach { (label, at) ->
            assertTrue("$label is in the window: $at", at.left.value >= 0f && at.right.value <= device.widthDp && at.bottom.value <= device.heightDp)
            val least = if (label == "Profile") 24f else if (device == FoldDevice.PhoneLandscape) 40f else 46.5f
            val narrow = minOf(at.right.value - at.left.value, at.bottom.value - at.top.value)
            assertTrue("$label is large enough for a finger: $at", narrow >= least)
        }
        places.zipWithNext { (a, first), (b, second) ->
            assertTrue("$a comes before $b: $first, $second", first.left < second.left || first.top < second.top)
        }
        press("YouTube")
        assertEquals(MediaSection.YouTube, MediaRepository.library.value.section)
        assertOn("YouTube")
        press("Music")
        assertEquals(MediaSection.Music, MediaRepository.library.value.section)
        assertOn("Music")
        capture("bar-$name")
        press("More")
        capture("bar-menu-$name")
        compose.onNodeWithTextInMenu("Library").performClick()
        advance(1_500)
        assertOn("More")
        press("Home")
        assertOn("Home")
    }

    @Test
    fun classicBar() {
        assumeTrue(skin == "nuvio" && device == FoldDevice.FoldCover)
        onDevice {
            BarButtonsRepository.choose(listOf(BarButton.Home, BarButton.YouTube, BarButton.Music, BarButton.Audiobooks, BarButton.Settings))
            showApp(navBarStyle = NavBarStyle.CLASSIC)
            // showApp puts the usual style back.
            ThemeSettingsRepository.setNavBarStyle(NavBarStyle.CLASSIC)
            advance(500)
            capture("bar-classic")
            press("More")
            compose.onNodeWithTextInMenu("Live streams").performClick()
            advance(1_500)
            assertEquals(MediaSection.Streams, MediaRepository.library.value.section)
        }
    }

    /** Media opens on the section that was open last, whose own button must not take the light. */
    @Test
    fun mediaBesideOneOfItsSections() = onDevice {
        BarButtonsRepository.choose(listOf(BarButton.Home, BarButton.Media, BarButton.YouTube, BarButton.Settings))
        showApp()
        press("YouTube")
        assertOn("YouTube")
        press("Media")
        assertOn("Media")
        press("Home")
        press("Media")
        assertOn("Media")
    }

    @Test
    fun choosing() {
        assumeTrue(skin == "nuvio")
        onDevice {
            showApp(tab = "Profile")
            tapSettingsPage("Look", "Layout")
            tapText("Bar buttons")
            capture("bar-choose")
            fun inTheList(button: String) {
                repeat(8) {
                    if (compose.onAllNodesWithContentDescription(button).fetchSemanticsNodes().any { it.boundsInWindow.height > 8f }) return@repeat
                    compose.onNode(hasScrollToNodeAction() and hasAnyAncestor(isDialog())).performTouchInput { swipeUp(startY = centerY, endY = top) }
                    advance(600)
                }
                compose.onNodeWithContentDescription(button).performClick()
            }
            inTheList("Take Library off the bar")
            advance(500)
            inTheList("Put Audiobooks on the bar")
            advance(500)
            capture("bar-chosen")
            assertEquals(
                // Live TV is not on this bar, but was never taken off.
                listOf(BarButton.Home, BarButton.Search, BarButton.Media, BarButton.LiveTv, BarButton.Audiobooks, BarButton.Settings),
                BarButtonsRepository.chosen.value,
            )
            // What was chosen comes back with the profile.
            val chosen = BarButtonsRepository.chosen.value
            BarButtonsRepository.clearLocalState()
            BarButtonsRepository.activate(profile)
            assertEquals(chosen, BarButtonsRepository.chosen.value)
        }
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.onNodeWithTextInMenu(text: String) =
        onNode(androidx.compose.ui.test.hasText(text) and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog()))

    companion object {
        @JvmStatic
        @Parameters(name = "{0} {1}")
        fun cases(): List<Array<Any>> = (listOf("nuvio") + Skins.all.filter { it != Skins.Nuvio }.map { Skins.encode(com.nuvio.app.features.themestore.SkinChoice(it, it.palettes.first())) })
            .flatMap { skin -> listOf(FoldDevice.FoldCover, FoldDevice.FoldInnerFlat, FoldDevice.PhoneLandscape, FoldDevice.FoldInnerBook).map { arrayOf(skin, it) } }
    }
}
