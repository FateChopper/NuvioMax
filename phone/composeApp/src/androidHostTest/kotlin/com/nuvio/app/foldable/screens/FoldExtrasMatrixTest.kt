package com.nuvio.app.foldable.screens

import com.nuvio.app.foldable.onscreen.Actor
import com.nuvio.app.foldable.onscreen.PeopleShown
import com.nuvio.app.foldable.player.PauseScene
import com.nuvio.app.foldable.player.PauseDetails
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.Alignment
import android.app.Application
import android.util.SizeF
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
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
import com.nuvio.app.features.addons.RawHttpResponse
import com.nuvio.app.features.player.AskedWord
import com.nuvio.app.features.player.PlayerButtonsSheet
import com.nuvio.app.features.player.ScrubTracking
import com.nuvio.app.features.player.Wiktionary
import com.nuvio.app.features.player.WordCard
import com.nuvio.app.foldable.ResumeWidget
import com.nuvio.app.foldable.ResumeWidgetTitle
import com.nuvio.app.foldable.player.FoldListening
import com.nuvio.app.foldable.player.FoldPlayerClock
import com.nuvio.app.foldable.player.FoldPlayerLight
import com.nuvio.app.foldable.player.FoldRemote
import com.nuvio.app.foldable.player.FoldTransportActions
import com.nuvio.app.foldable.player.LocalTent
import com.nuvio.app.foldable.player.TentClock
import com.nuvio.app.foldable.player.TentReach
import com.nuvio.app.navigation.JournalRoute
import com.nuvio.app.features.details.components.WatchOffersSection
import com.nuvio.app.features.tmdb.WatchOffers
import com.nuvio.app.features.tmdb.WatchService
import java.util.Calendar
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
import kotlin.test.assertEquals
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
                val year = Calendar.getInstance().get(Calendar.YEAR).toString()
                scrollTo(year)
                tapText(year)
                advance(1_000)
                settleImages()
                capture("journal-year")
            } finally {
                WatchedRepository.unmarkWatched(watched)
            }
        }
    }

    @Test
    fun watchOffers() = onDevice {
        val names = listOf("Netflix", "Amazon Prime Video with Ads", "Disney Plus", "Crunchyroll", "Pluto TV")
        val offers = WatchOffers(names.mapIndexed { index, name -> WatchService(name, logo = null, isFree = index == 4) }, link = "https://example.com")
        show { Box(Modifier.fillMaxSize().padding(16.dp)) { WatchOffersSection(offers) } }
        advance(300)
        capture("watch-offers")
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

    @Test
    fun pausedEpisode() = onDevice(device.playerWindow) { paused("pause-episode") }

    @Test
    fun pausedEpisodeUpright() = onDevice { paused("pause-episode-upright") }

    @Test
    fun pausedPeople() = onDevice(device.playerWindow) { paused("pause-people", People) }

    @Test
    fun pausedPeopleUpright() = onDevice { paused("pause-people-upright", People) }

    @Test
    fun pausedVoices() = onDevice(device.playerWindow) { paused("pause-voices", People.copy(kind = PeopleShown.Kind.Voices)) }

    /** The picture is a plain box, as large as a wide film would be. */
    private fun FoldWindow.paused(name: String, people: PeopleShown? = null) {
        val minute = 60_000L
        val details = PauseDetails(
            title = "The Long Harbour Night",
            logo = null,
            season = 2,
            episode = 4,
            episodeTitle = "Low Tide",
            description = "With the harbour cut off by the storm, Mara finds the ledger her father hid, and a name in it that nobody was meant to read.",
        )
        show {
            Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
                Box(Modifier.aspectRatio(16f / 9f).background(Color(0xFF6C8AA8)))
                PauseScene(details, 12 * minute, 54 * minute, 1f, 16f / 9f, 32.dp, Modifier.fillMaxSize(), people)
            }
        }
        advance(1_500)
        capture(name)
        for (text in listOf("Low Tide", "42 min left", "With the harbour")) {
            assertTrue(compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty(), text)
        }
        if (people != null) {
            val name = compose.onAllNodesWithText(people.people.first().name, substring = true)[0].fetchSemanticsNode()
            assertEquals(name.size.height.toFloat(), name.boundsInRoot.height, 1f)
        }
        // Whole, within the black below the picture as well.
        val last = compose.onAllNodesWithText("42 min left", substring = true)[0].fetchSemanticsNode()
        assertEquals(last.size.height.toFloat(), last.boundsInRoot.height, 1f)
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

    /** The cover of a phone that was folded while an episode played. */
    @Test
    fun remote() = onDevice(device.playerWindow) { remote("fold-remote") }

    @Test
    fun remoteUpright() = onDevice { remote("fold-remote-upright") }

    private fun FoldWindow.remote(name: String) {
        val minute = 60_000L
        show {
            AppEnvironment {
                val art = fixtures.episodes(Series).first().thumbnail
                FoldPlayerLight(art) {
                    FoldListening(shown = true) {
                        FoldRemote(
                            title = "The Long Harbour Night",
                            episode = "Low Tide",
                            art = art,
                            playing = true,
                            loading = false,
                            clock = FoldPlayerClock({ 12 * minute }, { 20 * minute }, 54 * minute),
                            chapters = emptyList(),
                            transport = FoldTransportActions({}, {}, {}),
                            scrub = ScrubTracking(mutableStateOf({}), mutableStateOf({}), mutableStateOf({ 12 * minute })),
                            remaining = false,
                            onRemainingClick = {},
                            onNext = {},
                            onWatch = {},
                        )
                    }
                }
            }
        }
        advance(1_000)
        settleImages()
        advance(700)
        capture(name)
        assertTrue(hasText("Watch here"))
        assertTrue(hasText("Next episode"))
    }

    @Test
    fun word() = onDevice(device.playerWindow) {
        val page = """{"en":[{"partOfSpeech":"Noun","language":"English","definitions":[{"definition":"A sheltered place where ships can <b>anchor</b>.","parsedExamples":[{"example":"The city has an excellent natural harbour."}]},{"definition":"Any place of shelter."}]},{"partOfSpeech":"Verb","language":"English","definitions":[{"definition":"To provide a refuge for someone."}]}]}"""
        val dictionary = Wiktionary { RawHttpResponse(status = 200, statusText = "", url = it, body = page, headers = emptyMap()) }
        show { AppEnvironment { Box(Modifier.fillMaxSize().background(Color(0xFF17181C))) { WordCard(AskedWord("harbour", "Meet me at the harbour.", "en", resumes = true), dictionary) } } }
        advance(1_000)
        capture("word-card")
        assertTrue(hasText("1. A sheltered place where ships can anchor."))
        assertTrue(hasText("Translate the line"))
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

/** Invented, and without photos. */
private val People = PeopleShown(
    PeopleShown.Kind.OnScreen,
    listOf(
        Actor("Ines Vallgren", "Mara"), Actor("Tobias Okonkwo-Lindqvist", "Harbour Master Emil Sund"), Actor("Pia Moreau"),
        Actor("Jonas Weld", "Father"), Actor("Aino Rask", "Ferry pilot"), Actor("Sam Idris", "Radio voice"),
    ),
)
