package com.nuvio.app.features.player

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import com.nuvio.app.features.player.skip.SkipInterval
import org.robolectric.annotation.GraphicsMode
import java.io.File
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.foldable.dock.FoldDockSide
import com.nuvio.app.features.player.skip.NextEpisodeInfo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w640dp-h360dp-land")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlayerNextEpisodeTransitionTest {
    @get:Rule
    val compose = createComposeRule()

    private val searching = mutableStateOf(false)
    private val countdown = mutableStateOf<Int?>(null)
    private val position = mutableStateOf(30_000L)
    private val locked = mutableStateOf(false)
    private val error = mutableStateOf<String?>(null)
    private val interval = mutableStateOf<SkipInterval?>(null)
    private var dismissals = 0

    @Test
    fun earlyNextEpisodeRequestShowsSearchAndCountdownUntilPlaybackStarts() {
        showOverlays()
        compose.onNodeWithText("Next episode").assertDoesNotExist()

        compose.runOnIdle { searching.value = true }
        compose.onNodeWithText("Finding source…").assertIsDisplayed()
        compose.runOnIdle { position.value = 31_000L }
        compose.onNodeWithText("Finding source…").assertIsDisplayed()

        compose.runOnIdle {
            searching.value = false
            countdown.value = 3
        }
        compose.onNodeWithText("Playing in 3s…").assertIsDisplayed()
        compose.runOnIdle { countdown.value = 2 }
        compose.onNodeWithText("Playing in 2s…").assertIsDisplayed()
        compose.runOnIdle { countdown.value = 1 }
        compose.onNodeWithText("Playing in 1s…").assertIsDisplayed()

        compose.runOnIdle { countdown.value = null }
        compose.onNodeWithText("Next episode").assertDoesNotExist()
    }

    @Test
    fun earlyNextEpisodeSearchCanBeDismissed() {
        searching.value = true
        showOverlays()

        compose.onNodeWithText("Next episode").performSemanticsAction(SemanticsActions.Dismiss) { it() }

        compose.onNodeWithText("Next episode").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, dismissals) }
    }

    @Test
    fun `an error comes in part by part and keeps its words while it leaves`() {
        compose.mainClock.autoAdvance = false
        showOverlays()
        compose.mainClock.advanceTimeBy(500)
        error.value = "The file is gone."
        film("error")
        compose.onNodeWithText("The file is gone.").assertIsDisplayed()
        error.value = null
        repeat(4) { compose.mainClock.advanceTimeByFrame() }
        compose.onNodeWithText("The file is gone.").assertExists()
        compose.onNodeWithText("Go back").assertIsNotEnabled()
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithText("The file is gone.").assertDoesNotExist()
    }

    @Test
    fun `locking lets the skip button leave and the lock come in`() {
        compose.mainClock.autoAdvance = false
        interval.value = SkipInterval(0.0, 60.0, "intro", "x")
        showOverlays()
        compose.mainClock.advanceTimeBy(1_500)
        compose.onNodeWithText("Skip intro", ignoreCase = true).assertIsDisplayed()
        locked.value = true
        repeat(4) { compose.mainClock.advanceTimeByFrame() }
        compose.onNodeWithText("Skip intro", ignoreCase = true).assertExists()
        film("lock")
        compose.onNodeWithText("Skip intro", ignoreCase = true).assertDoesNotExist()
        compose.onNodeWithText("Tap to unlock").assertIsDisplayed()
        locked.value = false
        film("unlock")
        compose.onNodeWithText("Skip intro", ignoreCase = true).assertIsDisplayed()
    }

    private fun film(name: String) = repeat(12) { frame ->
        compose.mainClock.advanceTimeBy(48)
        File("build/prompts").apply { mkdirs() }.resolve("$name-${10 + frame}.png").outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun showOverlays() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.size(640.dp, 360.dp).background(Color(0xFF284A66))) {
                    PlayerPlaybackOverlays(
                        playerControlsLocked = locked.value,
                        useLegacyLayout = false,
                        lockedOverlayVisible = locked.value,
                        playbackSnapshot = PlayerPlaybackSnapshot(isLoading = false, positionMs = position.value, durationMs = 3_600_000L),
                        displayedPositionMs = { position.value },
                        metrics = PlayerLayoutMetrics.fromWidth(640.dp),
                        horizontalSafePadding = 0.dp,
                        onUnlock = {},
                        showOpeningOverlay = false,
                        backdropArtwork = null,
                        title = "Series",
                        onBackWithProgress = {},
                        currentGestureFeedback = null,
                        renderedGestureFeedback = null,
                        errorMessage = error.value,
                        onDismissError = {},
                    )
                    PlayerPrompts(
                        playerControlsLocked = locked.value,
                        hand = FoldDockSide.Bottom,
                        metrics = PlayerLayoutMetrics.fromWidth(640.dp),
                        initialLoadCompleted = true,
                        pausedOverlayVisible = false,
                        activeSkipInterval = interval.value,
                        skipsToPostCredits = false,
                        skipIntervalDismissed = false,
                        controlsVisible = true,
                        onSkipInterval = {},
                        onDismissSkipInterval = {},
                        sliderEdgePadding = 20.dp,
                        overlayBottomPadding = 84.dp,
                        isSeries = true,
                        nextEpisodeInfo = NextEpisodeInfo(
                            videoId = "series:1:2", season = 1, episode = 2,
                            title = "Next episode", thumbnail = null, overview = null,
                            released = null, hasAired = true, isWatched = false, unairedMessage = null,
                        ),
                        showNextEpisodeCard = false,
                        nextEpisodeAutoPlaySearching = searching.value,
                        nextEpisodeAutoPlayCountdown = countdown.value,
                        blurUnwatchedEpisodes = false,
                        onPlayNextEpisode = {},
                        onDismissNextEpisode = {
                            dismissals++
                            searching.value = false
                            countdown.value = null
                        },
                        stillWatchingCountdown = null,
                        onContinueStillWatching = {},
                        onExitStillWatching = {},
                    )
                }
            }
        }
    }
}
