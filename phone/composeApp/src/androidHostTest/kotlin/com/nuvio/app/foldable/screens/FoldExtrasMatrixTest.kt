package com.nuvio.app.foldable.screens

import android.app.Application
import android.util.SizeF
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
import com.nuvio.app.AppEnvironment
import com.nuvio.app.features.livetv.LiveTvRepository
import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.player.PlayerButtonsSheet
import com.nuvio.app.foldable.ResumeWidget
import com.nuvio.app.foldable.ResumeWidgetTitle
import com.nuvio.app.foldable.player.LocalTent
import com.nuvio.app.foldable.player.TentClock
import com.nuvio.app.foldable.player.TentReach
import com.nuvio.app.navigation.JournalRoute
import com.nuvio.app.navigation.LiveTvPlaylistsRoute
import com.nuvio.app.navigation.LiveTvWallRoute
import com.nuvio.app.navigation.TitlePickerRoute
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertTrue

/** The pages that came from other forks: watch history, the title picker, live channels side by side and the widget. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [32], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FoldExtrasMatrixTest(private val device: FoldDevice) {
    @get:Rule
    val publisher = WindowLayoutInfoPublisherRule()

    @get:Rule
    val compose = createEmptyComposeRule()

    private val liveTv = FixtureLiveTv()

    @Before
    fun start() = liveTv.start()

    @After
    fun stop() = liveTv.stop()

    private fun onDevice(window: DeviceWindow = device.window, block: FoldWindow.() -> Unit) =
        FoldWindow(compose, publisher, device, window).use(block)

    @Test
    fun journal() {
        val now = System.currentTimeMillis()
        val watched = fixtures.libraryItems().flatMapIndexed { index, item ->
            List(if (item.type == "series") 5 else 1) { episode ->
                WatchedItem(
                    id = item.id,
                    type = item.type,
                    name = item.name,
                    poster = item.poster,
                    season = 1.takeIf { item.type == "series" },
                    episode = (episode + 1).takeIf { item.type == "series" },
                    markedAtEpochMs = now - (index * 19L + episode) * DayMs,
                )
            }
        }
        onDevice {
            showApp(route = JournalRoute())
            capture("journal-empty")
            WatchedRepository.markWatched(watched)
            try {
                advance(1_000)
                capture("journal")
            } finally {
                WatchedRepository.unmarkWatched(watched)
            }
        }
    }

    @Test
    fun titlePicker() = onDevice {
        showApp(route = TitlePickerRoute())
        capture("title-picker")
    }

    @Test
    fun liveWall() {
        liveTv.addPlaylist()
        onDevice {
            showApp(route = LiveTvWallRoute())
            capture("live-wall-empty")
            assertTrue(hasText("Add a channel"))
            tapText("Add a channel")
            assertTrue(hasText("Harbour News"))
            capture("live-wall-picker")
        }
        LiveTvRepository.setWall(LiveTvRepository.state.value.channels.take(3).map { it.id })
        onDevice {
            showApp(route = LiveTvWallRoute())
            capture("live-wall")
            assertClearOfHinge("Harbour News", "Northlight One", "Northlight Two")
        }
    }

    @Test
    fun programmes() {
        liveTv.addPlaylist()
        onDevice {
            showApp(tab = "Live TV")
            compose.onAllNodes(hasContentDescription("What is on Harbour News later"))[0].performClick()
            advance(1_000)
            capture("live-programmes")
        }
    }

    @Test
    fun signIn() = onDevice {
        // Under Robolectric any text field in a dialog on a narrow flat window, even a bare one, lays out for ever.
        if (device.widthDp < 700) return@onDevice
        showApp(route = LiveTvPlaylistsRoute())
        tapText("Sign in at a provider")
        capture("live-sign-in")
    }

    @Test
    fun playerButtons() = onDevice {
        show { PlayerButtonsSheet(onDismiss = {}) }
        advance(1_500)
        capture("player-buttons")
        assertTrue(hasText("Player buttons"))
        assertTrue(hasText("Usual order"))
    }

    @Test
    fun tentClock() = onDevice(device.playerWindow) {
        val minute = 60_000L
        show {
            Box(Modifier.fillMaxSize().background(Color(0xFF34506B))) {
                TentClock("The Long Harbour Night", "Low Tide", positionMs = 12 * minute, durationMs = 54 * minute, speed = 1f, modifier = Modifier.fillMaxSize())
            }
        }
        advance(500)
        capture("tent-clock")
        assertTrue(compose.onAllNodesWithText("42 min left", substring = true).fetchSemanticsNodes().isNotEmpty())
    }

    /** The larger controls of a phone that stands as a tent. */
    @Test
    fun tentPlayer() = onDevice(device.playerWindow) {
        show {
            AppEnvironment {
                CompositionLocalProvider(LocalTent provides true) { TentReach { SeriesPlayer(fixtures.episodes(Series)) } }
            }
        }
        advance(1_000)
        settleImages()
        advance(700)
        capture("tent-player")
    }

    @Test
    fun widget() = onDevice {
        val titles = List(5) {
            ResumeWidgetTitle("The Long Harbour Night", "S1 E${it + 1} · Low Tide", progress = it * 0.2f, deepLink = "nuvio://meta?type=series&id=$it")
        }
        show {
            Box(Modifier.fillMaxSize().background(Color(0xFF5A7D9A)).padding(16.dp)) {
                AndroidView(
                    modifier = Modifier.size(320.dp, 220.dp),
                    factory = { context ->
                        FrameLayout(context).apply {
                            addView(ResumeWidget.draw(context, titles, emptyList(), SizeF(320f, 220f)).apply(context, this))
                        }
                    },
                )
            }
        }
        advance(300)
        capture("widget")
    }

    companion object {
        private const val Series = "fx-s1"
        private const val DayMs = 24L * 60 * 60 * 1000

        @JvmStatic
        @Parameters(name = "{0}")
        fun devices(): List<Array<Any>> =
            listOf(FoldDevice.FoldCover, FoldDevice.FoldInnerFlat, FoldDevice.FoldInnerTabletop).map { arrayOf(it) }
    }
}
