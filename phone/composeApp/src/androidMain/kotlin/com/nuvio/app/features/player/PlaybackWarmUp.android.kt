package com.nuvio.app.features.player

import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Shares its connections with the player, but learns nothing from the answer, which is about no video. */
private val warmUpClient: OkHttpClient by lazy {
    PlayerPlaybackNetworking.playbackHttpClient.newBuilder()
        .apply {
            interceptors().clear()
            networkInterceptors().clear()
        }
        .followRedirects(false)
        .callTimeout(8, TimeUnit.SECONDS)
        .build()
}

internal actual fun openPlaybackConnections(origins: List<String>) {
    origins.forEach { origin ->
        val request = runCatching {
            Request.Builder().url("$origin/").head().header("User-Agent", PlayerPlaybackNetworking.DEFAULT_USER_AGENT).build()
        }.getOrNull() ?: return@forEach
        warmUpClient.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = Unit
            override fun onResponse(call: Call, response: Response) = response.close()
        })
    }
}
