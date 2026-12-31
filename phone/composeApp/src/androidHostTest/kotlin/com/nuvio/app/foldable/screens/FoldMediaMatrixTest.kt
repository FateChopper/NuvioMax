package com.nuvio.app.foldable.screens

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText as hasTextMatcher
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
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
import com.nuvio.app.features.p2p.P2pSettingsRepository
import com.nuvio.app.features.media.AppleCatalog
import com.nuvio.app.features.media.ArchiveCatalog
import com.nuvio.app.features.media.AudioCollection
import com.nuvio.app.features.media.AudioKind
import com.nuvio.app.features.media.AudioPlayer
import com.nuvio.app.features.media.AudioQueue
import com.nuvio.app.features.media.AudioTrack
import com.nuvio.app.features.media.AudiusCatalog
import com.nuvio.app.features.media.EclipseAddons
import com.nuvio.app.features.media.LyricsCatalog
import com.nuvio.app.features.media.DiscoveryCatalog
import com.nuvio.app.features.media.MediaCatalog
import com.nuvio.app.features.media.MediaRepository
import com.nuvio.app.features.media.MediaSection
import com.nuvio.app.features.media.PodcastFeeds
import com.nuvio.app.features.media.RadioCatalog
import com.nuvio.app.features.media.Repeat
import com.nuvio.app.features.media.SavedPage
import com.nuvio.app.features.media.SleepTimer
import com.nuvio.app.features.media.OpenAudioCatalog
import com.nuvio.app.features.media.OpenverseCatalog
import com.nuvio.app.features.media.SongStart
import com.nuvio.app.features.media.WolneLekturyCatalog
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.foldable.FoldProfileStorage
import com.nuvio.app.navigation.AudioCollectionRoute
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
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
        MediaCatalog.discovery = DiscoveryCatalog { """{"response":{"docs":[]}}""" }
        MediaCatalog.audius = AudiusCatalog("https://audius.test") { url -> if ("/search" in url) FoundSongs else Songs }
        MediaCatalog.openverse = OpenverseCatalog { Openly }
        SongStart.openverseRest = Duration.ZERO
        MediaCatalog.openAudio = OpenAudioCatalog { """{"results":[]}""" }
        MediaCatalog.wolneLektury = WolneLekturyCatalog { """[{"slug":"latarnik","title":"Latarnik","author":"Henryk Sienkiewicz"}]""" }
        MediaCatalog.apple = AppleCatalog(::apple)
        MediaCatalog.feeds = PodcastFeeds { Feed }
        MediaCatalog.lyrics = LyricsCatalog { Words }
        MediaCatalog.radio = RadioCatalog { """[{"stationuuid":"u1","name":"Harbour FM","url_resolved":"https://a.test/1","country":"Greece","bitrate":128},{"stationuuid":"u2","name":"Night Waves","url_resolved":"https://a.test/2","country":"Portugal","bitrate":192}]""" }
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
        MediaCatalog.discovery = DiscoveryCatalog()
        MediaCatalog.audius = AudiusCatalog()
        MediaCatalog.addons = EclipseAddons()
        MediaCatalog.openverse = OpenverseCatalog()
        SongStart.openverseRest = 6.seconds
        MediaCatalog.openAudio = OpenAudioCatalog()
        MediaCatalog.wolneLektury = WolneLekturyCatalog()
        MediaCatalog.apple = AppleCatalog()
        MediaCatalog.feeds = PodcastFeeds()
        MediaCatalog.radio = RadioCatalog()
        MediaCatalog.lyrics = LyricsCatalog()
        MediaCatalog.forget()
    }

    private fun onDevice(block: FoldWindow.() -> Unit) = FoldWindow(compose, publisher, device, device.window).use(block)

    @Test
    fun discoverWithoutAnAccount() = onDevice {
        val album = """{"identifier":"night","title":"Night Window","creator":"Test Artist","collection":"netlabels",
            "mediatype":"audio","format":["Flac"],"licenseurl":"https://creativecommons.org/publicdomain/zero/1.0/"}"""
        MediaCatalog.discovery = DiscoveryCatalog { url ->
            if ("advancedsearch" in url) """{"response":{"docs":[$album]}}"""
            else """{"metadata":$album,"files":[{"name":"01.flac","title":"Silver Rain","format":"Flac"}]}"""
        }
        showApp(tab = Media)
        tapChip("Discover")
        scrollTo("Connect TorBox")
        scrollTo("Night Window")
        scrollTo("Silver Rain")
        assertTrue(compose.onAllNodes(hasContentDescription("Download Silver Rain")).fetchSemanticsNodes().isNotEmpty())
        capture("media-discover")
        assertTrue(AudioPlayer.state.value == null)
    }

    @Test
    fun music() = onDevice {
        MediaRepository.played(AudioTrack("r", "Morning Ferry", "Kestrel", "https://audius.test/r"))
        showApp(tab = Media)
        scrollTo("Add source")
        assertTrue(hasText("Add source"))
        scrollTo("Morning Ferry")
        assertTrue(hasText("Morning Ferry"))
        capture("media-music")
        scrollTo("Slow Tide")
        if (device.window.hinge == Orientation.VERTICAL) assertClearOfHinge("Paper Lanterns", "Slow Tide")
        capture("media-music-top")
        scrollTo("Search songs and artists")
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("harbour")
        advance(1_500)
        assertTrue(hasText("Songs"))
        assertFalse(hasText("Slow Tide"))
        capture("media-music-search-top")
        // The lossless copy of a song takes the place of the small one.
        assertTrue(hasText("Harbour Lights"))
        assertTrue(hasText("Lossless"))
        assertEquals(1, compose.onAllNodes(hasTextMatcher("Harbour Lights")).fetchSemanticsNodes().size)
        assertTrue(compose.onAllNodes(hasContentDescription("Download Harbour Lights")).fetchSemanticsNodes().isNotEmpty())
        scrollTo("Albums and concerts")
        scrollTo("Not in your sources yet")
        capture("media-music-search")
    }

    /** Only what is lossless is left, on the first page and in a search, and it stays so. */
    @Test
    fun losslessOnly() = onDevice {
        showApp(tab = Media)
        tapChip("Lossless only")
        assertTrue(MediaRepository.library.value.losslessOnly)
        scrollTo("Free lossless albums")
        assertTrue(hasText("Free lossless albums"))
        assertFalse(hasText("Slow Tide"))
        capture("media-lossless-only")
        scrollTo("Search songs and artists")
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("harbour")
        advance(1_500)
        assertTrue(hasText("Harbour Lights"))
        assertFalse(hasText("Harbour Wall"))
    }

    /** A search that finds nothing says so, and what can be done about it. */
    @Test
    fun nothingFound() = onDevice {
        MediaCatalog.archive = ArchiveCatalog("https://archive.test") { """{"response":{"docs":[]}}""" }
        MediaCatalog.audius = AudiusCatalog("https://audius.test") { """{"data":[]}""" }
        MediaCatalog.openverse = OpenverseCatalog { """{"results":[]}""" }
        MediaCatalog.apple = AppleCatalog { """{"results":[]}""" }
        showApp(tab = Media)
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("zzz")
        advance(1_500)
        assertTrue(hasText("No free source has this, and it is not in your cloud, on this phone or in your addons."))
        assertTrue(hasText("Connect TorBox"))
        capture("media-nothing-found")
    }

    @Test
    fun charts() = onDevice {
        showApp(tab = Media)
        tapChip("Charts")
        scrollTo("Top songs")
        scrollTo("Copper Sky")
        capture("media-charts")
    }

    @Test
    fun eachMediaSectionKeepsItsOwnSearchAndFilter() = onDevice {
        fun search() = compose.onAllNodes(hasSetTextAction())[0]
        fun query() = search().fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        fun open(section: MediaSection) {
            MediaRepository.show(section)
            advance(1_500)
        }

        showApp(tab = Media)
        tapChip("Charts")
        scrollTo("Search songs and artists")
        search().performTextReplacement("Slow")
        advance(1_500)
        open(MediaSection.Podcasts)
        assertEquals("", query())
        search().performTextReplacement("Harbour")
        advance(1_500)
        open(MediaSection.Music)
        assertEquals("Slow", query())
        scrollTo("Top songs")
        scrollTo("Slow Tide")
        open(MediaSection.Podcasts)
        assertEquals("Harbour", query())
    }

    /** One search over every source of books, each book once. */
    @Test
    fun bookSearch() {
        MediaRepository.show(MediaSection.Audiobooks)
        onDevice {
            showApp(tab = Media)
            compose.onAllNodes(hasSetTextAction())[0].performTextInput("la")
            advance(1_500)
            scrollTo("Latarnik")
            capture("media-books-search")
        }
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
        tapChip("Addons")
        scrollTo("Connect TorBox")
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

    /** A torrent is only looked at once the user has allowed P2P, and that can be taken back on its page. */
    @Test
    fun torrents() {
        P2pSettingsRepository.setP2pEnabled(false)
        onDevice {
            showApp(tab = Media)
            tapChip("Addons")
            assertFalse(hasText("P2P torrents"))
            scrollTo("Advanced")
            tapText("Advanced")
            advance(1_500)
            assertTrue(hasText("Prefer lossless"))
            capture("media-advanced")
            scrollTo("P2P torrents")
            assertFalse(hasText("Add a magnet link"))
            tapText("P2P torrents")
            advance(1_500)
            assertFalse(P2pSettingsRepository.uiState.value.p2pEnabled)
            tapText("Enable P2P")
            advance(1_500)
            assertTrue(P2pSettingsRepository.uiState.value.p2pEnabled)
            scrollTo("Add a magnet link")
            capture("media-p2p")
            tapText("Add a magnet link")
            advance(1_500)
            compose.onNode(hasSetTextAction() and hasTextMatcher("magnet:?")).performTextInput("https://pier.test/")
            advance(300)
            tapText("Open")
            advance(500)
            assertTrue(hasText("No torrent found there"))
            compose.onNode(hasSetTextAction() and hasTextMatcher("https://pier.test/")).performTextReplacement("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=Pier+Nine+-+Tide+Tables")
            advance(300)
            tapText("Open")
            advance(2_000)
            assertEquals("Tide Tables", MediaRepository.library.value.collections.first().title)
            scrollTo("P2P torrents")
            capture("media-p2p-album")
            tapText("P2P torrents")
            advance(500)
            assertFalse(P2pSettingsRepository.uiState.value.p2pEnabled)
        }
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
        tapChip("My music")
        capture("media-my-music")
        tapChip("My cloud")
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
                tapChip("My music")
                assertTrue(hasText("Paper Lanterns (2019)"))
                capture("media-own-cloud")
                assertFalse(hasText("Add to cloud"))
                scrollTo("Search songs and artists")
                compose.onAllNodes(hasSetTextAction())[0].performTextInput("harbour")
                advance(1_500)
                assertTrue(hasText("Harbour Lights"))
                capture("media-own-cloud-search")
                tapChip("Addons")
                scrollTo("TorBox is on")
                capture("media-addon-torbox")
            }
        }
    }

    @Test
    fun bookFromCloud() = withCloud(cloudItem("3", "lamp", "0.mp3", "1.mp3")) {
        onDevice {
            showApp(route = AudioCollectionRoute(Book))
            assertTrue(hasText("Plays from TorBox"))
            capture("media-book-cloud")
        }
    }

    @Test
    fun bookToCloud() = withCloud {
        onDevice {
            showApp(route = AudioCollectionRoute(Book))
            assertTrue(hasText("Save to TorBox"))
            capture("media-book-to-cloud")
        }
    }

    /** The filters are a list of their own, inside that of the page. */
    private fun FoldWindow.tapChip(label: String) {
        compose.mainClock.autoAdvance = true
        val chips = compose.onAllNodes(hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange))
        // The switch of the tab is above them, and can have the same word.
        val rows = chips.fetchSemanticsNodes().withIndex().sortedByDescending { it.value.boundsInWindow.top }.map { it.index }
        rows.first { index -> runCatching { chips[index].performScrollToNode(hasTextMatcher(label)) }.isSuccess }
        compose.mainClock.autoAdvance = false
        // The switch above can have a button of the same name.
        val named = compose.onAllNodes(hasTextMatcher(label))
        named[named.fetchSemanticsNodes().withIndex().maxBy { it.value.boundsInWindow.top }.index].performClick()
        advance(1_500)
    }

    /** A different recording has the same title and artist. Show the empty source list instead of playing it. */
    @Test
    fun catalogSong() = onDevice {
        MediaCatalog.audius = AudiusCatalog("https://audius.test") {
            """{"data":[${song(2, "Slow Tide", "Mira Vale", durationSeconds = 194)}]}"""
        }
        showApp(route = AudioCollectionRoute(AudioCollection("apple:album:1", AudioKind.Music, "Night Harbour", "Mira Vale")))
        scrollTo("Slow Tide")
        assertTrue(hasText("Slow Tide"))
        capture("media-album")
        tapText("Slow Tide")
        advanceUntil { hasText("None of your sources has “Slow Tide”") }
        advance(500)
        assertTrue(hasText("Sources"))
        assertTrue(hasText("Slow Tide · Mira Vale"))
        assertEquals(null, AudioPlayer.state.value)
        assertTrue("apple:song:101" in SongStart.missing.value)
        capture("media-catalog-song")
    }

    @Test
    fun podcasts() {
        MediaRepository.show(MediaSection.Podcasts)
        MediaRepository.saveProgress(Show, 1, 754_000, 2, AudioTrack("podcast:1/a", "Ropes and knots", "", "https://a.test/1.mp3"))
        onDevice {
            showApp(tab = Media)
            scrollTo("Top podcasts")
            capture("media-podcasts")
        }
    }

    @Test
    fun radio() = onDevice {
        showApp(tab = Media)
        tapChip("Radio")
        scrollTo("Harbour FM")
        capture("media-radio")
    }

    @Test
    fun podcast() = onDevice {
        showApp(route = AudioCollectionRoute(Show))
        assertTrue(hasText("Tides and time"))
        assertTrue(compose.onAllNodes(hasContentDescription("Download Tides and time")).fetchSemanticsNodes().isNotEmpty())
        capture("media-podcast")
    }

    @Test
    fun missingBook() = onDevice {
        showApp(route = AudioCollectionRoute(AudioCollection("apple:book:7", AudioKind.Book, "Nowhere To Be Found", "N. Obody")))
        assertTrue(hasText("No free source has this book, and it is not in your cloud or your addons. Once it is there, it plays from this page."))
        capture("media-book-missing")
    }

    @Test
    fun musicPlayer() = onDevice {
        showApp()
        val songs = listOf("Paper Lanterns", "Slow Tide", "Copper Sky").mapIndexed { index, title -> AudioTrack("s$index", title, "Mira Vale", "https://archive.test/$index.mp3", durationMs = 187_000, lossless = index != 1, mayKeep = true) }
        AudioPlayer.play(AudioQueue(songs), index = 0)
        AudioPlayer.setRepeat(Repeat.All)
        AudioPlayer.onPlayback(playing = true, loading = false, durationMs = 187_000)
        advance(1_500)
        tapText("Paper Lanterns")
        advance(1_500)
        assertTrue(compose.onAllNodes(hasContentDescription("Repeat all")).fetchSemanticsNodes().isNotEmpty())
        capture("media-music-player")
        assertTrue(compose.onAllNodes(hasContentDescription("Save Paper Lanterns")).fetchSemanticsNodes().isNotEmpty())
        assertTrue(compose.onAllNodes(hasContentDescription("Download Paper Lanterns")).fetchSemanticsNodes().isNotEmpty())
        assertTrue(hasText("Lossless"))
        assertTrue(hasText("Sources"))
        // The queue can share the wide player or replace the lyrics.
        if (!hasText("Copper Sky")) {
            tapText("Queue")
            advance(1_000)
        }
        assertTrue(hasText("Copper Sky"))
        capture("media-music-queue")
        compose.onAllNodes(hasContentDescription("Remove Slow Tide from the queue"))[0].performClick()
        advance(500)
        assertEquals(listOf("Paper Lanterns", "Copper Sky"), AudioPlayer.state.value?.queue?.tracks?.map { it.title })
        tapText("Sleep")
        tapText("End of song")
        assertEquals(SleepTimer.EndOfTrack, AudioPlayer.state.value?.sleep)
    }

    /** What is on the phone is only taken off it after a question. The buttons stay whole next to a long name. */
    @Test
    fun removeDownload() = onDevice {
        val title = "A Very Long Title About Walking Home In The Rain"
        val song = AudioTrack("s0", title, "Orchard & Sons and the Harbour Choir", "https://archive.test/0.flac", durationMs = 187_000, lossless = true, mayKeep = true)
        MediaRepository.addDownloads(listOf(song), null)
        MediaRepository.downloaded("s0")
        showApp()
        AudioPlayer.play(AudioQueue(listOf(song)))
        AudioPlayer.onPlayback(playing = true, loading = false, durationMs = 187_000)
        advance(1_500)
        tapText(title)
        advance(1_500)
        capture("media-player-long")
        val button = hasContentDescription("Remove the download of $title")
        compose.onAllNodes(button)[0].performClick()
        advance(1_000)
        assertTrue(hasText("Remove download?"))
        capture("media-download-remove")
        tapText("Cancel")
        advance(1_000)
        assertEquals(1, MediaRepository.library.value.downloads.size)
        compose.onAllNodes(button)[0].performClick()
        advance(1_000)
        tapText("Remove")
        advance(1_000)
        assertEquals(0, MediaRepository.library.value.downloads.size)
    }

    /** Timed lyrics open automatically. The same control can hide them and bring them back. */
    @Test
    fun lyrics() = onDevice {
        showApp()
        AudioPlayer.play(AudioQueue(listOf(AudioTrack("s0", "Paper Lanterns", "Mira Vale", "https://archive.test/0.mp3", durationMs = 187_000))))
        AudioPlayer.onPlayback(playing = true, loading = false, durationMs = 187_000)
        advance(1_500)
        tapText("Paper Lanterns")
        advanceUntil { hasText("Paper boats and paper moons") }
        advance(500)
        compose.onNode(hasTextMatcher("Lyrics") and isSelected()).assertExists()
        assertTrue(hasText("Sources"))
        assertTrue(hasText("Lanterns on the water"))
        capture("media-lyrics")
        assertTrue(compose.onAllNodes(hasTextMatcher("Paper boats and paper moons") and isSelected()).fetchSemanticsNodes().isNotEmpty())
        tapText("Lyrics")
        advance(1_000)
        assertFalse(hasText("Lanterns on the water"))
        tapText("Lyrics")
        advanceUntil { hasText("Paper boats and paper moons") }
        compose.onNode(hasTextMatcher("Lyrics") and isSelected()).assertExists()
    }

    /** A song of the catalogue that is on Audius is played as sound. Those that nobody has leave the queue. */
    @Test
    fun catalogSongAsSound() = onDevice {
        MediaCatalog.audius = AudiusCatalog("https://audius.test") { url -> if ("Slow%20Tide" in url || "Night%20Tram" in url) FreeSongs else """{"data":[]}""" }
        showApp(route = AudioCollectionRoute(AudioCollection("apple:album:1", AudioKind.Music, "Night Harbour", "Mira Vale")))
        tapText("Slow Tide")
        advance(2_500)
        val state = AudioPlayer.state.value
        assertEquals("Slow Tide", state?.track?.title)
        // Copper Sky was next, and is asked for everywhere first. The others stay until their turn, but are known to be missing.
        assertEquals(listOf("Paper Lanterns", "Slow Tide", "Night Tram", "Glasshouse"), state?.queue?.tracks?.map { it.title })
        val missing = SongStart.missing.value
        assertEquals(listOf("Paper Lanterns", "Glasshouse"), state?.queue?.tracks?.filter { it.id in missing }?.map { it.title })
        capture("media-catalog-sound")
    }

    /** All that can be done with a song is behind one button, and a playlist is made from there. */
    @Test
    fun songMenu() = onDevice {
        showApp(tab = Media)
        scrollTo("Slow Tide")
        // The row may have come to rest under the bar, so it is not tapped by its place.
        compose.onAllNodes(hasContentDescription("More for Slow Tide"))[0].performSemanticsAction(SemanticsActions.OnClick)
        advance(1_500)
        assertTrue(hasText("Sources"))
        assertTrue(hasText("More by The Quiet Pier"))
        capture("media-song-menu")
        tapText("Save")
        advance(1_000)
        assertEquals("Slow Tide", MediaRepository.library.value.songs.single().title)
        compose.onAllNodes(hasContentDescription("More for Slow Tide"))[0].performSemanticsAction(SemanticsActions.OnClick)
        advance(1_500)
        assertTrue(hasText("Remove from saved"))
        tapText("Add to a playlist")
        compose.onNode(hasSetTextAction() and hasTextMatcher("Name of a new playlist")).performTextInput("Harbour")
        advance(500)
        capture("media-song-playlists")
    }

    private fun cloudItem(id: String, name: String, vararg files: String) = CloudLibraryItem(
        "torbox", "TorBox", id, CloudLibraryItemType.Torrent, name, files = files.mapIndexed { index, file -> CloudLibraryFile("$index", file, playable = false) },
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
        fun devices() = FoldDevice.matrix + listOf(FoldDevice.OpenInner, FoldDevice.OpenCover)

        private val Show = AudioCollection("apple:podcast:1", AudioKind.Podcast, "Harbour Talk", "Pier Nine")

        private const val Feed = """<rss><channel>
            <item><title>Tides and time</title><guid>b</guid><pubDate>Tue, 22 Dec 2026 10:00:00 GMT</pubDate><itunes:duration>41:20</itunes:duration><enclosure url="https://a.test/2.mp3" type="audio/mpeg"/></item>
            <item><title>Ropes and knots</title><guid>a</guid><pubDate>Tue, 15 Dec 2026 10:00:00 GMT</pubDate><itunes:duration>38:02</itunes:duration><enclosure url="https://a.test/1.mp3" type="audio/mpeg"/></item></channel></rss>"""

        private val TopSongs = listOf("Paper Lanterns" to "Mira Vale", "Slow Tide" to "The Quiet Pier", "Copper Sky" to "Juno Hart", "Night Tram" to "Lowlight", "Glasshouse" to "Mira Vale")

        /** What Apple would say. */
        private fun apple(url: String): String {
            fun charts(names: List<Pair<String, String>>) = names.withIndex().joinToString(",", """{"feed":{"results":[""", "]}}") { (index, it) ->
                """{"id":"$index","name":"${it.first}","artistName":"${it.second}"}"""
            }
            fun songs(names: List<Pair<String, String>>) = names.withIndex().joinToString(",") { (index, it) ->
                """{"wrapperType":"track","kind":"song","trackId":${100 + index},"trackNumber":${index + 1},"trackName":"${it.first}","artistName":"${it.second}","trackTimeMillis":187000}"""
            }
            return when {
                "/songs.json" in url -> charts(TopSongs)
                "/albums.json" in url -> charts(listOf("Night Harbour" to "Mira Vale", "Low Water" to "The Quiet Pier", "Signal Fires" to "Lowlight"))
                "/podcasts.json" in url -> charts(listOf("Harbour Talk" to "Pier Nine", "The Night Ferry" to "Lowlight Radio", "Small Boats" to "E. Marsh"))
                "/audio-books.json" in url -> charts(listOf("The Lamp Keeper" to "E. Marsh"))
                "/lookup" in url && "entity=podcast" in url -> """{"results":[{"feedUrl":"https://a.test/feed"}]}"""
                "/lookup" in url -> """{"results":[${songs(TopSongs.map { it.first to "Mira Vale" })}]}"""
                "entity=song" in url -> """{"results":[${songs(listOf("Harbour Lights" to "Kestrel", "Night Harbour" to "Mira Vale"))}]}"""
                "entity=album" in url -> """{"results":[{"wrapperType":"collection","collectionId":1,"collectionName":"Night Harbour","artistName":"Mira Vale"}]}"""
                "entity=musicArtist" in url -> """{"results":[{"wrapperType":"artist","artistId":5,"artistName":"Harbour Choir"}]}"""
                else -> """{"results":[]}"""
            }
        }

        private fun song(id: Int, title: String, artist: String, durationSeconds: Int = 180 + id * 7) =
            """{"id":"s$id","title":"$title","duration":$durationSeconds,"user":{"name":"$artist"}}"""

        private val Songs = listOf(
            "Paper Lanterns" to "Mira Vale", "Slow Tide" to "The Quiet Pier", "Copper Sky" to "Juno Hart", "Night Tram" to "Lowlight",
            "A Very Long Title About Walking Home In The Rain" to "Orchard & Sons", "Glasshouse" to "Mira Vale", "Small Hours" to "Kestrel",
            "Northbound" to "Lowlight", "Salt" to "The Quiet Pier", "Embers" to "Juno Hart",
        ).mapIndexed { index, (title, artist) -> song(index, title, artist) }.joinToString(",", """{"data":[""", "]}")

        private val FoundSongs = """{"data":[${song(1, "Harbour Lights", "Kestrel")}]}"""

        private val Openly = """{"results":[
            {"id":"1","title":"Harbour Lights","creator":"Kestrel","url":"https://a.test/1.flac","category":"music","source":"jamendo","filetype":"flac","duration":187000},
            {"id":"2","title":"Harbour Wall","creator":"Pier Nine","url":"https://a.test/2.mp3","category":"music","source":"jamendo","filetype":"mp32","duration":201000}]}"""

        private val FreeSongs = """{"data":[${song(1, "Slow Tide", "Mira Vale")},${song(2, "Night Tram", "Mira Vale", durationSeconds = 187)}]}"""

        private val Words = listOf("Paper boats and paper moons", "", "We walked the harbour wall", "Lanterns on the water", "Nobody home at all", "Carry me over", "Carry me on", "Until the morning ferry", "Until the lights are gone")
            .withIndex().joinToString("\\n") { (index, line) -> "[00:0$index.00]$line" }
            .let { """[{"trackName":"Paper Lanterns","artistName":"Mira Vale","duration":187.0,"syncedLyrics":"$it","plainLyrics":null}]""" }

        private val Books = listOf(
            "The Lamp Keeper" to "E. Marsh", "Letters from the Island" to "T. Alder", "The Clockmaker's Daughter and Other Stories" to "Various",
            "A Winter Garden" to "R. Thorne", "The Red Kite" to "E. Marsh", "Tales of the Low Country" to "H. Brook",
        ).withIndex().joinToString(",", """{"response":{"docs":[""", "]}}") { (index, book) ->
            """{"identifier":"b$index","title":"${book.first}","creator":"${book.second}","runtime":"${index + 3}:12:14","format":["VBR MP3"${if (index % 2 == 0) ",\"Flac\"" else ""}]}"""
        }

        private val Chapters = listOf("The Tower", "The Keeper", "Storm Glass", "The Boat", "Morning").withIndex()
            .joinToString(",", """{"result":[""", "]}") { (index, title) ->
                """{"name":"$index.mp3","format":"VBR MP3","title":"${index + 1} - $title","track":"${index + 1}/5","length":"${1500 + index * 61}"}"""
            }
    }
}
