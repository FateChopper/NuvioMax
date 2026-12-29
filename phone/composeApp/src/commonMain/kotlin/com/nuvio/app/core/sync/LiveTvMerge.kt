package com.nuvio.app.core.sync

import com.nuvio.app.features.livetv.LiveTvLoginKind
import com.nuvio.app.features.livetv.LiveTvPlaylist
import com.nuvio.app.features.livetv.hostOf
import com.nuvio.app.features.livetv.liveTvLogin
import com.nuvio.app.features.livetv.newLiveTvPlaylistId
import com.nuvio.app.features.livetv.webLink
import com.nuvio.app.features.profiles.ProfilePinCrypto
import com.nuvio.app.features.watchprogress.WatchProgressClock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private const val LIVE_TV_FIELD = "live_tv"

internal class LiveTvMerge(
    val playlists: List<LiveTvPlaylist>,
    /** The settings for the account when those have to change. */
    val upload: JsonObject?,
    /** What the account had, for telling later what changed here. */
    val remoteMarks: Map<String, String>,
)

/**
 * Both sides' playlists, from the [local] ones and the [remote] settings. [agreed] holds the marks of the last sync.
 *
 * A playlist renamed or removed here since then stays so, and everything else follows the account. The first time,
 * nothing goes away. The TV and desktop app has the same rules and rows, in `sync/live.rs`.
 */
internal fun mergeLiveTv(
    local: List<LiveTvPlaylist>,
    agreed: Map<String, String>,
    remote: JsonObject?,
): LiveTvMerge {
    val list = remote?.get(LIVE_TV_FIELD) as? JsonArray
    // Without a list there, one was lost rather than emptied.
    val known = if (list == null) emptyMap() else agreed
    val there = list.orEmpty().mapNotNull { row -> (row as? JsonObject)?.let { row -> identityOf(row)?.let { it to row } } }.toMap()
    val merged = local.filterNot { playlist ->
        val id = playlist.toRow()?.let(::identityOf)
        id != null && id !in there && id in known
    }.toMutableList()

    val rows = mutableListOf<JsonElement>()
    list.orEmpty().forEach { element ->
        val row = element as? JsonObject
        val id = row?.let(::identityOf)
        val theirs = row?.toPlaylist()
        // What this version can't read stays as it is.
        if (id == null || theirs == null) {
            rows += element
            return@forEach
        }
        val at = merged.indexOfFirst { playlist -> playlist.toRow()?.let(::identityOf) == id }
        if (at < 0) {
            if (id in known) return@forEach // removed here
            merged += theirs
            rows += row
            return@forEach
        }
        val mine = merged[at]
        val rowHere = mine.toRow() ?: return@forEach
        when {
            contentOf(rowHere) == contentOf(row) -> rows += row
            known[id]?.let { it != contentOf(rowHere) } == true -> rows += JsonObject(row + rowHere)
            else -> {
                rows += row
                merged[at] = mine.copy(
                    name = theirs.name,
                    guideUrl = theirs.guideUrl,
                    login = theirs.login,
                    // Another password can bring other channels.
                    updatedAtMs = if (theirs.login == mine.login) mine.updatedAtMs else 0,
                )
            }
        }
    }
    merged.mapNotNull { it.toRow() }.filterTo(rows) { identityOf(it) !in there }
    return LiveTvMerge(
        playlists = merged,
        upload = JsonObject(remote.orEmpty() + (LIVE_TV_FIELD to JsonArray(rows))).takeIf { rows != list.orEmpty().toList() },
        remoteMarks = there.mapValues { (_, row) -> contentOf(row) },
    )
}

/** A mark for each playlist that can be in the account: which one it is, and what of it can change. */
internal fun liveTvMarks(playlists: List<LiveTvPlaylist>): Map<String, String> =
    playlists.mapNotNull { it.toRow() }.associate { row -> identityOf(row).orEmpty() to contentOf(row) }

private fun JsonObject.text(name: String): String = (this[name] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

/** How the account keeps this playlist. Null for a file on this device. */
private fun LiveTvPlaylist.toRow(): JsonObject? {
    val fields = when {
        login != null -> mapOf(
            "kind" to login.kind.name.lowercase(),
            "server" to login.server,
            "username" to login.username,
            "password" to login.password,
            "mac" to login.mac,
        )
        url != null -> mapOf("kind" to "link", "url" to url)
        else -> return null
    }
    return JsonObject((fields + ("name" to name) + ("guide_url" to guideUrl)).mapValues { JsonPrimitive(it.value) })
}

private fun JsonObject.toPlaylist(): LiveTvPlaylist? {
    val loginKind = LiveTvLoginKind.entries.firstOrNull { it.name.lowercase() == text("kind") }
    val login = loginKind?.let { liveTvLogin(it, text("server"), text("username"), text("password"), text("mac")) ?: return null }
    val url = if (login == null) webLink(text("url")) ?: return null else null
    return LiveTvPlaylist(
        id = newLiveTvPlaylistId(),
        name = text("name").ifEmpty { hostOf(login?.server ?: url.orEmpty()) },
        url = url,
        guideUrl = webLink(text("guide_url")),
        updatedAtMs = WatchProgressClock.nowEpochMs(),
        login = login,
    )
}

/** Which login or link a row is, without giving away what it says. Null for a kind this version doesn't know. */
private fun identityOf(row: JsonObject): String? {
    val identity = when (val kind = row.text("kind")) {
        "link" -> "link|${row.text("url")}"
        "xtream", "stalker" ->
            "$kind|${row.text("server").trimEnd('/').lowercase()}|${row.text("username")}|${row.text("mac").uppercase()}"
        else -> return null
    }
    return ProfilePinCrypto.sha256Hex(identity)
}

private fun contentOf(row: JsonObject): String =
    ProfilePinCrypto.sha256Hex(listOf("name", "password", "guide_url").joinToString("\n", transform = row::text))
