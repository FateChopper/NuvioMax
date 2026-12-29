package com.nuvio.app.foldable.screens

import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import android.app.Application
import android.os.LocaleList
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.LayoutDirection
import androidx.startup.AppInitializer
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthStorage
import com.nuvio.app.core.network.ServerConfigurationStorage
import com.nuvio.app.features.home.HomeRepository
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.profiles.PROFILE_COLORS
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.ProfileSelectionScreen
import com.nuvio.app.features.profiles.ProfileStorage
import com.nuvio.app.features.themestore.SkinChoice
import com.nuvio.app.features.themestore.SkinNavigationKind
import com.nuvio.app.features.themestore.SkinNavigationPlace
import com.nuvio.app.features.themestore.SkinRepository
import com.nuvio.app.features.themestore.Skins
import com.nuvio.app.features.themestore.place
import com.nuvio.app.foldable.FoldProfileStorage
import com.russhwolf.settings.SettingsInitializer
import java.util.Locale
import kotlinx.coroutines.runBlocking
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

/** Four people on a device without an account: their orbs in the corner of the pages, in every theme, and "Who's watching?". */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [32], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CornerOrbTest(private val stored: String, private val device: FoldDevice) {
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
    fun corner() = withPeople {
        it.showApp()
        it.capture("orb-home-$name")
        val orb = compose.onNodeWithContentDescription("Switch profile")
        val size = orb.getUnclippedBoundsInRoot()
        assertTrue("at least 48 to touch: $size", size.right - size.left >= 48.dp && size.bottom - size.top >= 48.dp)
        orb.performClick()
        it.advance(600)
        People.forEach { person -> assertTrue("$person is there", it.hasText(person)) }
        it.capture("orb-people-$name")
    }

    @Test
    fun otherPages() = withPeople {
        it.showApp(tab = "Library")
        it.capture("orb-library-$name")
        it.tap("Search")
        it.advance(1_000)
        it.capture("orb-search-$name")
    }

    private fun withPeople(test: (FoldWindow) -> Unit) {
        val context = RuntimeEnvironment.getApplication()
        AppInitializer.getInstance(context).initializeComponent(SettingsInitializer::class.java)
        AuthStorage.initialize(context)
        ServerConfigurationStorage.initialize(context)
        ProfileStorage.initialize(context)
        try {
            runBlocking {
                AuthRepository.signInAnonymously()
                People.forEachIndexed { index, person -> ProfileRepository.createProfile(name = person, avatarColorHex = PROFILE_COLORS[index]) }
                ProfileRepository.selectProfile(ProfileRepository.state.value.profiles.first().profileIndex)
            }
            FoldWindow(compose, publisher, device).use {
                it.warmUpGraphics()
                SkinRepository.apply(choice)
                test(it)
            }
        } finally {
            AuthStorage.clearAnonymousUserId()
            AuthRepository.reinitialize()
            ProfileRepository.clearInMemory()
        }
    }

    companion object {
        private val People = listOf("Alex", "Sam", "Jordan", "Kids")

        @JvmStatic
        @Parameters(name = "{0} {1}")
        fun cases(): List<Array<Any>> = Skins.all
            .map { Skins.encode(SkinChoice(it, it.palettes.firstOrNull())) }
            .flatMap { stored -> listOf(FoldDevice.FoldCover, FoldDevice.FoldInnerFlat).map { arrayOf<Any>(stored, it) } }
    }
}
