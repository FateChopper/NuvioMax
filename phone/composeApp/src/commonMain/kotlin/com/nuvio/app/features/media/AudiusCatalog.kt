package com.nuvio.app.features.media

import com.nuvio.app.features.addons.httpGetText
import io.ktor.http.encodeURLParameter
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Audius: full songs that their artists put up for anyone to stream. Its public API needs no account. */
internal class AudiusCatalog(
    private val api: String = "https://api.audius.co/v1",
    private val fetch: suspend (url: String) -> String = ::httpGetText,
) {
    /** This week's most played songs, of [genre] or of all. */
    suspend fun trending(genre: String? = null): List<AudioTrack> =
        songs("$api/tracks/trending?time=week${genre?.let { "&genre=${it.encodeURLParameter()}" }.orEmpty()}&$AppName")

    suspend fun search(query: String): List<AudioTrack> = songs("$api/tracks/search?query=${query.trim().encodeURLParameter()}&$AppName")

    private suspend fun songs(url: String): List<AudioTrack> =
        json.decodeFromString(AudiusAnswer.serializer(), fetch(url)).data
            // Songs that must be bought or unlocked first are not offered at all.
            .distinctBy { it.id }
            .filter { it.is_streamable && it.access?.stream != false }
            .map { song ->
                AudioTrack(
                    id = "audius:${song.id}",
                    title = song.title,
                    artist = song.user?.name.orEmpty(),
                    url = "$api/tracks/${song.id.encodeURLPathPart()}/stream?$AppName",
                    artworkUrl = song.picture("480x480") ?: song.picture("150x150"),
                    durationMs = song.duration * 1000,
                    mayKeep = song.is_downloadable && song.access?.download != false,
                )
            }

    private companion object {
        /** Audius asks every app to name itself. */
        const val AppName = "app_name=Nuvio"
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    }
}

@Serializable
private data class AudiusAnswer(val data: List<AudiusSong> = emptyList())

@Suppress("PropertyName")
@Serializable
private data class AudiusSong(
    val id: String,
    val title: String = "",
    val duration: Long = 0,
    /** Pictures by their size, among other things. */
    val artwork: JsonObject? = null,
    val user: AudiusUser? = null,
    val is_streamable: Boolean = true,
    /** Whether the artist lets listeners keep it. */
    val is_downloadable: Boolean = false,
    val access: AudiusAccess? = null,
) {
    fun picture(size: String): String? = (artwork?.get(size) as? JsonPrimitive)?.contentOrNull
}

@Serializable
private data class AudiusUser(val name: String = "")

@Serializable
private data class AudiusAccess(val stream: Boolean = true, val download: Boolean = true)
