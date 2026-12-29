package com.nuvio.app.foldable.motion

import kotlin.test.assertEquals
import com.nuvio.app.features.player.isNetworkOffline
import com.nuvio.app.features.player.PlayerStreamsRepository
import com.nuvio.app.features.downloads.OnlyDownloads
import com.nuvio.app.navigation.DetailRoute
import kotlin.test.assertFalse
import androidx.compose.ui.test.onNodeWithText
import com.nuvio.app.features.profiles.NuvioProfile
import com.nuvio.app.features.downloads.downloadItem
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.DownloadsCodec
import com.nuvio.app.features.downloads.DownloadsStorage
import org.robolectric.RuntimeEnvironment
import com.nuvio.app.features.downloads.DownloadsRepository
import android.app.Application
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText as showsText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
import com.nuvio.app.App
import com.nuvio.app.core.deeplink.AppDeepLinkRepository
import com.nuvio.app.core.deeplink.handleAppUrl
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.network.NetworkStatusUiState
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.foldable.screens.FoldDevice
import com.nuvio.app.foldable.screens.FoldWindow
import com.nuvio.app.foldable.screens.asGuest
import com.nuvio.app.foldable.screens.initializeAppPlatforms
import com.nuvio.app.foldable.screens.pickTheme
import com.nuvio.app.foldable.screens.installFixtureAddon
import com.nuvio.app.foldable.screens.showApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InterruptedTransitionTest {
    @get:Rule
    val publisher = WindowLayoutInfoPublisherRule()

    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun `a title page keeps its content while another title loads`() = onCover {
        showApp(route = DetailRoute(type = "movie", id = "fx-m2"))
        advanceUntil { hasText("No streams") }
        advance(1_500)
        MetaDetailsRepository.load("movie", "tt9999999")
        advance(200)
        assertTrue(hasText("No streams"), "the page under the opening title went blank")
    }

    @Test
    fun `losing the network while Home opens never leaves the launch screen stuck`() = asGuest {
        runBlocking {
            listOf("Alex", "Sam").forEach { ProfileRepository.createProfile(name = it, avatarColorHex = "#1E88E5") }
        }
        initializeAppPlatforms()
        installFixtureAddon()
        pickTheme()
        onCover {
            show { App() }
            advanceUntil { hasText("Who's watching?") }
            advance(1_200)
            choose("Alex")
            advanceUntil(timeoutMs = 30_000) { homeShown() }
            AuthRepository.setForTest("_state", AuthState.Loading)
            NetworkStatusRepository.setForTest("_uiState", NetworkStatusUiState(NetworkCondition.NoInternet))
            advance(3_000)
            assertTrue(hasText("Who's watching?"), "the change did not bring the picker back, so this proves nothing")
            choose("Alex")
            advanceUntil(timeoutMs = 30_000) { homeShown() && !hasText("Who's watching?") }
        }
    }

    @Test
    fun `downloads opened without a network ask for the PIN once the people are known`() = withDownloadsOnly {
        peopleAreKnown()
        advanceUntil { hasText("Who's watching?") }
    }

    @Test
    fun `leaving downloads opened without a network leads back to the opening page and not into the app`() = withDownloadsOnly {
        back()
        var frames = 0
        advanceUntil {
            frames++
            assertFalse(homeShown(), "the tabs of a person nobody asked for a PIN came up in frame $frames")
            hasText("Open downloads")
        }
        advance(2_000)
        assertFalse(homeShown())

        // The same way again, and the picker still comes once the people are known.
        compose.onNodeWithText("Open downloads").performClick()
        advance(3_000)
        assertFalse(hasText("Open downloads"))
        peopleAreKnown()
        advanceUntil { hasText("Who's watching?") }
    }

    @Test
    fun `a downloaded film plays on when the people become known, and then the picker comes`() = withDownloadsOnly {
        PlayerStreamsRepository.playerOpened()
        try {
            peopleAreKnown()
            advance(4_000)
            assertFalse(hasText("Who's watching?"), "the film was stopped")
            assertFalse(homeShown())
            assertTrue(OnlyDownloads.active)
        } finally {
            PlayerStreamsRepository.playerClosed()
        }
        advanceUntil { hasText("Who's watching?") }
        advance(1_000) // what was open is still fading out
        assertFalse(OnlyDownloads.active, "it still keeps the app from playing anything else")
    }

    @Test
    fun `a downloaded film plays on when the network comes back before the sign-in is renewed`() = withDownloadsOnly(AuthState.Loading) {
        PlayerStreamsRepository.playerOpened()
        try {
            NetworkStatusRepository.setForTest("_uiState", NetworkStatusUiState(NetworkCondition.Online))
            advance(2_000)
            assertTrue(OnlyDownloads.active, "the film was stopped by the network")
            AuthRepository.setForTest<AuthState>("_state", signedIn)
            advance(1_000) // what the device knows of this account is read, which is nothing
            peopleAreKnown()
            advance(2_000)
            assertTrue(OnlyDownloads.active, "the film was stopped by the sign-in")
            assertFalse(hasText("Who's watching?"))
        } finally {
            PlayerStreamsRepository.playerClosed()
        }
        advanceUntil { hasText("Who's watching?") }
    }

    @Test
    fun `nothing is searched for the player while only the downloads are open`() = withDownloadsOnly {
        NetworkStatusRepository.setForTest("_uiState", NetworkStatusUiState(NetworkCondition.ServersUnreachable))
        val before = PlayerStreamsRepository.sourceState.value to PlayerStreamsRepository.episodeStreamsState.value
        PlayerStreamsRepository.loadSources(type = "movie", videoId = "fx-m1", forceRefresh = true)
        PlayerStreamsRepository.loadEpisodeStreams(type = "series", videoId = "fx-s1:1:2", season = 1, episode = 2, forceRefresh = true)
        advance(1_000)
        assertEquals(before, PlayerStreamsRepository.sourceState.value to PlayerStreamsRepository.episodeStreamsState.value)
        assertTrue(isNetworkOffline(), "the next episode would be looked for")
    }

    @Test
    fun `a link to a title waits while only the downloads are open`() = withDownloadsOnly {
        handleAppUrl("nuvio://meta?type=movie&id=fx-m2")
        advance(3_000)
        assertFalse(homeShown())
        assertTrue(hasText(downloadItem().title), "the downloads went away")
        assertTrue(AppDeepLinkRepository.pendingDeepLink.value != null, "the link is lost")
        AppDeepLinkRepository.pendingDeepLink.value?.let(AppDeepLinkRepository::markConsumed)
    }

    private val signedIn: AuthState = AuthState.Authenticated("someone", email = null, isAnonymous = false)

    /** Without a network and with nothing saved about the people, in the downloads the opening page offers. */
    private fun withDownloadsOnly(auth: AuthState = signedIn, block: FoldWindow.() -> Unit) = asGuest {
        initializeAppPlatforms()
        pickTheme()
        AuthRepository.setForTest("_state", auth)
        NetworkStatusRepository.setForTest("_uiState", NetworkStatusUiState(NetworkCondition.NoInternet))
        DownloadsStorage.initialize(RuntimeEnvironment.getApplication())
        val file = RuntimeEnvironment.getApplication().filesDir.resolve("downloads/film.mkv")
        file.parentFile?.mkdirs()
        file.writeText("film")
        val film = downloadItem().copy(status = DownloadStatus.Completed, fileName = file.name, localFileUri = file.toURI().toString())
        DownloadsStorage.savePayload(DownloadsCodec.encodeItems(listOf(film)))
        DownloadsRepository.onProfileChanged()
        try { onCover {
            show { App() }
            advanceUntil { hasText("Open downloads") }
            compose.onNodeWithText("Open downloads").performClick()
            advance(3_000)
            assertFalse(hasText("Open downloads"), "the downloads did not open, so this proves nothing")
            assertTrue(hasText(downloadItem().title), "the downloads are not there")
            block()
        } } finally {
            DownloadsStorage.savePayload("") // offline, a film that is there opens Downloads instead of Home
            DownloadsRepository.clearLocalState()
            NetworkStatusRepository.setForTest("_uiState", NetworkStatusUiState()) // the next test has a network
        }
        assertFalse(OnlyDownloads.active, "it outlives the app's window")
    }

    private fun peopleAreKnown() {
        val people = listOf(NuvioProfile(id = "1", profileIndex = 1, name = "Alex", pinEnabled = true), NuvioProfile(id = "2", profileIndex = 2, name = "Sam"))
        ProfileRepository.setForTest("_state", ProfileRepository.state.value.copy(profiles = people, isLoaded = true))
    }

    private fun choose(name: String) = compose.onAllNodes(showsText(name))[0].performClick()

    private fun homeShown() = compose.onAllNodes(hasContentDescription("Home")).fetchSemanticsNodes().isNotEmpty()

    private fun onCover(block: FoldWindow.() -> Unit) =
        FoldWindow(compose, publisher, FoldDevice.FoldCover).use { it.block() }

    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> Any.setForTest(field: String, value: T) {
        val flow = javaClass.getDeclaredField(field).apply { isAccessible = true }.get(this) as MutableStateFlow<T>
        flow.value = value
    }
}
