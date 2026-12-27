package com.nuvio.app.features.themestore

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.AppTheme
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibraryMembershipLookup
import com.nuvio.app.features.library.LocalLibraryMembershipLookup
import com.nuvio.app.foldable.glass.FoldPageGlass
import com.nuvio.app.foldable.glass.LocalFoldAmbience
import com.nuvio.app.foldable.home.HomePreviewTurn
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.assertEquals

/** What only a finger can do: the wheel of the iPod theme, the cards of Tinder, and tiles that have turned over. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], application = Application::class, qualifiers = "w360dp-h780dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SkinTouchTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var opened: String? = null
    private var saved by mutableStateOf(emptyList<String>())

    @Test
    fun `grid themes can be measured while a pane collapses`() {
        val films = listOf(MetaPreview("one", "movie", "Film"))
        val section = HomeCatalogSection("a", "Movies", "", "", CatalogTarget.Addon("", "movie", "a"), films)
        val state = SkinHomeState(shelves = listOf(SkinTitles("a", section, films, opensAll = false)))
        // Two Screens leaves 24dp inside the bezel at 62dp. Plaza's row pitch used to reach zero at 14.5dp.
        val cases = listOf(Skins.TwoScreens to 62.dp, Skins.Plaza to 14.5.dp, Skins.Bubbles to 48.dp)
        var frame by mutableStateOf(cases.first())
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f), LocalSkinPreview provides true) {
                NuvioTheme(Skins.decode(frame.first.id), AppTheme.WHITE) {
                    val list = rememberLazyListState()
                    SkinHome(state, remember { SkinHomeScroll(list) }, Modifier.requiredSize(frame.second, 640.dp).testTag("pane"), SkinPosture.Flat)
                }
            }
        }
        cases.forEach { case ->
            compose.runOnIdle { frame = case }
            compose.onNodeWithTag("pane").assertExists()
        }
    }

    @Test
    fun `changing the page between opaque and glass keeps the running picker mounted`() {
        var mounts = 0
        var applied: String? = null
        var glass: Boolean? = null
        val skin = Skins.Channels
        var choice by mutableStateOf(SkinChoice(skin, skin.palettes.first { it.light }))
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NuvioTheme(choice, AppTheme.WHITE) {
                FoldPageGlass {
                    DisposableEffect(Unit) {
                        mounts++
                        onDispose { }
                    }
                    val name = LocalSkin.current.palette?.name.orEmpty()
                    val ambience = LocalFoldAmbience.current
                    SideEffect {
                        applied = name
                        glass = ambience
                    }
                    Text(name)
                }
            }
        }
        // Wait for the palette to be committed, including the initial light frame.
        // A fixed number of virtual milliseconds can elapse before Android posts that frame.
        fun checkPalette() {
            val expected = choice.palette!!
            compose.waitForIdle()
            compose.mainClock.advanceTimeUntil(timeoutMillis = 2_000) { applied == expected.name }
            compose.onNodeWithText(expected.name).assertExists()
            assertEquals(!expected.light, glass)
        }
        checkPalette()
        repeat(4) { index ->
            compose.runOnIdle { choice = SkinChoice(skin, skin.palettes.first { it.light == (index % 2 != 0) }) }
            checkPalette()
        }
        assertEquals(1, mounts)
    }

    @Test
    fun `a theme thumbnail never takes control of the trailer on Home`() {
        val turn = HomePreviewTurn.onHome
        val previous = turn.front
        val hero = MetaPreview("one", "movie", "Thumbnail")
        var width by mutableStateOf(180.dp)
        try {
            turn.front = "movie:playing"
            compose.setContent {
                SkinPreview(Skins.decode(Skins.BlueHour.id), CoverScreen, SkinHomeState(heroes = listOf(hero)), Modifier.size(width, width * 2))
            }
            compose.runOnIdle {
                assertEquals("movie:playing", turn.front)
                width = 0.dp
            }
            compose.runOnIdle { assertEquals("movie:playing", turn.front) }
        } finally {
            turn.front = previous
        }
    }

    private fun wheel(count: Int, skin: Skin = Skins.CoverWheel) {
        val films = List(count) { MetaPreview(id = "$it", type = "movie", name = "Film ${it + 1}") }
        fun shelf(key: String, title: String, items: List<MetaPreview>) =
            SkinTitles(key, HomeCatalogSection(key, title, "", "Addon", CatalogTarget.Addon("url", "movie", key), items), items, opensAll = false)
        val state = SkinHomeState(
            shelves = listOf(shelf("a", "First", films), shelf("b", "Second", listOf(MetaPreview(id = "z", type = "movie", name = "Other")))),
            onTitle = { opened = it.name },
        )
        compose.setContent {
            NuvioTheme(SkinChoice(skin, skin.palettes.first()), AppTheme.WHITE) {
                val list = rememberLazyListState()
                CompositionLocalProvider(
                    LocalSaveTitle provides { saved = if (it.name in saved) saved - it.name else saved + it.name },
                    LocalLibraryMembershipLookup provides films.filter { it.name in saved }.map { it.id }.let { ids -> LibraryMembershipLookup { id, _ -> id in ids } },
                ) {
                    Box(Modifier.fillMaxSize()) { SkinHome(state, remember { SkinHomeScroll(list) }, posture = SkinPosture.Flat) }
                }
            }
        }
    }

    /** Goes round the wheel from its top by [degrees]. */
    private fun turn(degrees: Int) = compose.onNodeWithTag("wheel").performTouchInput {
        fun at(angle: Int) = (angle - 90) * PI.toFloat() / 180f
        val radius = width * 0.36f
        fun place(angle: Int) = center + Offset(cos(at(angle)) * radius, sin(at(angle)) * radius)
        val way = if (degrees < 0) -1 else 1
        down(place(0))
        for (step in 1..degrees * way / 6) moveTo(place(step * 6 * way), 16)
        up()
    }

    private fun inFront(): String {
        compose.waitForIdle()
        compose.onNodeWithTag("wheel_middle").performClick()
        compose.waitForIdle()
        return opened!!
    }

    @Test
    fun `the wheel turns the covers both ways and its middle opens the one in front`() {
        wheel(5)
        assertEquals("Film 1", inFront())
        turn(60)
        assertEquals("Film 3", inFront())
        turn(-32)
        assertEquals("Film 2", inFront())
    }

    @Test
    fun `many covers go round without an end`() {
        wheel(9)
        assertEquals("Film 1", inFront())
        turn(-32)
        assertEquals("Film 9", inFront())
    }

    @Test
    fun `the menu lists the shelves, and the wheel chooses one`() {
        wheel(5)
        compose.onNode(hasContentDescription("Menu") and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Second").assertExists()
        turn(32)
        compose.onNodeWithTag("wheel_middle").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("First").assertCountEquals(0)
        assertEquals("Other", inFront())
    }

    @Test
    fun `a tile that has turned over can still be tapped`() {
        compose.mainClock.autoAdvance = false
        var taps = 0
        val live = SkinLive().apply { deviceAllows = true }
        compose.setContent {
            CompositionLocalProvider(LocalSkinLive provides live) {
                LiveTile(0, Modifier.testTag("tile").size(120.dp), back = { Text("Back") }) { Box(Modifier.fillMaxSize().clickable { taps++ }) { Text("Front") } }
            }
        }
        for (after in listOf(500L, 5_000L, 4_000L)) {
            compose.mainClock.advanceTimeBy(after)
            compose.onNodeWithTag("tile").performTouchInput { click() }
            compose.mainClock.advanceTimeBy(100)
        }
        assertEquals(3, taps)
    }

    /** Moves the card in front sideways by [part] of its width and lets go. */
    private fun swipe(part: Float) {
        compose.onNodeWithTag("picks").performTouchInput {
            down(center)
            repeat(20) { moveBy(Offset(width * part / 20, 0f), 16) }
            advanceEventTime(200)
            up()
        }
        compose.waitForIdle()
    }

    private fun card(): String {
        compose.onNodeWithTag("picks").performTouchInput { click() }
        compose.waitForIdle()
        return opened!!
    }

    @Test
    fun `a card swiped right is saved, one swiped left is not, and both come back`() {
        wheel(5, Skins.QuickPicks)
        assertEquals("Film 1", card())
        swipe(0.6f)
        assertEquals(listOf("Film 1"), saved)
        assertEquals("Film 2", card())
        swipe(-0.6f)
        assertEquals(listOf("Film 1"), saved)
        assertEquals("Film 3", card())
        val back = compose.onNode(hasContentDescription("Previous card"))
        back.performClick()
        assertEquals("Film 2", card())
        assertEquals(listOf("Film 1"), saved)
        back.performClick()
        assertEquals("Film 1", card())
        assertEquals(emptyList(), saved)
    }

    @Test
    fun `a card that was hardly moved swings back`() {
        wheel(5, Skins.QuickPicks)
        swipe(0.15f)
        assertEquals("Film 1", card())
        assertEquals(emptyList(), saved)
    }
}
