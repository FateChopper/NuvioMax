package com.nuvio.app.features.details

import android.app.Application
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.streams.StreamSearchSessions
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.foldable.screens.initializeAppPlatforms
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** An open title page asks for the streams before Play is pressed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MetaDetailsAsksAheadTest {
    @get:Rule
    val compose = createComposeRule()

    private val asked = CopyOnWriteArrayList<String>()
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                if ("/stream/" in path) asked += path
                return MockResponse().setBody(
                    when {
                        path.endsWith("/manifest.json") ->
                            """{"id":"ahead.test","name":"Ahead","version":"1.0.0","description":"","types":["movie"],"resources":["meta","stream"],"catalogs":[]}"""
                        "/stream/" in path -> """{"streams":[{"name":"1080p","url":"https://example.com/film.mp4"}]}"""
                        else -> """{"meta":{"id":"film","type":"movie","name":"Film"}}"""
                    },
                )
            }
        }
    }
    private val manifestUrl by lazy { server.url("/manifest.json").toString() }

    @BeforeTest
    fun start() {
        initializeAppPlatforms()
        MetaDetailsRepository.clear()
        TmdbSettingsRepository.setEnabled(false)
        runBlocking {
            StreamSearchSessions.clear()
            AddonRepository.addAddon(manifestUrl)
        }
        compose.mainClock.autoAdvance = false
    }

    @AfterTest
    fun stop() {
        MetaDetailsRepository.clear()
        AddonRepository.removeAddon(manifestUrl)
        server.shutdown()
    }

    @Test
    fun `a title page that stays open asks once`() {
        compose.setContent { NuvioTheme { MetaDetailsScreen("movie", "film", onBack = {}, onPlay = NothingPlays) } }
        waitForTheTitle()
        pass(2_000)
        assertEquals(listOf("/stream/movie/film.json"), asked)
    }

    @Test
    fun `a title page that is left at once asks for nothing`() {
        var open by mutableStateOf(true)
        compose.setContent {
            NuvioTheme { if (open) MetaDetailsScreen("movie", "film", onBack = {}, onPlay = NothingPlays) }
        }
        waitForTheTitle()
        pass(300)
        open = false
        pass(2_000)
        assertEquals(emptyList(), asked)
    }

    private fun waitForTheTitle() {
        repeat(250) {
            if (MetaDetailsRepository.uiState.value.meta != null) return
            pass(16)
        }
        error("No title: ${MetaDetailsRepository.uiState.value}")
    }

    private fun pass(ms: Long) {
        repeat((ms / 16).toInt()) {
            compose.mainClock.advanceTimeBy(16)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    private companion object {
        val NothingPlays: (
            String, String, String, String, String, String?, String?, String?, Int?, Int?, String?, String?, String?, Long?,
        ) -> Unit = { _, _, _, _, _, _, _, _, _, _, _, _, _, _ -> }
    }
}
