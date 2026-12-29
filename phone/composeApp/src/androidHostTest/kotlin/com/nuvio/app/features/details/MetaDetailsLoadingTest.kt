package com.nuvio.app.features.details

import android.app.Application
import android.os.Looper
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.foldable.screens.initializeAppPlatforms
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MetaDetailsLoadingTest {
    private val slowMayAnswer = CountDownLatch(1)
    private val threads = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = threads
        createContext("/") { exchange ->
            val path = exchange.requestURI.path
            if ("slow" in path) slowMayAnswer.await()
            val id = path.substringAfterLast('/').removeSuffix(".json")
            val body = when {
                path.endsWith("/manifest.json") -> Manifest
                else -> """{"meta":{"id":"$id","type":"movie","name":"$id"}}"""
            }.encodeToByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            runCatching {
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
        }
        start()
    }
    private val manifestUrl = "http://127.0.0.1:${server.address.port}/manifest.json"

    @BeforeTest
    fun start() {
        initializeAppPlatforms()
        MetaDetailsRepository.clear()
        TmdbSettingsRepository.setEnabled(false)
        runBlocking { AddonRepository.addAddon(manifestUrl) }
    }

    @AfterTest
    fun stop() {
        slowMayAnswer.countDown()
        MetaDetailsRepository.clear()
        AddonRepository.removeAddon(manifestUrl)
        server.stop(0)
        threads.shutdownNow()
    }

    @Test
    fun `a title does not wait for the one opened before it, and its late answer changes nothing`() {
        MetaDetailsRepository.load("movie", "slow")
        idleUntil { MetaDetailsRepository.uiState.value.isLoading }
        MetaDetailsRepository.load("movie", "quick")
        idleUntil { MetaDetailsRepository.uiState.value.meta != null }
        assertEquals("quick", MetaDetailsRepository.uiState.value.meta?.id)

        slowMayAnswer.countDown()
        repeat(20) { idle() }
        assertEquals("quick", MetaDetailsRepository.uiState.value.meta?.id)
        assertNull(MetaDetailsRepository.uiState.value.errorMessage)
    }

    @Test
    fun `what the addon said shows while more is on its way, on its own page only`() {
        val movie = MetaDetails("slow", "movie", "Slow")
        MetaDetailsRepository.load("movie", "slow")

        MetaDetailsRepository.showWhileEnriching("movie:other", "movie", movie.copy(id = "other"))
        assertNull(MetaDetailsRepository.uiState.value.meta)
        MetaDetailsRepository.showWhileEnriching("movie:slow", "series", movie)
        assertNull(MetaDetailsRepository.uiState.value.meta, "a series without episodes waits for another addon")

        MetaDetailsRepository.showWhileEnriching("movie:slow", "movie", movie)
        assertEquals("Slow", MetaDetailsRepository.uiState.value.meta?.name)
        assertTrue(MetaDetailsRepository.uiState.value.isLoading)
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(20)
    }

    private fun idleUntil(done: () -> Boolean) {
        repeat(250) { if (done()) return else idle() }
        error("Nothing after 5 seconds: ${MetaDetailsRepository.uiState.value}")
    }

    private companion object {
        const val Manifest = """{"id":"loading.test","name":"Loading","version":"1.0.0","description":"","types":["movie"],"resources":["meta"],"catalogs":[]}"""
    }
}
