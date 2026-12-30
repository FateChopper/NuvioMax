package com.nuvio.app.features.player

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.player.skip.NextEpisodeInfo
import com.nuvio.app.features.player.skip.SkipInterval
import com.nuvio.app.foldable.dock.FoldDockSide
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The prompts between back and the lock of a narrow lower half, in languages with long words. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class TabletopPromptsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test @Config(qualifiers = "el-w412dp-h915dp-xhdpi")
    fun `skip in Greek on a Flip`() = skipIsWhole(412, "el-412")

    @Test @Config(qualifiers = "bg-w412dp-h915dp-xhdpi")
    fun `skip in Bulgarian on a Flip`() = skipIsWhole(412, "bg-412")

    @Test @Config(qualifiers = "ru-w360dp-h780dp-xhdpi")
    fun `skip in Russian on a narrow Flip`() = skipIsWhole(360, "ru-360")

    @Test @Config(qualifiers = "el-w412dp-h915dp-xhdpi")
    fun `the question in Greek on a Flip`() = questionIsWhole(412, "el-412")

    @Test @Config(qualifiers = "el-w360dp-h780dp-xhdpi")
    fun `the question in Greek on a narrow Flip`() = questionIsWhole(360, "el-360")

    @Test @Config(qualifiers = "de-w360dp-h780dp-xhdpi")
    fun `the question in German on a narrow Flip`() = questionIsWhole(360, "de-360")

    @Test @Config(qualifiers = "w760dp-h900dp-xhdpi")
    fun `the question on a Pixel Fold stands alone`() {
        show(760, skip = true, question = true)
        assertEquals(PromptRoom.Title, room)
        picture("question-with-skip-760")
        val (left, right) = widest()
        assertTrue(left >= 92f && right <= 760f - 92f, "It reaches from $left to $right")
    }

    @Test @Config(qualifiers = "el-w360dp-h780dp-xhdpi")
    fun `the question keeps its shape while it leaves`() {
        show(360, question = true)
        val before = widest()
        compose.mainClock.autoAdvance = false
        countdown = null
        repeat(4) { compose.mainClock.advanceTimeByFrame() }
        assertEquals(before, widest())
    }

    /** With subtitles over them the narrow controls have no room for Skip above the card. */
    @Test @Config(qualifiers = "w360dp-h878dp-xhdpi")
    fun `the next episode wins over skip in a low narrow half`() {
        show(360, skip = true, next = true, height = 334)
        assertEquals(1, compose.onAllNodesWithText("Next episode").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Skip intro").fetchSemanticsNodes().size)
    }

    private fun skipIsWhole(width: Int, name: String) {
        show(width, skip = true, postCredits = true)
        picture("skip-$name")
        val (left, right) = widest()
        val beside = if (width < 412) 20f else 80f // a narrow window has no buttons at its sides
        assertTrue(left >= beside && right <= width - beside, "It reaches from $left to $right")
        assertNoneCut()
    }

    private fun questionIsWhole(width: Int, name: String) {
        show(width, question = true)
        picture("question-$name")
        assertNoneCut()
    }

    private var room = PromptRoom.None
    private var countdown by mutableStateOf<Int?>(null)

    private fun show(width: Int, skip: Boolean = false, postCredits: Boolean = false, question: Boolean = false, next: Boolean = false, height: Int = 440) {
        countdown = if (question) 60 else null
        compose.setContent {
            NuvioTheme {
                Box(Modifier.size(width.dp, height.dp).background(Color(0xFF284A66))) {
                    var taken by remember { mutableStateOf(PromptRoom.None) }
                    room = taken
                    PlayerPrompts(
                        tabletop = true,
                        onRoom = { taken = it },
                        playerControlsLocked = false,
                        hand = FoldDockSide.Bottom,
                        metrics = PlayerLayoutMetrics.fromWidth(width.dp),
                        initialLoadCompleted = true,
                        pausedOverlayVisible = false,
                        activeSkipInterval = SkipInterval(0.0, 60.0, if (postCredits) "outro" else "intro", "x").takeIf { skip },
                        skipsToPostCredits = postCredits,
                        skipIntervalDismissed = false,
                        controlsVisible = true,
                        onSkipInterval = {},
                        onDismissSkipInterval = {},
                        sliderEdgePadding = 20.dp,
                        overlayBottomPadding = 0.dp,
                        isSeries = true,
                        nextEpisodeInfo = NextEpisodeInfo(
                            videoId = "series:1:2", season = 1, episode = 2, title = "The long way home over the hinge", thumbnail = null, overview = null,
                            released = null, hasAired = true, isWatched = false, unairedMessage = null,
                        ),
                        showNextEpisodeCard = next,
                        nextEpisodeAutoPlaySearching = false,
                        nextEpisodeAutoPlayCountdown = null,
                        blurUnwatchedEpisodes = false,
                        onPlayNextEpisode = {},
                        onDismissNextEpisode = {},
                        stillWatchingCountdown = countdown,
                        onContinueStillWatching = {},
                        onExitStillWatching = {},
                    )
                }
            }
        }
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
    }

    /** From where to where the buttons reach, in dp. */
    private fun widest(): Pair<Float, Float> {
        val taps = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).fetchSemanticsNodes().map { it.boundsInRoot }
        return taps.minOf { it.left } / 2f to taps.maxOf { it.right } / 2f
    }

    /** The episode's own title may be cut, everything the app itself says may not, and no word breaks in two. */
    private fun assertNoneCut() {
        val texts = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()
        for (node in texts) {
            val layout = mutableListOf<TextLayoutResult>().also { node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) }.single()
            val text = layout.layoutInput.text.text
            if ("hinge" in text) continue
            assertTrue(!layout.multiParagraph.didExceedMaxLines && (0 until layout.lineCount).none(layout::isLineEllipsized), "\"$text\" is cut")
            for (line in 0 until layout.lineCount - 1) {
                val end = layout.getLineEnd(line)
                assertTrue(text[end - 1].isWhitespace() || text[end - 1] == '-', "\"$text\" breaks inside a word")
            }
        }
    }

    private fun picture(name: String) = File("build/prompts").apply { mkdirs() }.resolve("$name.png").outputStream().use {
        compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
    }
}
