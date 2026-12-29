package com.nuvio.app.foldable.player

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.BasicText
import com.nuvio.app.foldable.motion.ComesAndGoes
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.NuvioFloatingPrompt
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.FoldTimeline
import com.nuvio.app.features.player.FilmSuggestionRow
import com.nuvio.app.features.player.skip.NextEpisodeCard
import com.nuvio.app.features.player.skip.NextEpisodeInfo
import com.nuvio.app.features.player.skip.SkipIntroButton
import com.nuvio.app.features.player.skip.SkipInterval
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w640dp-h360dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PromptMotionTest {
    private var scale = 1f

    @get:Rule
    val compose = createComposeRule(effectContext = object : MotionDurationScale {
        override val scaleFactor get() = scale
    })

    @Test
    fun `a countdown fills without a jump between its seconds`() {
        val seconds = mutableStateOf<Int?>(4)
        compose.mainClock.autoAdvance = false
        compose.setContent { Box(Modifier.testTag("fill").size(200.dp, 10.dp).background(Color.Black).countdownFill(seconds.value)) }
        val widths = mutableListOf<Int>()
        for (second in 4 downTo 1) {
            seconds.value = second
            repeat(20) {
                compose.mainClock.advanceTimeBy(50)
                widths += lit("fill")
            }
        }
        val steps = widths.zipWithNext { before, after -> after - before }
        assertTrue(steps.all { it in 0..14 }, "$steps")
        assertTrue(widths.last() >= 390, "$widths")
    }

    @Test
    fun `the watched line goes on from where it was once the page is seen again`() {
        val seen = mutableStateOf(true)
        val watched = mutableStateOf(0.25f)
        compose.setContent {
            CompositionLocalProvider(LocalScreenActive provides seen.value) {
                Box(Modifier.testTag("line").background(Color.Black)) {
                    FoldTimeline(watched.value, Modifier.size(200.dp, 6.dp), 6.dp, trackColor = Color.Transparent, ink = Color.White)
                }
            }
        }
        compose.waitForIdle()
        val before = lit("line")
        assertTrue(before in 95..115, "$before")
        seen.value = false
        watched.value = 0.75f
        compose.waitForIdle()
        assertEquals(before, lit("line"), "nobody sees it move behind the player")
        compose.mainClock.autoAdvance = false
        seen.value = true
        val widths = List(20) {
            compose.mainClock.advanceTimeBy(100)
            lit("line")
        }
        assertTrue(widths.any { it in before + 5..285 }, "on its way: $widths")
        assertTrue(widths.zipWithNext().all { (one, next) -> next >= one } && widths.last() in 290..315, "$widths")
    }

    @Test
    fun `without animations everything is there at once`() {
        scale = 0f
        compose.mainClock.autoAdvance = false
        val question = mutableStateOf<Int?>(null)
        val visible = mutableStateOf(false)
        compose.setContent { NuvioTheme { Next(visible.value, question.value) } }
        compose.mainClock.advanceTimeBy(100)
        visible.value = true
        val frames = List(12) {
            compose.mainClock.advanceTimeByFrame()
            compose.onRoot().captureToImage().toPixelMap()
        }
        compose.mainClock.advanceTimeBy(2_000)
        val rest = compose.onRoot().captureToImage().toPixelMap()
        val moving = frames.map { frame -> (0 until rest.height step 3).sumOf { y -> (0 until rest.width step 3).count { x -> frame[x, y] != rest[x, y] } } }
        assertTrue(moving.distinct().size <= 2 && moving.last() == 0, "it comes in steps: $moving")
    }

    @Test
    fun `an answered question stays as it was until it has left`() {
        compose.mainClock.autoAdvance = false
        val question = mutableStateOf<Int?>(42)
        val visible = mutableStateOf(true)
        compose.setContent { NuvioTheme { Next(visible.value, question.value) } }
        compose.mainClock.advanceTimeBy(1_500)
        val width = cardWidth()
        question.value = null
        visible.value = false
        repeat(4) {
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithText("Exit").assertExists()
            assertEquals(width, cardWidth())
        }
    }

    @Test
    fun `the resume line fills from the start`() {
        compose.setContent {
            NuvioTheme { NuvioFloatingPrompt(true, null, "Harbour Lights", "S1 E4", 0.5f, "Resume", {}, {}, Modifier.testTag("resume")) }
        }
        compose.mainClock.advanceTimeBy(3_000)
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        val white = (0 until pixels.height).map { y -> (0 until pixels.width).filter { x -> pixels[x, y].red > 0.95f } }.maxBy { it.size }
        assertTrue(white.size > pixels.width / 3 && white.first() < pixels.width / 8, "${white.firstOrNull()} ${white.size}")
    }

    @Test
    fun `the card grows into the question`() {
        compose.mainClock.autoAdvance = false
        val question = mutableStateOf<Int?>(null)
        compose.setContent { NuvioTheme { Next(true, question.value) } }
        compose.mainClock.advanceTimeBy(1_500)
        val small = cardWidth()
        question.value = 60
        val widths = List(40) {
            compose.mainClock.advanceTimeByFrame()
            cardWidth()
        }
        assertTrue(widths.last() > small + 20, "$small $widths")
        assertTrue((listOf(small) + widths).zipWithNext { a, b -> b - a }.all { it < 30 }, "$widths")
    }

    @Test
    fun `the last button comes and goes with the question, and the others make room`() {
        compose.mainClock.autoAdvance = false
        val question = mutableStateOf<Int?>(null)
        compose.setContent { NuvioTheme { Next(true, question.value) } }
        compose.mainClock.advanceTimeBy(1_500)
        fun play() = compose.onNodeWithText("Play", useUnmergedTree = true).getUnclippedBoundsInRoot().left.value
        for (asks in listOf(60, null)) {
            val before = play()
            question.value = asks
            val places = List(50) {
                compose.mainClock.advanceTimeByFrame()
                play()
            }
            assertTrue(kotlin.math.abs(places.last() - before) > 20, "$before $places")
            assertTrue((listOf(before) + places).zipWithNext { a, b -> kotlin.math.abs(b - a) }.all { it < 25 }, "$places")
        }
        compose.onNodeWithText("Exit", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `the card keeps its episode until it has left`() {
        compose.mainClock.autoAdvance = false
        val episode = mutableStateOf<NextEpisodeInfo?>(low)
        compose.setContent {
            NuvioTheme { NextEpisodeCard(episode.value, episode.value != null, false, null, null, false, onPlayNext = {}, onDismiss = {}) }
        }
        compose.mainClock.advanceTimeBy(1_500)
        episode.value = null
        repeat(4) {
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithText("Low Tide", substring = true, useUnmergedTree = true).assertExists()
        }
        compose.mainClock.advanceTimeBy(1_500)
        compose.onNodeWithText("Low Tide", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `a button that comes and goes moves its neighbour in steps`() {
        compose.mainClock.autoAdvance = false
        val label = mutableStateOf<String?>(null)
        compose.setContent {
            Row {
                ComesAndGoes(label.value, Modifier.padding(end = 40.dp)) { BasicText(it, Modifier.size(360.dp, 20.dp)) }
                Box(Modifier.testTag("next").size(20.dp))
            }
        }
        compose.mainClock.advanceTimeBy(100)
        fun place() = compose.onNodeWithTag("next").getUnclippedBoundsInRoot().left.value
        for (now in listOf("Timer", null)) {
            label.value = now
            val places = List(40) {
                compose.mainClock.advanceTimeByFrame()
                if (it in 2..3) compose.onNodeWithText("Timer").assertExists()
                place()
            }
            assertEquals(if (now == null) 0f else 400f, places.last())
            assertTrue(places.count { it > 1f && it < 399f } >= 5, "$places")
            if (now == null) assertTrue(places[places.indexOf(0f) - 1] < 10f, "the gap goes with it: $places")
        }
        compose.onNodeWithText("Timer").assertDoesNotExist()
    }

    @Test
    fun `without animations a button that comes is there at once`() {
        scale = 0f
        compose.mainClock.autoAdvance = false
        val label = mutableStateOf<String?>(null)
        compose.setContent {
            Row {
                ComesAndGoes(label.value) { BasicText(it, Modifier.size(80.dp, 20.dp)) }
                Box(Modifier.testTag("next").size(20.dp))
            }
        }
        compose.mainClock.advanceTimeBy(100)
        label.value = "Timer"
        val places = List(8) {
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithTag("next").getUnclippedBoundsInRoot().left.value
        }
        assertTrue(places.all { it == 0f || it == 80f } && places.last() == 80f, "$places")
    }

    @Test
    fun film() {
        val moment = mutableStateOf(0)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF284A66), Color(0xFFB0713C))))) {
                    SkipIntroButton(
                        SkipInterval(0.0, 60.0, "intro", "x").takeIf { moment.value == 1 }, false, false, {}, {},
                        Modifier.align(Alignment.BottomStart).padding(24.dp),
                    )
                    Next(moment.value in 1..2, 60.takeIf { moment.value == 2 }, 5.takeIf { moment.value == 1 })
                    if (moment.value == 3) Box(Modifier.align(Alignment.TopEnd).padding(24.dp)) { FilmSuggestionRow(films, {}, {}) }
                    NuvioFloatingPrompt(moment.value == 3, "x", "Harbour Lights", "S1 E4 · Low Tide", 0.6f, "Resume", {}, {}, Modifier.align(Alignment.BottomCenter))
                }
            }
        }
        compose.mainClock.advanceTimeBy(100)
        for (now in 1..4) {
            moment.value = now
            for (frame in 0 until 10) {
                compose.mainClock.advanceTimeBy(64)
                File("build/prompts").apply { mkdirs() }.resolve("$now-$frame.png").outputStream().use {
                    compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }
            compose.mainClock.advanceTimeBy(1_000)
        }
        compose.onNodeWithText("Harbour Lights").assertDoesNotExist()
    }

    private val low = NextEpisodeInfo("s:1:2", 1, 2, "Low Tide", null, null, null, hasAired = true, isWatched = false, unairedMessage = null)

    private val films = List(4) { MetaPreview(id = "$it", type = "movie", name = "Film ${it + 1}", poster = "x") }

    @Composable
    private fun Next(visible: Boolean, question: Int?, countdown: Int? = null) = Box(Modifier.fillMaxSize().padding(24.dp)) {
        NextEpisodeCard(
            nextEpisode = low,
            visible = visible,
            isAutoPlaySearching = false,
            autoPlayCountdownSec = countdown,
            stillWatchingCountdownSec = question,
            blurred = false,
            onPlayNext = {},
            onDismiss = {},
            modifier = Modifier.align(Alignment.BottomEnd).testTag("card"),
        )
    }

    private fun cardWidth() = compose.onNodeWithTag("card").getUnclippedBoundsInRoot().width.value

    /** How many pixels of its middle row are not black. */
    private fun lit(tag: String): Int {
        val pixels = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
        return (0 until pixels.width).count { pixels[it, pixels.height / 2].red > 0.05f }
    }
}
