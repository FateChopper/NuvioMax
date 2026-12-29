package com.nuvio.app.core.sync

import com.nuvio.app.features.livetv.LiveTvLogin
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

/** Notes in a profile's settings which rows of its own list are in the shared one already, as [identityOf] them. */
private const val LIVE_TV_MOVED_FIELD = "live_tv_moved"

/** Next to the shared list: other passwords for its logins, as rows like those of the list. */
private const val LIVE_TV_SPARES_FIELD = "live_tv_spares"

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
    val there = rowsOf(remote)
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

/** The account's settings of a profile that isn't the first one, and what its list was here at the last sync of beta.13. */
internal class OwnLiveTv(val settings: JsonObject?, val agreed: Map<String, String> = emptyMap())

internal class SharedLiveTvMerge(
    val merge: LiveTvMerge,
    /** Logins to the same accounts at providers as in the list, with another password. */
    val spares: List<LiveTvLogin>,
    /** The first profile's settings for the account when those have to change. */
    val upload: JsonObject?,
    /** What to note in the other profiles' settings with [noteMoved], after [upload], so a stop in between loses nothing. */
    val notes: Map<Int, LiveTvNote>,
)

/** Rows of a profile's own list that are in the shared one now, and earlier ones that left the own list. */
internal class LiveTvNote(val moved: Set<String>, val dropped: Set<String> = emptySet())

/**
 * [mergeLiveTv] for the list that all profiles share, which is the first profile's in [remote]. Beta.13 keeps one for
 * each profile, and those stay as they are for it: what is new in the [own] ones goes into the shared list, once.
 * [joined] says which of the [local] ones came from such a profile and are compared with the account for the first time.
 *
 * The list has each login once, because beta.13 can't tell two apart. When only the password differs, the other login
 * is kept as one of the [spares] for when the provider refuses the first.
 */
internal fun mergeSharedLiveTv(
    local: List<LiveTvPlaylist>,
    agreed: Map<String, String>,
    remote: JsonObject?,
    joined: Map<String, Int>,
    own: Map<Int, OwnLiveTv>,
    spares: List<LiveTvLogin> = emptyList(),
): SharedLiveTvMerge {
    val list = remote?.get(LIVE_TV_FIELD) as? JsonArray
    val there = rowsOf(remote).keys.toHashSet()
    val here = local.mapNotNullTo(HashSet(), ::liveTvMark)
    val rows = list.orEmpty().toMutableList()
    val notes = mutableMapOf<Int, LiveTvNote>()
    val remoteSpares = rowsIn(remote, LIVE_TV_SPARES_FIELD).mapNotNull { (_, row) -> row.toPlaylist()?.login }
    val logins = (remoteSpares + spares).toMutableList() // the account's order, so that devices don't take turns changing it
    own.forEach { (profileId, profile) ->
        val moved = profile.moved()
        val new = profile.ownRows().filterKeys { it !in moved }
        new.forEach { (id, row) ->
            if (id in profile.agreed && id !in here) return@forEach // removed here
            if (there.add(id)) rows += row
            row.toPlaylist()?.login?.let(logins::add)
        }
        // One that beta.13 removes and then adds again is new again.
        val left = if (profile.hasList) moved - profile.ownRows().keys else emptySet()
        if (new.isNotEmpty() || left.isNotEmpty()) notes[profileId] = LiveTvNote(new.keys, left)
    }
    // Removed on another device, from the shared list or in beta.13, before this one knew that they are shared.
    val gone = local.filter { playlist ->
        val profile = joined[playlist.id]?.let(own::get) ?: return@filter false
        val id = liveTvMark(playlist)
        id != null && (id in profile.moved() || id in profile.agreed && profile.hasList && id !in profile.ownRows())
    }
    val account = if (rows.size == list.orEmpty().size) remote else JsonObject(remote.orEmpty() + (LIVE_TV_FIELD to JsonArray(rows)))
    // Without a list there, one was lost rather than emptied.
    val merge = mergeLiveTv(local, if (list == null) emptyMap() else agreed + liveTvMarks(gone), account)

    local.filter { liveTvMark(it) !in agreed }.mapNotNullTo(logins) { it.login }
    val listed = merge.playlists.mapNotNull { playlist -> playlist.login?.let { liveTvMark(playlist) to it.password } }.toMap()
    val kept = logins.distinct().filter { login ->
        val password = listed[liveTvMark(login)]
        password != null && login.password.isNotEmpty() && password != login.password
    }.distinctBy { liveTvMark(it) to it.password }
    val upload = (merge.upload ?: account).let { if (kept == remoteSpares) it else it.withSpares(kept) }
    return SharedLiveTvMerge(
        merge = LiveTvMerge(merge.playlists, merge.upload, liveTvMarks(remote)),
        spares = kept,
        upload = upload.takeIf { it != remote },
        notes = notes,
    )
}

/** These settings of a profile with [note] in them. */
internal fun JsonObject?.noteMoved(note: LiveTvNote): JsonObject =
    JsonObject(orEmpty() + (LIVE_TV_MOVED_FIELD to JsonArray((movedIn(this) - note.dropped + note.moved).map(::JsonPrimitive))))

private fun JsonObject?.withSpares(spares: List<LiveTvLogin>): JsonObject =
    JsonObject(if (spares.isEmpty()) orEmpty() - LIVE_TV_SPARES_FIELD else orEmpty() + (LIVE_TV_SPARES_FIELD to JsonArray(spares.map { it.toRow() })))

private val OwnLiveTv.hasList: Boolean get() = settings?.get(LIVE_TV_FIELD) is JsonArray

private fun OwnLiveTv.ownRows(): Map<String, JsonObject> = rowsOf(settings)

private fun OwnLiveTv.moved(): Set<String> = movedIn(settings)

private fun movedIn(settings: JsonObject?): Set<String> =
    (settings?.get(LIVE_TV_MOVED_FIELD) as? JsonArray).orEmpty().mapNotNullTo(LinkedHashSet()) { (it as? JsonPrimitive)?.contentOrNull }

private fun rowsOf(settings: JsonObject?): Map<String, JsonObject> = rowsIn(settings, LIVE_TV_FIELD).toMap()

private fun rowsIn(settings: JsonObject?, field: String): List<Pair<String, JsonObject>> = (settings?.get(field) as? JsonArray).orEmpty()
    .mapNotNull { row -> (row as? JsonObject)?.let { row -> identityOf(row)?.let { it to row } } }

internal fun liveTvMarks(settings: JsonObject?): Map<String, String> = rowsOf(settings).mapValues { (_, row) -> contentOf(row) }

/** Which login or link [playlist] is, without giving away what it says. Null for a file on this device. */
internal fun liveTvMark(playlist: LiveTvPlaylist): String? = playlist.toRow()?.let(::identityOf)

/** The same mark for each password. */
internal fun liveTvMark(login: LiveTvLogin): String? = identityOf(login.toRow())

/** A mark for each playlist that can be in the account: which one it is, and what of it can change. */
internal fun liveTvMarks(playlists: List<LiveTvPlaylist>): Map<String, String> =
    playlists.mapNotNull { it.toRow() }.associate { row -> identityOf(row).orEmpty() to contentOf(row) }

private fun JsonObject.text(name: String): String = (this[name] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

private fun LiveTvLogin.toRow(): JsonObject = checkNotNull(LiveTvPlaylist(id = "", name = "", login = this).toRow())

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
