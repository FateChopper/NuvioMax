package com.nuvio.app.features.home

import android.app.Application
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.home.personal.PersonalRowsSource
import com.nuvio.app.foldable.screens.initializeAppPlatforms
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A slow row on Home holds no other row back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class HomeRowsLoadingTest {
    /** How long each row takes to answer. */
    private var delaysMs = emptyList<Long>()
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                if (path.endsWith("/manifest.json")) {
                    val catalogs = delaysMs.indices.joinToString(",") { """{"type":"movie","id":"row$it","name":"Popular $it"}""" }
                    return MockResponse().setBody(
                        """{"id":"rows.test","name":"Rows","version":"1.0.0","description":"","types":["movie"],"resources":["catalog"],"catalogs":[$catalogs]}""",
                    )
                }
                val row = Regex("row(\\d+)").find(path)?.groupValues?.get(1)?.toIntOrNull()
                    ?: return MockResponse().setResponseCode(404)
                return MockResponse()
                    .setBody("""{"metas":[{"id":"film$row","type":"movie","name":"Film $row"}]}""")
                    .setHeadersDelay(delaysMs[row], TimeUnit.MILLISECONDS)
            }
        }
    }
    private val manifestUrl by lazy { server.url("/manifest.json").toString() }

    @BeforeTest
    fun start() {
        initializeAppPlatforms()
        HomeRepository.clear()
    }

    @AfterTest
    fun stop() {
        PersonalRowsSource.stop()
        HomeRepository.clear()
        AddonRepository.removeAddon(manifestUrl)
        server.shutdown()
    }

    @Test
    fun aSlowRowHoldsNoOtherRowBack() {
        val shown = load(20, 4_000, 20, 20, 20, 20, 20, 20, 20, 20)
        val others = shown.first { it.rows.size == 9 }
        assertTrue(others.afterMs < 2_000, "the other rows came after ${others.afterMs} ms")
        assertEquals((0..9).toList(), shown.last().rows)
    }

    @Test
    fun theRowsOnTopComeTogether() {
        val shown = load(180, 20, 100, 60, 20, 20)
        assertTrue(shown.first { it.rows.isNotEmpty() }.rows.containsAll(listOf(0, 1, 2, 3)), "$shown")
    }

    @Test
    fun manyRowsComeInAFewSteps() {
        val shown = load(*LongArray(24) { 10L + it * 7 })
        assertEquals((0..23).toList(), shown.last().rows)
        assertTrue(shown.size <= 6, "in ${shown.size} steps")
    }

    /** The first question comes soon after opening. A pause is only for the changes after that. */
    @Test
    fun homesOwnRowsAreAskedForAtOnce() = runBlocking {
        delaysMs = List(4) { 20L }
        AddonRepository.addAddon(manifestUrl)
        val before = server.requestCount
        val startedAt = System.nanoTime()
        PersonalRowsSource.start()
        withTimeout(10_000) { while (server.requestCount == before) delay(5) }
        val afterMs = (System.nanoTime() - startedAt) / 1_000_000
        println("OWN ROWS asked after $afterMs ms")
        assertTrue(afterMs < 1_200, "asked after $afterMs ms")
    }

    private data class Shown(val rows: List<Int>, val afterMs: Long)

    private fun load(vararg delays: Long): List<Shown> = runBlocking {
        delaysMs = delays.toList()
        AddonRepository.addAddon(manifestUrl)
        HomeRepository.clear()
        val addons = AddonRepository.uiState.value.addons.filter { it.manifestUrl == manifestUrl }
        val shown = mutableListOf<Shown>()
        val startedAt = System.nanoTime()
        HomeRepository.refresh(addons, force = true, definitions = buildHomeCatalogDefinitions(addons))
        withTimeout(10_000) {
            HomeRepository.uiState.first { state ->
                val rows = state.sections.map { it.items.single().id.removePrefix("film").toInt() }
                if (rows != shown.lastOrNull()?.rows.orEmpty()) shown += Shown(rows, (System.nanoTime() - startedAt) / 1_000_000)
                rows.size == delays.size
            }
        }
        println("HOME ROWS ${delays.toList()} $shown")
        shown
    }
}
