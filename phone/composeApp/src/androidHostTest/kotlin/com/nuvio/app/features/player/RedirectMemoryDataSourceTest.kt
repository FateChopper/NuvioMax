package com.nuvio.app.features.player

import android.app.Application
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Collections
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** A player opens a film several times to start it: its beginning, its index at the end, then the place to play from. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RedirectMemoryDataSourceTest {
    private val server = MockWebServer()
    private val asked = Collections.synchronizedList(mutableListOf<String>())
    private var link = 1
    private var expired = emptySet<String>()

    private val film = server.also {
        it.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                asked += path
                return when (path) {
                    in expired -> MockResponse().setResponseCode(403)
                    "/resolve/film" -> MockResponse().setResponseCode(302).setHeader("Location", "/file/$link")
                    else -> MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 0-3/4").setBody("film")
                }
            }
        }
    }.url("/resolve/film").toString()

    private val factory = PlayerPlaybackNetworking.createHttpDataSourceFactory()

    @AfterTest
    fun stop() = server.shutdown()

    @Test
    fun laterReadsGoStraightToWhereTheLinkLed() {
        open(0)
        open(900)
        open(500)
        assertEquals(listOf("/resolve/film", "/file/1", "/file/1", "/file/1"), asked)
    }

    @Test
    fun aPlaceThatStoppedAnsweringIsLookedUpAgain() {
        open(0)
        link = 2
        expired = setOf("/file/1")
        asked.clear()
        open(900)
        open(500)
        // The player's own retry with another User-Agent asks the expired place twice.
        assertEquals(listOf("/resolve/film", "/file/2", "/file/2"), asked.dropWhile { it == "/file/1" })
    }

    @Test
    fun aReadGivenUpForAnotherPlaceForgetsNothing() {
        open(0)
        asked.clear()
        // The player interrupts a read that a jump to the resume position made useless.
        Thread.currentThread().interrupt()
        assertFailsWith<HttpDataSource.HttpDataSourceException> { open(900) }
        open(500)
        assertEquals(emptyList(), asked.filter { it == "/resolve/film" })
    }

    @Test
    fun theBeginningAlwaysAsksTheLinkItself() {
        open(0)
        open(0)
        assertEquals(listOf("/resolve/film", "/file/1", "/resolve/film", "/file/1"), asked)
    }

    @Test
    fun anotherVideoLooksItUpForItself() {
        open(0)
        asked.clear()
        open(900, PlayerPlaybackNetworking.createHttpDataSourceFactory())
        assertEquals(listOf("/resolve/film", "/file/1"), asked)
    }

    @Test
    fun aLinkThatFailsStillFails() {
        expired = setOf("/resolve/film")
        assertFailsWith<HttpDataSource.InvalidResponseCodeException> { open(900) }
    }

    private fun open(position: Long, from: DataSource.Factory = factory) {
        val source = from.createDataSource()
        try {
            source.open(DataSpec.Builder().setUri(Uri.parse(film)).setPosition(position).build())
        } finally {
            source.close()
        }
    }
}
