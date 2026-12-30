package com.nuvio.app.foldable.screens

import org.junit.Assert.assertTrue
import com.nuvio.app.features.home.HomeRepository
import com.nuvio.app.features.themestore.place
import com.nuvio.app.features.themestore.SkinNavigationKind
import com.nuvio.app.features.themestore.SkinNavigationPlace
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.geometry.Offset
import android.app.Application
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.startup.AppInitializer
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthStorage
import com.nuvio.app.core.network.ServerConfigurationStorage
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.ProfileStorage
import com.nuvio.app.features.themestore.SkinChoice
import com.nuvio.app.features.themestore.SkinRepository
import com.nuvio.app.features.themestore.Skins
import com.nuvio.app.foldable.FoldProfileStorage
import com.russhwolf.settings.SettingsInitializer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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

/** Every version of every theme in the theme store, on the cover and on the inner screen flat, as a book and as a tabletop. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [32], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SkinMatrixTest(private val stored: String, private val device: FoldDevice) {
    @get:Rule
    val publisher = WindowLayoutInfoPublisherRule()

    @get:Rule
    val compose = createEmptyComposeRule()

    private val choice: SkinChoice = Skins.decode(stored)
    private val name = stored.replace('/', '-').lowercase()

    @Before
    fun storage() = FoldProfileStorage.initialize(RuntimeEnvironment.getApplication())

    @After
    fun backToNuvio() = SkinRepository.apply(Skins.decode(null))

    @Test
    fun home() = inSkin {
        it.showApp()
        it.capture("skin-home-$name")
    }

    @Test
    fun library() = inSkin {
        it.showApp(tab = "Library")
        it.capture("skin-library-$name")
    }

    @Test
    fun settings() = inSkin {
        it.showApp(tab = "Profile")
        it.capture("skin-settings-$name")
    }

    /** The store in every skin: its page, then one theme up close. */
    @Test
    fun store() = inSkin {
        it.showApp(tab = "Profile")
        it.tapSettingsPage("Look", "Theme store")
        it.capture("skin-store-$name")
        compose.onNode(hasText("Consoles") and isSelectable()).performClick()
        it.advance(1_500)
        compose.onAllNodesWithText(Skins.Bubbles.name).assertCountEquals(1)
        compose.onAllNodesWithText(Skins.LiquidGlass.name).assertCountEquals(0)
        it.capture("skin-store-group-$name")
        compose.onNode(hasText("All") and isSelectable()).performClick()
        it.advance(1_500)
        it.tapText(Skins.LiquidGlass.name)
        it.capture("skin-sheet-$name")
    }

    /** One tap on the plus saves the big title; the tick takes it out again. */
    @Test
    fun saveFromHome() {
        assumeTrue("Wii U has no big title", choice.skin != Skins.Plaza)
        assumeTrue("the feed of a phone has a menu on each preview instead", choice.skin != Skins.Channels || device != FoldDevice.FoldCover)
        inSkin {
            waitForPersonalRows()
            it.showApp()
            it.advanceUntil { HomeRepository.uiState.value.heroItems.isNotEmpty() }
            it.advance(1_000)
            val before = LibraryRepository.uiState.value.items.size
            compose.onAllNodesWithContentDescription("Add to library")[0].performClick()
            it.advance(1_500)
            assertEquals(before + 1, LibraryRepository.uiState.value.items.size)
            compose.onAllNodesWithContentDescription("Remove from library")[0].performClick()
            it.advance(1_500)
            assertEquals(before, LibraryRepository.uiState.value.items.size)
        }
    }

    /** Trying themes over Home from the store: Home changes at once, and Back puts the old one on again. */
    @Test
    fun switcher() = inSkin {
        it.showApp(tab = "Profile")
        it.tapSettingsPage("Look", "Theme store")
        it.tapText("Try themes on your Home")
        it.advance(1_500)
        it.capture("skin-switcher-$name")
        SkinRepository.tryOn(Skins.decode(null))
        it.advance(1_000)
        assertEquals(Skins.Nuvio, SkinRepository.choice.value.skin)
        it.tapText("Go back")
        it.advance(1_000)
        assertEquals(null, SkinRepository.before.value)
    }

    /** The short way there: hold the profile picture, then one tap. */
    @Test
    fun holdProfileToChangeTheme() = asGuest {
        inSkin {
            it.showApp()
            compose.onAllNodesWithContentDescription("Profile")[0].performTouchInput { longClick() }
            it.advance(1_000)
            it.capture("skin-hold-$name")
            compose.onAllNodesWithText("Try themes on your Home")[0].performClick()
            it.advance(1_000)
            assertEquals(choice, SkinRepository.before.value)
            it.tapText("Go back")
            it.advance(1_000)
        }
    }

    /** Every bar moves: lower while the page goes down, whole again on the way up, and its mark follows a finger to another tab. */
    @Test
    fun barMoves() = inSkin {
        it.showApp(tab = "Profile")
        val wide = device != FoldDevice.FoldCover
        val home = { compose.onAllNodesWithContentDescription("Home")[0].getUnclippedBoundsInRoot() }
        val before = home()
        if (choice.skin.navigation.place(wide).let { place -> place == SkinNavigationPlace.Bottom || place == SkinNavigationPlace.FloatingBottom }) {
            compose.onRoot().performTouchInput { swipe(Offset(centerX * 0.5f, height * 0.8f), Offset(centerX * 0.5f, height * 0.5f), 200) }
            it.advance(1_500)
            it.capture("skin-bar-low-$name")
            assertTrue("lower on the way down: $before, then ${home()}", home().top > before.top)
            compose.onRoot().performTouchInput { swipe(Offset(centerX * 0.5f, height * 0.6f), Offset(centerX * 0.5f, height * 0.8f), 200) }
            it.advance(1_500)
            // The bubbles float 2 dp up and down all the time; a bar that stayed low would be 10 dp off or more.
            val floats = if (choice.skin.navigation == SkinNavigationKind.Bubbles) 4f else 0f
            assertEquals("whole on the way up", before.top.value, home().top.value, 1f + floats)
        }
        val library = compose.onAllNodesWithContentDescription("Library")[0].getUnclippedBoundsInRoot()
        val from = home()
        compose.onRoot().performTouchInput {
            swipe(Offset(((from.left + from.right) / 2).toPx(), ((from.top + from.bottom) / 2).toPx()), Offset(((library.left + library.right) / 2).toPx(), ((library.top + library.bottom) / 2).toPx()), 300)
        }
        it.advance(1_500)
        it.capture("skin-bar-$name")
        compose.onAllNodesWithContentDescription("Library")[0].assertIsSelected()
    }

    /** Somebody without an account, who always has one profile. */
    private fun asGuest(test: () -> Unit) {
        val context = RuntimeEnvironment.getApplication()
        AppInitializer.getInstance(context).initializeComponent(SettingsInitializer::class.java)
        AuthStorage.initialize(context)
        ServerConfigurationStorage.initialize(context)
        ProfileStorage.initialize(context)
        try {
            runBlocking {
                AuthRepository.signInAnonymously()
                ProfileRepository.ensureGuestDefaultProfile()
            }
            test()
        } finally {
            AuthStorage.clearAnonymousUserId()
            AuthRepository.reinitialize()
            ProfileRepository.clearInMemory()
        }
    }

    private fun inSkin(test: (FoldWindow) -> Unit) = FoldWindow(compose, publisher, device).use {
        it.warmUpGraphics()
        SkinRepository.apply(choice)
        test(it)
        assertEquals("the theme stays on", choice, SkinRepository.choice.value)
    }

    companion object {
        private val devices = listOf(FoldDevice.FoldCover, FoldDevice.FoldInnerFlat, FoldDevice.FoldInnerBook, FoldDevice.FoldInnerTabletop)

        @JvmStatic
        @Parameters(name = "{0} {1}")
        fun cases(): List<Array<Any>> = Skins.all.filter { it != Skins.Nuvio }
            .flatMap { skin -> skin.palettes.map { Skins.encode(SkinChoice(skin, it)) } }
            .flatMap { stored -> devices.map { arrayOf(stored, it) } }
    }
}
