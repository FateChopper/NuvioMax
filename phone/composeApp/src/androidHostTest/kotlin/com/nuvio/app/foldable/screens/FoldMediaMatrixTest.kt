package com.nuvio.app.foldable.screens

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText as hasTextMatcher
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.window.layout.FoldingFeature.Orientation
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
import com.nuvio.app.features.addons.RawHttpResponse
import com.nuvio.app.features.cloud.CloudLibraryFile
import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.cloud.CloudLibraryItemType
import com.nuvio.app.features.cloud.CloudLibraryProviderState
import com.nuvio.app.features.cloud.CloudLibraryRepository
import com.nuvio.app.features.cloud.CloudLibraryUiState
import com.nuvio.app.features.debrid.DebridProviders
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.DebridSettingsStorage
import com.nuvio.app.features.media.ArchiveCatalog
import com.nuvio.app.features.media.AudioCollection
import com.nuvio.app.features.media.AudioKind
import com.nuvio.app.features.media.AudioPlayer
import com.nuvio.app.features.media.AudioQueue
import com.nuvio.app.features.media.AudioTrack
import com.nuvio.app.features.media.AudiusCatalog
import com.nuvio.app.features.media.EclipseAddons
import com.nuvio.app.features.media.MediaCatalog
import com.nuvio.app.features.media.MediaRepository
import com.nuvio.app.features.media.MediaSection
import com.nuvio.app.features.media.SavedPage
import com.nuvio.app.features.media.SleepTimer
import com.nuvio.app.features.media.YouTubeSongs
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.foldable.FoldProfileStorage
import com.nuvio.app.navigation.AudioCollectionRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The Media tab on every window: its three sections, a book with its chapters, and the audio player. Made-up titles only. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [32], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FoldMediaMatrixTest(private val device: FoldDevice) {
    @get:Rule
    val publisher = WindowLayoutInfoPublisherRule()

    @get:Rule
    val compose = createEmptyComposeRule()

    private val profile get() = ProfileRepository.activeProfileId

    @Before
    fun start() {
        FoldProfileStorage.initialize(RuntimeEnvironment.getApplication())
        MediaCatalog.archive = ArchiveCatalog("https://archive.test") { url -> if ("/metadata/" in url) Chapters else Books }
        MediaCatalog.audius = AudiusCatalog("https://audius.test") { url -> if ("/search" in url) FoundSongs else Songs }
        MediaCatalog.youTube = YouTubeSongs { url ->
            val words = url.substringAfter("search_query=").substringBefore('&').replace("%20", " ")
            val videos = listOf("Tidal $words" to "aaaaaaaaaaa", "Second Song" to "bbbbbbbbbbb", "Third Song" to "ccccccccccc").joinToString(",") { (title, id) ->
                """{"videoRenderer":{"videoId":"$id","title":{"simpleText":"$title"},"ownerText":{"simpleText":"Mira Vale"},"lengthText":{"simpleText":"3:07"}}}"""
            }
            """<script>var ytInitialData = {"a":[$videos]};</script>"""
        }
        MediaCatalog.forget()
        MediaRepository.forgetProfile(profile)
        MediaRepository.activate(profile)
    }

    @After
    fun stop() {
        AudioPlayer.stop()
        MediaRepository.forgetProfile(profile)
        MediaRepository.clearLocalState()
        MediaCatalog.archive = ArchiveCatalog()
        MediaCatalog.audius = AudiusCatalog()
        MediaCatalog.addons = EclipseAddons()
        MediaCatalog.youTube = YouTubeSongs()
        MediaCatalog.forget()
    }

    private fun onDevice(block: FoldWindow.() -> Unit) = FoldWindow(compose, publisher, device, device.window).use(block)

    @Test
    fun music() = onDevice {
        showApp(tab = Media)
        assertTrue(hasText("Paper Lanterns"))
        capture("media-music")
        if (device.window.hinge == Orientation.VERTICAL) assertClearOfHinge("Paper Lanterns", "Slow Tide")
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("harbour")
        advance(1_500)
        assertTrue(hasText("Tidal harbour"))
        assertFalse(hasText("Slow Tide"))
        scrollTo("Harbour Lights")
        capture("media-music-search")
    }

    /** An addon is added by its address, shows its list, answers a search beside the free songs, and goes again. */
    @Test
    fun addons() = onDevice {
        MediaCatalog.addons = EclipseAddons { url ->
            val body = when {
                "/manifest.json" in url -> Manifest
                "/catalog/" in url -> """{"items":[{"id":"1","type":"track","title":"Foghorn","artist":"Pier Nine","durationMs":190000},{"id":"2","type":"album","title":"Tide Tables","artist":"Pier Nine"}]}"""
                else -> """{"tracks":[{"id":"3","title":"Harbour Bells","artist":"Pier Nine","duration":201}]}"""
            }
            RawHttpResponse(if ("pier.test" in url) 200 else 404, "", url, body, emptyMap())
        }
        showApp(tab = Media)
        scrollTo("Addons")
        tapText("Addons")
        advance(1_500)
        scrollTo("Add an addon")
        capture("media-addons-none")
        tapText("Add an addon")
        advance(1_500)
        compose.onNode(hasSetTextAction() and hasTextMatcher("Addon address")).performTextInput("nothing.test")
        advance(300)
        tapText("Add")
        advance(1_500)
        assertTrue(hasText("There is no music addon at this address."))
        capture("media-addon-add")
        compose.onNode(hasSetTextAction() and hasTextMatcher("nothing.test")).performTextReplacement("https://pier.test/manifest.json")
        advance(300)
        tapText("Add")
        advance(2_000)
        scrollTo("Foghorn")
        capture("media-addons")
        scrollTo("Pier Nine Radio")
        tapText("Pier Nine Radio")
        advance(1_500)
        assertTrue(hasText("Quality"))
        capture("media-addon-settings")
        tapText("Low")
        advance(300)
        assertEquals("low", MediaRepository.library.value.addons.single().settings.single().value)
        tapText("Remove Pier Nine Radio")
        advance(1_500)
        assertTrue(MediaRepository.library.value.addons.isEmpty())
        assertFalse(hasText("Foghorn"))
    }

    /** YouTube's songs are in our own lists, and play on our own screen. */
    @Test
    fun youTubeSongs() = onDevice {
        showApp(tab = Media)
        // The upper one is the section.
        val chips = compose.onAllNodes(hasTextMatcher("YouTube"))
        val lower = chips.fetchSemanticsNodes().withIndex().maxBy { it.value.boundsInWindow.top }.index
        chips[lower].performClick()
        advance(1_500)
        assertTrue(hasText("Tidal Pop songs"))
        capture("media-music-youtube")
        tapText("Tidal Pop songs")
        advance(1_500)
        assertTrue(hasText("Second Song"))
        assertTrue(compose.onAllNodes(hasContentDescription("Next")).fetchSemanticsNodes().isNotEmpty())
        capture("media-song-video")
    }

    @Test
    fun youTube() {
        MediaRepository.show(MediaSection.YouTube)
        MediaRepository.toggle(SavedPage("https://m.youtube.com/@kites", "Kites and Cliffs"))
        MediaRepository.toggle(SavedPage("https://m.youtube.com/watch?v=abcdefghijk", "How a lighthouse lens is cleaned, from start to finish"))
        onDevice {
            showApp(tab = Media)
            capture("media-youtube")
            assertTrue(hasText("Browse YouTube"))
        }
    }

    @Test
    fun streams() {
        MediaRepository.show(MediaSection.Streams)
        MediaRepository.toggle(SavedPage("https://m.twitch.tv/harbour_radio", "Harbour Radio"))
        onDevice {
            showApp(tab = Media)
            assertTrue(hasText("See who is live on Twitch"))
            capture("media-streams")
            scrollTo("Harbour Radio")
        }
    }

    @Test
    fun audiobooks() {
        MediaRepository.show(MediaSection.Audiobooks)
        MediaRepository.saveProgress(Book, chapter = 1, positionMs = 754_000, chapters = 5)
        MediaRepository.toggle(Book)
        onDevice {
            showApp(tab = Media)
            assertTrue(hasText("Continue listening"))
            assertTrue(hasText("Chapter 2 of 5 · 12:34"))
            capture("media-audiobooks")
        }
    }

    @Test
    fun book() {
        MediaRepository.saveProgress(Book, chapter = 1, positionMs = 754_000, chapters = 5)
        onDevice {
            showApp(route = AudioCollectionRoute(Book))
            assertTrue(hasText("Resume"))
            assertTrue(hasText("The Tower"))
            capture("media-book")
            if (device.window.hinge == Orientation.VERTICAL) assertClearOfHinge("The Tower", "The Keeper")
        }
    }

    @Test
    fun playlist() {
        MediaRepository.createPlaylist("Sunday morning", AudioTrack("a", "Paper Lanterns", "Mira Vale", "https://audius.test/a", durationMs = 180_000))
        val playlist = MediaRepository.library.value.playlists.single()
        MediaRepository.addToPlaylist(playlist.id, AudioTrack("b", "Slow Tide", "The Quiet Pier", "https://audius.test/b", durationMs = 187_000))
        onDevice {
            showApp(route = AudioCollectionRoute(MediaRepository.library.value.playlists.single().collection))
            assertTrue(hasText("Slow Tide"))
            capture("media-playlist")
        }
    }

    @Test
    fun cloud() = onDevice {
        showApp(tab = Media)
        // The chips are a list of their own, inside that of the page.
        compose.mainClock.autoAdvance = true
        compose.onAllNodes(hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)).onLast().performScrollToNode(hasTextMatcher("My cloud"))
        compose.mainClock.autoAdvance = false
        tapText("My cloud")
        advance(1_500)
        assertTrue(hasText("Connect account"))
        capture("media-cloud")
    }

    /** With an account, the tab starts with what is in the cloud, and a free book the cloud has plays from there. */
    @Test
    fun ownCloud() {
        MediaRepository.sentToCloud(Book)
        withCloud(
            cloudItem("1", "Mira Vale - Paper Lanterns (2019) [FLAC]", "01 Copper Sky.flac", "02 Slow Tide.flac"),
            cloudItem("2", "Kestrel - Harbour Lights.mp3", "Kestrel - Harbour Lights.mp3"),
            cloudItem("3", "lamp", "0.mp3", "1.mp3"),
        ) {
            onDevice {
                showApp(tab = Media)
                assertTrue(hasText("Paper Lanterns (2019)"))
                capture("media-own-cloud")
                scrollTo("Free audiobooks and concerts through my cloud")
                scrollTo("Search songs and artists")
                compose.onAllNodes(hasSetTextAction())[0].performTextInput("harbour")
                advance(1_500)
                scrollTo("Free full songs from Audius")
                capture("media-own-cloud-search")
            }
        }
    }

    @Test
    fun bookFromCloud() = withCloud(cloudItem("3", "lamp", "0.mp3", "1.mp3")) {
        onDevice {
            showApp(route = AudioCollectionRoute(Book))
            assertTrue(hasText("Plays from Torbox"))
            capture("media-book-cloud")
        }
    }

    @Test
    fun bookToCloud() = withCloud {
        onDevice {
            showApp(route = AudioCollectionRoute(Book))
            assertTrue(hasText("Save to Torbox"))
            capture("media-book-to-cloud")
        }
    }

    private fun cloudItem(id: String, name: String, vararg files: String) = CloudLibraryItem(
        "torbox", "Torbox", id, CloudLibraryItemType.Torrent, name, files = files.mapIndexed { index, file -> CloudLibraryFile("$index", file, playable = false) },
    )

    /** Pretends that a TorBox account is connected and holds [items]. */
    private fun withCloud(vararg items: CloudLibraryItem, block: () -> Unit) {
        DebridSettingsStorage.initialize(RuntimeEnvironment.getApplication())
        DebridSettingsRepository.setTorboxApiKey("test")
        try {
            CloudLibraryRepository.ensureLoaded()
            // Nobody answers here, after which it does not ask again by itself.
            runBlocking { withTimeout(60_000) { CloudLibraryRepository.uiState.first { it.isLoaded && !it.isRefreshing && it.providers.isNotEmpty() } } }
            CloudLibraryRepository.javaClass.getDeclaredField("_uiState").apply { isAccessible = true }.get(CloudLibraryRepository).let {
                @Suppress("UNCHECKED_CAST")
                (it as MutableStateFlow<CloudLibraryUiState>).value =
                    CloudLibraryUiState(isLoaded = true, providers = listOf(CloudLibraryProviderState(DebridProviders.Torbox, items = items.toList())))
            }
            block()
        } finally {
            DebridSettingsRepository.setTorboxApiKey("")
            CloudLibraryRepository.ensureLoaded()
        }
    }

    /** Without its service the player stays silent, but the bar and the sheet show all of it. */
    @Test
    fun player() = onDevice {
        showApp()
        val chapters = List(5) { AudioTrack("c$it", "A chapter by the sea ${it + 1}", "E. Marsh", "https://archive.test/$it.mp3", durationMs = 1_800_000) }
        AudioPlayer.play(AudioQueue(chapters, Book), index = 1)
        AudioPlayer.onPlayback(playing = true, loading = false, durationMs = 1_800_000)
        AudioPlayer.setSleep(SleepTimer.EndOfTrack)
        advance(1_500)
        assertTrue(hasText("A chapter by the sea 2"))
        capture("media-bar")
        tapText("A chapter by the sea 2")
        advance(1_500)
        assertTrue(compose.onAllNodes(hasContentDescription("Pause")).fetchSemanticsNodes().isNotEmpty())
        capture("media-player")
        // A phone on its side has no room for it without scrolling.
        if (device != FoldDevice.PhoneLandscape) assertTrue(hasText("End of chapter"))
    }

    companion object {
        private const val Media = "Media"
        private const val Manifest = """{"id":"test.pier","name":"Pier Nine Radio","version":"1.0.0","description":"Songs by the sea.","resources":["search","stream","catalog"],
            "catalogs":[{"id":"top","type":"track","name":"New from the pier"}],
            "settings":[{"key":"quality","type":"select","label":"Quality","default":"high","options":[{"value":"high","label":"High"},{"value":"low","label":"Low"}]}]}"""
        private val Book = AudioCollection("lamp", AudioKind.Book, "The Lamp Keeper", "E. Marsh", durationMs = 18_000_000)

        @JvmStatic
        @Parameters(name = "{0}")
        fun devices() = FoldDevice.matrix

        private fun song(id: Int, title: String, artist: String) =
            """{"id":"s$id","title":"$title","duration":${180 + id * 7},"user":{"name":"$artist"}}"""

        private val Songs = listOf(
            "Paper Lanterns" to "Mira Vale", "Slow Tide" to "The Quiet Pier", "Copper Sky" to "Juno Hart", "Night Tram" to "Lowlight",
            "A Very Long Title About Walking Home In The Rain" to "Orchard & Sons", "Glasshouse" to "Mira Vale", "Small Hours" to "Kestrel",
            "Northbound" to "Lowlight", "Salt" to "The Quiet Pier", "Embers" to "Juno Hart",
        ).mapIndexed { index, (title, artist) -> song(index, title, artist) }.joinToString(",", """{"data":[""", "]}")

        private val FoundSongs = """{"data":[${song(1, "Harbour Lights", "Kestrel")}]}"""

        private val Books = listOf(
            "The Lamp Keeper" to "E. Marsh", "Letters from the Island" to "T. Alder", "The Clockmaker's Daughter and Other Stories" to "Various",
            "A Winter Garden" to "R. Thorne", "The Red Kite" to "E. Marsh", "Tales of the Low Country" to "H. Brook",
        ).withIndex().joinToString(",", """{"response":{"docs":[""", "]}}") { (index, book) ->
            """{"identifier":"b$index","title":"${book.first}","creator":"${book.second}","runtime":"${index + 3}:12:14"}"""
        }

        private val Chapters = listOf("The Tower", "The Keeper", "Storm Glass", "The Boat", "Morning").withIndex()
            .joinToString(",", """{"result":[""", "]}") { (index, title) ->
                """{"name":"$index.mp3","format":"VBR MP3","title":"${index + 1} - $title","track":"${index + 1}/5","length":"${1500 + index * 61}"}"""
            }
    }
}
