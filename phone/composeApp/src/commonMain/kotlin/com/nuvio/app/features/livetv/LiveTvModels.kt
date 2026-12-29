package com.nuvio.app.features.livetv

import kotlinx.serialization.Serializable

/** The content type of a live channel in the player. Nothing with this type is looked up, tracked or resumed. */
internal const val LiveTvContentType = "live-tv"

internal fun isLiveTvContent(type: String?): Boolean = type == LiveTvContentType

/** A playlist the user added. [url] and [guideUrl] can hold a login, so they are never logged or shown. */
@Serializable
internal data class LiveTvPlaylist(
    val id: String,
    val name: String,
    /** Null for a playlist opened from a file on this device. */
    val url: String? = null,
    /** The guide link the user typed, which wins over the one in the playlist. */
    val guideUrl: String? = null,
    val updatedAtMs: Long = 0,
    /** The provider's server to sign in at, instead of a [url]. */
    val login: LiveTvLogin? = null,
) {
    /** Whether its channels can be asked for again. */
    val isOnline: Boolean get() = url != null || login != null
}

/** The first profile holds what all profiles share, as the account does in its settings. */
internal const val SharedLiveTvProfile = 1

/** The playlists of this device, which every profile sees. Only the online ones are synced. */
@Serializable
internal data class LiveTvShared(
    val playlists: List<LiveTvPlaylist> = emptyList(),
    /** Those that a profile had for itself before beta.14 and that weren't compared with the account yet, by id. */
    val joined: Map<String, Int> = emptyMap(),
    /** Playlists whose channels got other ids. Those that profiles saved have to follow. */
    val replaced: List<LiveTvReplaced> = emptyList(),
    /** Other passwords for the logins of [playlists], for when the provider refuses the first. */
    val spares: List<LiveTvLogin> = emptyList(),
)

/** [from], which several profiles had or which got another password, is the playlist [to] now. */
@Serializable
internal data class LiveTvReplaced(val from: LiveTvPlaylist, val to: String)

/** What one profile keeps for Live TV on this device. */
@Serializable
internal data class LiveTvLibrary(
    /** Those of [LiveTvShared]. Only what beta.13 and older saved holds a profile's own. */
    val playlists: List<LiveTvPlaylist> = emptyList(),
    /** Favourite [LiveTvChannel.id]s in the order they were added. */
    val favourites: List<String> = emptyList(),
    /** Programmes to come that the user wants to hear about, the first one first. */
    val reminders: List<LiveTvReminder> = emptyList(),
    /** The channels that were last watched side by side. */
    val wall: List<String> = emptyList(),
    /** The channels watched last, the latest first. */
    val recent: List<String> = emptyList(),
)

internal data class LiveTvChannel(
    /** Opaque ([liveTvChannelId]): safe to hand to the player as a video id. */
    val id: String,
    val name: String,
    val streamUrl: String,
    /** The channel's id in the programme guide. */
    val guideId: String? = null,
    val logoUrl: String? = null,
    val group: String = "",
    /** The countries its playlist says it is from or for, as "GR" or "GR;CY". */
    val country: String? = null,
    /** The number the provider gives it. Null when it gives none. */
    val number: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val streamType: String? = null,
) {
    /** Whether its provider has to be asked for a link each time it plays. */
    val needsLink: Boolean get() = streamUrl.startsWith(StalkerScheme)
}

internal data class LiveTvProgramme(
    val title: String,
    val startMs: Long,
    val endMs: Long,
    /** The [LiveTopic]s that the guide names for it, as their bits. */
    val topics: Int = 0,
    /** The [LiveSportKind]s that the guide names for it, as their bits. */
    val sports: Int = 0,
    /** What [guideDetail] kept of its description. */
    val detail: String? = null,
) {
    fun isOn(nowMs: Long): Boolean = nowMs in startMs until endMs

    fun progress(nowMs: Long): Float = ((nowMs - startMs).toFloat() / (endMs - startMs)).coerceIn(0f, 1f)
}

/** A stable id that does not reveal [streamUrl]. The same stream keeps its id when its playlist is updated. */
internal fun liveTvChannelId(playlistId: String, streamUrl: String): String {
    var hash = FnvOffset
    "$playlistId|$streamUrl".forEach { char -> hash = (hash xor char.code.toULong()) * FnvPrime }
    return "livetv:" + hash.toString(16).padStart(16, '0')
}

private const val FnvOffset = 0xcbf29ce484222325uL
private const val FnvPrime = 0x100000001b3uL
