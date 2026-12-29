package com.nuvio.app.features.addons

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

class AddonHttpCancelTest {
    @Test
    fun aRequestNobodyWaitsForStopsAtOnce() = MockWebServer().use { server ->
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val url = server.url("/slow").toString()
        val spent = measureTime {
            assertNull(runBlocking { withTimeoutOrNull(500) { httpRequestRaw(method = "GET", url = url, headers = emptyMap(), body = "") } })
        }
        assertTrue(spent < 5.seconds, "it went on for $spent")
    }
}
