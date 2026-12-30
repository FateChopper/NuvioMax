package com.nuviomax.tv

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * How the players reach servers. It tries all addresses of a server almost at once and stays with the first that answers,
 * so one that doesn't work costs a quarter of a second and not a whole timeout. It keeps connections for the next read.
 */
@OptIn(UnstableApi::class)
object Net {
    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            // A torrent can need a while before its first bytes arrive, and so can a server that fetches the video first.
            .readTimeout(60, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val response = chain.proceed(chain.request())
                // One that has begun and then falls silent isn't coming back, but a new connection may.
                val own = response.request.url.host in listOf("127.0.0.1", "localhost")
                if (!own) response.body.source().timeout().timeout(SILENT, TimeUnit.SECONDS)
                response
            }
            .build()
    }

    /** Reads with what the server wants to be told. */
    fun source(headers: JSONObject = JSONObject()): OkHttpDataSource.Factory {
        val all = headers.keys().asSequence().associateWith { headers.getString(it) }
        val agent = all.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
        return OkHttpDataSource.Factory(client)
            .setDefaultRequestProperties(all)
            // The TV's own name, as some servers turn others away.
            .setUserAgent(agent ?: System.getProperty("http.agent"))
    }

    private const val SILENT = 15L
}
