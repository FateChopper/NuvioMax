package com.nuvio.app.features.player

import android.net.Uri
import androidx.media3.datasource.DataSpec
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PlaybackWarmUpConnectionTest {
    private val connections = AtomicInteger()
    private val greeted = CountDownLatch(1)
    private val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                connections.incrementAndGet()
                thread(isDaemon = true) {
                    socket.use {
                        val reader = it.getInputStream().bufferedReader()
                        while (true) {
                            val request = reader.readLine() ?: break
                            while (!reader.readLine().isNullOrEmpty()) Unit
                            val body = if (request.startsWith("HEAD")) "" else "film"
                            it.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 4\r\n\r\n$body".toByteArray())
                            it.getOutputStream().flush()
                            greeted.countDown()
                        }
                    }
                }
            }
        }
    }

    @After
    fun close() = server.close()

    /** The player's first request goes over the connection that is already open. */
    @Test
    fun thePlayerUsesTheConnectionThatWasOpenedAhead() {
        val origin = "http://127.0.0.1:${server.localPort}"
        openPlaybackConnections(listOf(origin))
        assertTrue(greeted.await(5, TimeUnit.SECONDS))
        val pool = PlayerPlaybackNetworking.playbackHttpClient.connectionPool
        val until = System.nanoTime() + 5_000_000_000L
        while (pool.idleConnectionCount() == 0 && System.nanoTime() < until) Thread.sleep(10)
        val source = PlayerPlaybackNetworking.createHttpDataSourceFactory().createDataSource()
        assertEquals(4L, source.open(DataSpec(Uri.parse("$origin/film.mkv"))))
        source.close()
        assertEquals(1, connections.get())
    }
}
