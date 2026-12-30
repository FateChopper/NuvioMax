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

/** "Who's watching?" as it looks: every window, dark and light, in German and in Arabic, and with the keypad. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [32], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PeoplePageTest(private val device: FoldDevice, private val language: String, private val skin: String, private val people: Int) {
    @get:Rule
    val publisher = WindowLayoutInfoPublisherRule()

    @get:Rule
    val compose = createEmptyComposeRule()

    private val locale = Locale.getDefault()

    @After
    fun restore() {
        Locale.setDefault(locale)
        LocaleList.setDefault(LocaleList(locale))
        AuthStorage.clearAnonymousUserId()
        AuthRepository.reinitialize()
        ProfileRepository.clearInMemory()
    }

    @Test
    fun page() {
        val context = RuntimeEnvironment.getApplication()
        AppInitializer.getInstance(context).initializeComponent(SettingsInitializer::class.java)
        AuthStorage.initialize(context)
        ServerConfigurationStorage.initialize(context)
        ProfileStorage.initialize(context)
        AuthRepository.reinitialize()
        AuthRepository.signInAnonymously()
        val names = listOf("Alex", "Sam", "Jordan", "Kids", "Maximiliane-Sophie", "Lee")
        val colors = listOf("#2F8BFF", "#FF3D5A", "#17B86B", "#FF9D1C", "#8E5BFF", "#18C5D9")
        ProfileStorage.savePayload(
            """{"userId":"people","profiles":[""" + (0 until people).joinToString(",") {
                """{"profile_index":${it + 1},"name":"${names[it]}","avatar_color_hex":"${colors[it]}","pin_enabled":${it == 2}}"""
            } + "]}",
        )
        ProfileRepository.loadCachedProfiles()
        val choice = Skins.decode(skin).let { if (skin == "plaza") it.copy(palette = it.skin.palettes.first { p -> p.light }) else it }
        FoldWindow(compose, publisher, device).use {
            it.warmUpGraphics()
            if (language != "en") {
                RuntimeEnvironment.setQualifiers("+$language")
                val chosen = Locale.forLanguageTag(language)
                Locale.setDefault(chosen)
                LocaleList.setDefault(LocaleList(chosen))
            }
            it.show {
                CompositionLocalProvider(LocalLayoutDirection provides if (language == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    com.nuvio.app.core.ui.NuvioTheme(choice, com.nuvio.app.core.ui.AppTheme.WHITE) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                            ProfileSelectionScreen(onProfileSelected = {}, onEditProfile = {}, onAddProfile = {})
                        }
                    }
                }
            }
            it.advance(2_500)
            it.capture("people-$people-$language-$skin")
            if (people < 3) return
            compose.onNodeWithText("Jordan").performClick()
            it.advance(300)
            it.capture("people-$people-$language-$skin-pin-1")
            it.advance(2_000)
            it.capture("people-$people-$language-$skin-pin-2")
        }
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0} {1} {2} {3}")
        fun cases(): List<Array<Any>> =
            FoldDevice.entries.filter { it != FoldDevice.PixelFoldInnerTabletop }.map { arrayOf<Any>(it, "en", "nuvio", 4) } +
                listOf(1, 2, 3, 5, 6).flatMap { n -> listOf(FoldDevice.FoldCover, FoldDevice.FoldInnerFlat).map { arrayOf<Any>(it, "en", "nuvio", n) } } +
                listOf("de", "ar").map { arrayOf<Any>(FoldDevice.FoldCover, it, "nuvio", 4) } +
                listOf(FoldDevice.FoldCover, FoldDevice.FoldInnerFlat).map { arrayOf<Any>(it, "en", "plaza", 4) }
    }
}
