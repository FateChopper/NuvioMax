package com.nuvio.app.features.streams

import android.app.Application
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.AddonStorage
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.PlayerSettingsStorage
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** How long automatic play waits for sources before it takes one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AutoPlayStartTest {
    private val server = MockWebServer()

    @BeforeTest
    fun start() {
        val context = RuntimeEnvironment.getApplication()
        PlayerSettingsStorage.initialize(context)
        AddonStorage.initialize(context)
        BingeGroupCacheStorage.initialize(context)
        clear()
        PlayerSettingsRepository.ensureLoaded()
        PlayerSettingsRepository.setStreamAutoPlayMode(StreamAutoPlayMode.FIRST_STREAM)
    }

    @AfterTest
    fun stop() {
        clear()
        server.shutdown()
    }

    @Test
    fun theFirstSourceStartsWithoutWaitingForThoseBelowIt() {
        val (picked, waitedMs) = pick(firstAnswersAfterMs = 100, secondAnswersAfterMs = 6_000)
        assertEquals("first", picked)
        assertTrue(waitedMs < 2_000, "waited $waitedMs ms")
    }

    @Test
    fun aFasterSourceFurtherDownDoesNotJumpTheQueue() {
        val (picked, _) = pick(firstAnswersAfterMs = 1_200, secondAnswersAfterMs = 50)
        assertEquals("first", picked)
    }

    private fun pick(firstAnswersAfterMs: Long, secondAnswersAfterMs: Long): Pair<String?, Long> = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val name = if (path.startsWith("/first")) "first" else "second"
                if (path.endsWith("manifest.json")) {
                    return MockResponse().setBody(
                        """{"id":"$name","name":"$name","description":"","version":"1","resources":["stream"],"types":["movie"],"catalogs":[]}""",
                    )
                }
                return MockResponse()
                    .setBody("""{"streams":[{"name":"$name","url":"https://example.com/$name.mp4"}]}""")
                    .setHeadersDelay(if (name == "first") firstAnswersAfterMs else secondAnswersAfterMs, TimeUnit.MILLISECONDS)
            }
        }
        AddonStorage.saveInstalledAddonUrls(
            ProfileRepository.activeProfileId,
            listOf("/first", "/second").map { server.url("$it/manifest.json").toString() },
        )
        AddonRepository.initialize()
        withTimeout(5_000) { AddonRepository.uiState.first { state -> state.addons.count { it.manifest != null } == 2 } }
        val startedAt = System.nanoTime()
        StreamsRepository.load(type = "movie", videoId = "tt$firstAnswersAfterMs", parentMetaId = null, season = null, episode = null)
        val stream = withTimeout(10_000) { StreamsRepository.uiState.first { it.autoPlayStream != null } }.autoPlayStream
        stream?.name to (System.nanoTime() - startedAt) / 1_000_000
    }

    private fun clear() {
        runBlocking { StreamSearchSessions.clear() }
        PlayerSettingsRepository.clearLocalState()
        AddonRepository.clearLocalState()
        MetaDetailsRepository.clear()
        StreamsRepository.clear()
    }
}
