package com.nuvio.app.features.media

import com.nuvio.app.features.addons.httpRequestRaw
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Radio Browser: a list of the world's radio stations that anybody may use, and that sends listeners to the stations themselves. */
internal class RadioCatalog(private val fetch: suspend (url: String) -> String = ::getStations) {
    /** Stations with [words] in their name, or without any the ones listened to most. */
    suspend fun stations(words: String): List<AudioTrack> {
        val name = if (words.isEmpty()) "" else "&name=${words.encodeURLParameter()}"
        val path = "/json/stations/search?limit=80&hidebroken=true&is_https=true&order=clickcount&reverse=true$name"
        var failure: Exception? = null
        // Volunteers run the servers, so one of them can be away.
        for (server in Servers) {
            try {
                return read(fetch("https://$server$path"))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failure = error
            }
        }
        throw failure ?: IllegalStateException("No server")
    }

    private fun read(answer: String): List<AudioTrack> = (Json.parseToJsonElement(answer) as JsonArray).mapNotNull { row ->
        val station = row as? JsonObject ?: return@mapNotNull null
        val url = station.text("url_resolved")?.takeIf { it.startsWith("https://", ignoreCase = true) } ?: return@mapNotNull null
        if (station.text("hls") == "1") return@mapNotNull null
        val quality = station.text("bitrate")?.takeIf { it != "0" }?.let { "$it kbps" }
        AudioTrack(
            id = StationPrefix + (station.text("stationuuid") ?: return@mapNotNull null),
            title = station.text("name") ?: return@mapNotNull null,
            artist = listOfNotNull(station.text("country"), quality).joinToString(" · "),
            url = url,
            artworkUrl = station.text("favicon")?.takeIf { it.startsWith("https://", ignoreCase = true) },
            lossless = station.text("codec")?.uppercase()?.startsWith("FLAC") == true,
        )
    }.distinctBy { it.url }

    private fun JsonObject.text(name: String) = (this[name] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty)

    private companion object {
        val Servers = listOf("all.api.radio-browser.info", "de1.api.radio-browser.info", "fi1.api.radio-browser.info")
    }
}

private const val StationPrefix = "radio:"

internal val AudioTrack.isStation: Boolean get() = id.startsWith(StationPrefix)

private suspend fun getStations(url: String): String {
    val answer = httpRequestRaw("GET", url, mapOf("Accept" to "application/json", "User-Agent" to "NuvioMax"), "", maxResponseBodyBytes = 2 * 1024 * 1024)
    check(answer.status in 200..299) { "The server answered ${answer.status}" }
    return answer.body
}
