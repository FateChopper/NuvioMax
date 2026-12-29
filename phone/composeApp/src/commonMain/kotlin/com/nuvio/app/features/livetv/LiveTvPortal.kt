package com.nuvio.app.features.livetv

/*
 * Logins to a TV provider's own server, after the Xtream and Stalker support of Nuvio Enhanced (GPL-3.0),
 * features/livetv/LiveTvPortalProviders.kt. The channels become the lines of a playlist, so everything after this
 * works as it does for a playlist link.
 */

import io.ktor.http.decodeURLPart
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

@Serializable
internal enum class LiveTvLoginKind { Xtream, Stalker }

/** How the user signs in at their provider. Kept here and in their account, and never logged or shown. */
@Serializable
internal data class LiveTvLogin(
    val kind: LiveTvLoginKind,
    val server: String,
    val username: String = "",
    val password: String = "",
    /** The address of the box that a Stalker portal knows. */
    val mac: String = "",
)

/** What the links of an Xtream account's channels have in the middle. A channel's id comes from its whole link. */
internal val LiveTvLogin.xtreamPath: String get() = "/live/${username.encodeURLParameter()}/${password.encodeURLParameter()}/"

/** What the user typed as a login. Null when a part is missing or the server can't be a link. */
internal fun liveTvLogin(kind: LiveTvLoginKind, server: String, username: String, password: String, mac: String): LiveTvLogin? {
    val link = webLink(server)?.substringBefore('?')?.trimEnd('/') ?: return null
    return when (kind) {
        LiveTvLoginKind.Xtream -> {
            if (username.isBlank() || password.isBlank()) return null
            val base = link.removeSuffix("/player_api.php").removeSuffix("/get.php").removeSuffix("/c").trimEnd('/')
            LiveTvLogin(kind, base, username.trim(), password.trim())
        }
        LiveTvLoginKind.Stalker -> LiveTvLogin(kind, link, username.trim(), password.trim(), macAddress(mac) ?: return null)
    }
}

/** Twelve hex digits with or without separators, written the way portals compare them. */
internal fun macAddress(typed: String): String? {
    val digits = typed.filterNot { it == ':' || it == '-' || it == '.' || it.isWhitespace() }.uppercase()
    if (digits.length != 12 || digits.any { it !in '0'..'9' && it !in 'A'..'F' }) return null
    return digits.chunked(2).joinToString(":")
}

/** Gets the text at a link with some headers. Throws only [LiveTvException]. */
internal typealias PortalRequest = suspend (url: String, headers: Map<String, String>) -> String

internal class LiveTvPortal(private val login: LiveTvLogin, private val request: PortalRequest) {
    /** The provider's channels as the lines of a playlist. */
    suspend fun playlist(): List<String> = when (login.kind) {
        LiveTvLoginKind.Xtream -> xtreamPlaylist()
        LiveTvLoginKind.Stalker -> stalkerPlaylist()
    }

    // region Xtream

    private suspend fun xtreamPlaylist(): List<String> {
        val account = (xtream(null) as? JsonObject)?.get("user_info") as? JsonObject ?: throw LiveTvException(LiveTvProblem.NotAPlaylist)
        if (account.text("auth") == "0") throw LiveTvException(LiveTvProblem.WrongLogin)
        // A server answers a format the account may not use with an error or nothing at all.
        val formats = (account["allowed_output_formats"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        val ending = if (formats.isEmpty() || "ts" in formats || "m3u8" !in formats) "ts" else "m3u8"
        val groups = xtream("get_live_categories").rows().names("category_id", "category_name")
        val lines = mutableListOf("#EXTM3U url-tvg=\"${login.server}/xmltv.php?${xtreamLogin()}\"")
        for (row in xtream("get_live_streams").rows()) {
            val id = row.text("stream_id") ?: continue
            val name = row.text("name") ?: continue
            lines += infoLine(name, row.text("epg_channel_id"), row.text("stream_icon"), row.text("category_id")?.let(groups::get), row.text("num"))
            lines += "${login.server}${login.xtreamPath}${id.encodeURLParameter()}.$ending"
        }
        return lines
    }

    private fun xtreamLogin() = "username=${login.username.encodeURLParameter()}&password=${login.password.encodeURLParameter()}"

    private suspend fun xtream(action: String?): JsonElement =
        json("${login.server}/player_api.php?${xtreamLogin()}" + action?.let { "&action=$it" }.orEmpty(), JsonHeaders)

    // endregion
    // region Stalker

    private class Session(val endpoint: String, val token: String)

    private suspend fun stalkerPlaylist(): List<String> {
        val session = openSession()
        val groups = stalker(session, "itv", "get_genres").js.rows().names("id", "title")
        val lines = mutableListOf("#EXTM3U")
        val rows = stalkerChannels(session)
        // A portal that numbers different channels the same doesn't really number them.
        val sharedIds = rows.groupBy { it.text("id") }.filterValues { same -> same.distinctBy { it.text("name") }.size > 1 }.keys
        for (row in rows) {
            val name = row.text("name") ?: continue
            val command = row.text("cmd") ?: continue
            val id = row.text("id")?.takeIf { it !in sharedIds }
            lines += infoLine(name, row.text("xmltv_id"), row.text("logo"), row.text("tv_genre_id")?.let(groups::get), row.text("number"), id)
            val direct = playableLink(command)
            val needsLink = direct == null || row.text("use_http_tmp_link") == "1" || hostOf(direct) == "localhost"
            lines += (if (needsLink) StalkerScheme + command.encodeURLParameter() else direct) + "|User-Agent=$BoxAgent"
        }
        return lines
    }

    private suspend fun stalkerChannels(session: Session): List<JsonObject> {
        val all = stalker(session, "itv", "get_all_channels").js.rows()
        if (all.isNotEmpty()) return all
        // Older portals give their channels only a page at a time.
        val rows = mutableListOf<JsonObject>()
        for (page in 1..MaxStalkerPages) {
            val answer = stalker(session, "itv", "get_ordered_list", "p" to page.toString()).js
            val more = answer.rows()
            rows += more
            val total = (answer as? JsonObject)?.text("total_items")?.toIntOrNull() ?: Int.MAX_VALUE
            if (more.isEmpty() || rows.size >= total) break
        }
        return rows
    }

    /** The link that plays [stored] now. A portal makes a new one for each viewing. */
    suspend fun streamLink(stored: String): String {
        val command = stored.removePrefix(StalkerScheme).decodeURLPart()
        val session = openSession()
        val answer = stalker(session, "itv", "create_link", "cmd" to command, "forced_storage" to "undefined", "disable_ad" to "0")
        return (answer.js as? JsonObject)?.text("cmd")?.let(::playableLink) ?: throw LiveTvException(LiveTvProblem.Refused)
    }

    private suspend fun openSession(): Session = sessions.withLock {
        lastSession?.takeIf { it.first == login }?.let { return@withLock it.second }
        var problem: LiveTvException? = null
        for (endpoint in stalkerEndpoints(login.server)) {
            try {
                val hello = stalker(Session(endpoint, ""), "stb", "handshake", "token" to "").js as? JsonObject
                val session = Session(endpoint, hello?.text("token") ?: continue)
                if (login.username.isNotEmpty()) {
                    stalker(session, "stb", "do_auth", "login" to login.username, "password" to login.password)
                }
                // Many portals answer nothing about channels until the box has asked who it is.
                stalker(session, "stb", "get_profile")
                lastSession = login to session
                return@withLock session
            } catch (error: LiveTvException) {
                problem = error
            }
        }
        throw problem ?: LiveTvException(LiveTvProblem.WrongLogin)
    }

    private suspend fun stalker(session: Session, type: String, action: String, vararg extra: Pair<String, String>): JsonObject {
        val query = (listOf("type" to type, "action" to action) + extra + ("JsHttpRequest" to "1-xml"))
            .joinToString("&") { (name, value) -> "$name=${value.encodeURLParameter()}" }
        val headers = buildMap {
            put("User-Agent", BoxAgent)
            put("X-User-Agent", "Model: MAG254; Link: Ethernet")
            put("Referer", session.endpoint.substringBeforeLast('/') + "/c/")
            put("Cookie", "mac=${login.mac.encodeURLParameter()}; stb_lang=en; timezone=Europe%2FLondon")
            if (session.token.isNotEmpty()) put("Authorization", "Bearer ${session.token}")
        }
        return json("${session.endpoint}?$query", headers) as? JsonObject ?: throw LiveTvException(LiveTvProblem.NotAPlaylist)
    }

    // endregion

    private suspend fun json(url: String, headers: Map<String, String>): JsonElement = try {
        portalJson.parseToJsonElement(request(url, headers))
    } catch (_: IllegalArgumentException) { // what the parser throws; its message can quote the answer
        throw LiveTvException(LiveTvProblem.NotAPlaylist)
    }

    companion object {
        private val portalJson = Json { isLenient = true }
        private val sessions = Mutex()

        /** The last portal's session, so changing channel doesn't sign in again. */
        private var lastSession: Pair<LiveTvLogin, Session>? = null

        /** Signs in again next time, because the session ended or its login is gone. */
        suspend fun forgetSession() = sessions.withLock { lastSession = null }
    }
}

/** Starts the "link" of a channel whose real one is asked for when it plays. */
internal const val StalkerScheme = "stalker://"

/** Holds the portal's own number for a channel in the kept playlist. The channel's id comes from it, not from the link. */
internal const val PortalIdAttribute = "nuvio-portal-id"

private const val MaxStalkerPages = 200
private const val BoxAgent =
    "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"
private val JsonHeaders = mapOf("User-Agent" to LiveTvUserAgent, "Accept" to "application/json, */*")

/** Where the portal at the address the user typed may answer, likeliest first. */
internal fun stalkerEndpoints(server: String): List<String> {
    if (server.endsWith(".php")) return listOf(server)
    val base = server.removeSuffix("/c").trimEnd('/')
    return listOf("$base/portal.php", "$base/server/load.php", "$base/stalker_portal/server/load.php")
}

/** The web link in a portal's play command, such as `ffmpeg http://tv.test/1`. */
internal fun playableLink(command: String): String? = command.split(' ').firstOrNull(::isWebLink)

/** [id] is what the provider knows the channel by, for when the link may change; [number] is the one to type. */
private fun infoLine(name: String, guideId: String?, logo: String?, group: String?, number: String?, id: String? = null): String = buildString {
    append("#EXTINF:-1")
    listOf(PortalIdAttribute to id, NumberAttribute to number, "tvg-id" to guideId, "tvg-logo" to logo, "group-title" to group).forEach { (attribute, value) ->
        if (!value.isNullOrBlank()) append(' ').append(attribute).append("=\"").append(value.oneLine().replace('"', '\'')).append('"')
    }
    append(',').append(name.oneLine())
}

private fun String.oneLine() = replace('\n', ' ').replace('\r', ' ')

private val JsonObject.js: JsonElement get() = this["js"] ?: this

/** The objects of a list, or of the `data` list that a portal wraps them in. */
private fun JsonElement.rows(): List<JsonObject> {
    val list = this as? JsonArray ?: (this as? JsonObject)?.get("data") as? JsonArray
    return list.orEmpty().filterIsInstance<JsonObject>()
}

private fun List<JsonObject>.names(id: String, name: String): Map<String, String> =
    mapNotNull { row -> row.text(id)?.let { key -> row.text(name)?.let { key to it } } }.toMap()

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty)
