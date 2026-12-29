package com.nuvio.app.foldable

import kotlinx.coroutines.runBlocking
import com.russhwolf.settings.SettingsInitializer
import com.nuvio.app.features.profiles.ProfileStorage
import com.nuvio.app.features.profiles.ProfileSelectionScreen
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.PROFILE_COLORS
import com.nuvio.app.core.network.ServerConfigurationStorage
import com.nuvio.app.core.auth.AuthStorage
import com.nuvio.app.core.auth.AuthRepository
import androidx.startup.AppInitializer
import android.app.Application
import android.os.LocaleList
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
import com.nuvio.app.LaunchScreen
import com.nuvio.app.core.ui.AppTheme
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.profiles.NuvioProfile
import com.nuvio.app.features.settings.AppIconOption
import com.nuvio.app.features.themestore.Skins
import com.nuvio.app.foldable.motion.FoldMotion
import com.nuvio.app.foldable.screens.FoldDevice
import com.nuvio.app.foldable.screens.FoldWindow
import org.junit.After
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The opening page on the real launch screen, on Robolectric's sdk 36 runtime, which draws AGSL; 33's draws nothing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OpeningPageTest {
    @get:Rule
    val publisher = WindowLayoutInfoPublisherRule()

    @get:Rule
    val compose = createEmptyComposeRule()

    private val locale = Locale.getDefault()
    private var leaving by mutableStateOf(false)
    private var trouble by mutableStateOf<OpeningTrouble?>(null)
    private var icon by mutableStateOf(AppIconOption.ORIGINAL)
    private var picking by mutableStateOf(false)
    private var frames = 0

    @After
    fun restore() {
        Locale.setDefault(locale)
        LocaleList.setDefault(LocaleList(locale))
    }

    /** The opening page over a Home that is one colour, with the person's orb in its corner. */
    @Composable
    private fun Launch(skin: String = "nuvio", start: Rect? = null) {
        val choice = Skins.decode(skin).let { if (skin == "plaza") it.copy(palette = it.skin.palettes.first { p -> p.light }) else it }
        val leave = animateFloatAsState(if (leaving) 1f else 0f, FoldMotion.reveal())
        var corner by androidx.compose.runtime.remember { mutableStateOf<Rect?>(null) }
        NuvioTheme(choice, AppTheme.WHITE) {
            val glass = openingGlass(RuntimeEnvironment.getApplication().resources, icon)
            CompositionLocalProvider(LocalOpening provides androidx.compose.runtime.remember(icon) { Opening(glass, DarkPaper) { frames++ }.also { it.start = start } }) {
                Box(Modifier.fillMaxSize().background(HOME)) {
                    Box(Modifier.align(Alignment.TopEnd).padding(12.dp).size(44.dp).onPlaced { corner = it.boundsInRoot() }.background(Color.Yellow, CircleShape))
                    LaunchScreen(
                        profile = NuvioProfile(name = "Alex", avatarColorHex = "#2F8BFF"),
                        backdropVisible = false,
                        showProfiles = picking,
                        onLoadingShown = {},
                        modifier = Modifier.fillMaxSize(),
                        leaving = leave::value,
                        corner = { corner },
                        trouble = trouble,
                        profiles = { ProfileSelectionScreen(onProfileSelected = {}, onEditProfile = {}, onAddProfile = {}) },
                    )
                }
            }
        }
    }

    private fun onWindow(device: FoldDevice = FoldDevice.FoldCover, block: FoldWindow.() -> Unit) =
        FoldWindow(compose, publisher, device).use {
            it.warmUpGraphics()
            it.block()
        }

    @Test
    fun `the logo is whole on the first frame and light comes up behind it`() {
        listOf("nuvio", "plaza").forEach { skin ->
            listOf(FoldDevice.FoldCover, FoldDevice.FoldInnerFlat).forEach { device ->
                onWindow(device) {
                    show { Launch(skin) }
                    advance(32)
                    assertBlue(glass())
                    capture("opening-$skin-1")
                    advance(700)
                    capture("opening-$skin-2")
                    advance(1_800)
                    assertNull(shown("Still opening"))
                    advance(1_300)
                    assertNotNull(shown("Still opening"))
                    capture("opening-$skin-3")
                    leaving = true
                    advance(110)
                    capture("opening-$skin-4")
                    advance(120)
                    capture("opening-$skin-5")
                    advance(2_000)
                    assertEquals(HOME, pixel(0.5f, 0.5f))
                    leaving = false
                }
            }
        }
    }

    @Test
    fun `the people roll out of the logo`() {
        val context = RuntimeEnvironment.getApplication()
        AppInitializer.getInstance(context).initializeComponent(SettingsInitializer::class.java)
        AuthStorage.initialize(context)
        ServerConfigurationStorage.initialize(context)
        ProfileStorage.initialize(context)
        FoldProfileStorage.initialize(context)
        try {
            runBlocking {
                AuthRepository.signInAnonymously()
                listOf("Alex", "Sam", "Jordan", "Kids").forEachIndexed { index, person -> ProfileRepository.createProfile(name = person, avatarColorHex = PROFILE_COLORS[index]) }
            }
            for (skin in listOf("nuvio", "plaza")) for (device in listOf(FoldDevice.FoldCover, FoldDevice.FoldInnerFlat)) onWindow(device) {
                picking = false
                show { Launch(skin) }
                advance(1_200)
                picking = true
                advance(200)
                capture("opening-people-$skin-1")
                advance(150)
                capture("opening-people-$skin-2")
                advance(2_000)
                capture("opening-people-$skin-3")
                assertNull(compose.onAllNodes(hasContentDescription(LOGO)).fetchSemanticsNodes().firstOrNull(), "the logo is gone")
                assertNotNull(shown("Jordan"))
            }
        } finally {
            AuthStorage.clearAnonymousUserId()
            AuthRepository.reinitialize()
            ProfileRepository.clearInMemory()
        }
    }

    @Test
    fun `an app that is ready at once shows no light`() = onWindow {
        show { Launch() }
        advance(130)
        assertTrue(pixel(0.5f, 0.75f).luminance() < 0.006f, "${pixel(0.5f, 0.75f)}")
        advance(2_000)
        assertTrue(pixel(0.5f, 0.75f).luminance() > 0.006f, "${pixel(0.5f, 0.75f)}")
    }

    @Test
    fun `light passes over the glass and the display keeps its highest rate meanwhile`() = onWindow {
        show { Launch() }
        advance(480)
        val still = logoPicture()
        advance(520)
        assertTrue(still != logoPicture())
        assertTrue(frames > 0)
    }

    @Test
    fun `the logo sets out from where the system had it`() = onWindow {
        val start = Rect(200f, 300f, 500f, 600f)
        show { Launch(start = start) }
        advance(17)
        assertBlue(pixelAt(350, 450))
        advance(1_500)
        val window = compose.onRoot().fetchSemanticsNode().size
        assertBlue(pixelAt(window.width / 2, window.height / 2))
    }

    @Test
    fun `without a network it says so, with the downloads that play`() {
        var opened = 0
        var tried = 0
        listOf("en" to FoldDevice.FoldCover, "de" to FoldDevice.FoldCover, "ar" to FoldDevice.FoldCover, "ta" to FoldDevice.FoldCover, "en" to FoldDevice.FoldInnerFlat, "en" to FoldDevice.PhoneLandscape).forEach { (language, device) ->
            onWindow(device) {
                val chosen = Locale.forLanguageTag(language)
                RuntimeEnvironment.setQualifiers("+$language")
                Locale.setDefault(chosen)
                LocaleList.setDefault(LocaleList(chosen))
                trouble = OpeningTrouble(serversOnly = false, onOpenDownloads = { opened++ }, onTryAgain = { tried++ })
                show {
                    CompositionLocalProvider(LocalLayoutDirection provides if (language == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr) { Launch() }
                }
                advance(1_500)
                capture("opening-offline-$language")
                if (language == "en") {
                    compose.onNodeWithText("Open downloads").performClick()
                    compose.onNodeWithText("Try again").performClick()
                }
            }
        }
        assertEquals(3, opened)
        assertEquals(3, tried)
    }

    @Test
    fun `without downloads there is no word of them`() = onWindow {
        trouble = OpeningTrouble(serversOnly = true, onOpenDownloads = null, onTryAgain = {})
        show { Launch() }
        advance(1_000)
        assertNotNull(shown("Cannot reach servers"))
        assertNull(shown("Open downloads"))
        assertNull(shown("Your downloads still play"))
    }

    @Test
    fun `every icon has its own glass`() = onWindow {
        show { Launch() }
        val seen = AppIconOption.entries.map {
            icon = it
            advance(100)
            glass()
        }
        assertEquals(AppIconOption.entries.size, seen.toSet().size, "$seen")
    }

    @Test
    fun `a bent screen has the logo in one half`() {
        listOf(FoldDevice.FoldInnerBook, FoldDevice.FoldInnerTabletop).forEach { device ->
            onWindow(device) {
                show { Launch() }
                advance(1_500)
                capture("opening-bent")
                assertClearOfHinge(hasContentDescription(LOGO))
            }
        }
    }

    @Test
    @Config(sdk = [32])
    fun `Android 12 has the still logo`() = assertNull(openingGlass(RuntimeEnvironment.getApplication().resources, AppIconOption.ORIGINAL))

    private fun shown(text: String) = compose.onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().firstOrNull()

    private fun pixel(x: Float, y: Float): Color = compose.onRoot().captureToImage().toPixelMap().let { it[(it.width * x).toInt(), (it.height * y).toInt()] }

    private fun pixelAt(x: Int, y: Int): Color = compose.onRoot().captureToImage().toPixelMap()[x, y]

    private fun logoPicture(): List<Int> = compose.onNodeWithContentDescription(LOGO).captureToImage().toPixelMap().buffer.toList()

    /** The colour in the middle of the mark. */
    private fun glass(): Color = compose.onNodeWithContentDescription(LOGO).captureToImage().toPixelMap().let { it[it.width / 2, it.height / 2] }

    private fun assertBlue(color: Color) = assertTrue(color.blue > 0.75f && color.red < 0.55f, "$color")

    private companion object {
        const val LOGO = "NUVIO MAX"
        val HOME = Color(0xFF103020)
    }
}
