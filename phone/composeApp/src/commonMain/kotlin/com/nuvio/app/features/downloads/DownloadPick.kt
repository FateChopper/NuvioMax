package com.nuvio.app.features.downloads

import com.nuvio.app.features.debrid.DebridStreamMetadata
import com.nuvio.app.features.streams.StreamItem
import kotlinx.serialization.Serializable

/** Which source to take for an episode or film that Nuvio picks on its own. */
@Serializable
data class DownloadPick(
    /** The sharpest picture wanted, in lines, or null for the best there is. */
    val maxHeight: Int? = null,
    /** From the source the person chose for another episode, so a season comes from one release. */
    val bingeGroup: String? = null,
    val addonId: String? = null,
    val infoHash: String? = null,
)

/** A pick that matches [stream] for the other episodes of its show. */
internal fun downloadPickLike(stream: StreamItem): DownloadPick = DownloadPick(
    maxHeight = DebridStreamMetadata.heightOf(stream),
    bingeGroup = stream.behaviorHints.bingeGroup?.trim()?.takeIf { it.isNotEmpty() },
    addonId = stream.addonId,
    infoHash = stream.p2pInfoHash,
)

private val filmedInCinema = Regex("(^|[^a-z0-9])(cam|camrip|hdcam|telesync|hdts|ts|tc|telecine|scr|screener)([^a-z0-9]|\$)")

/**
 * [streams] this pick allows, best first. A source sharper than asked for is left out, because it can
 * be many times the size. One that doesn't say how sharp it is comes after the ones that do, and one
 * filmed in a cinema comes last. The add-ons' own order decides the rest. One that no connected service
 * has ready can't be downloaded, so it is left out.
 */
internal fun DownloadPick.order(streams: List<StreamItem>): List<StreamItem> = streams
    .mapNotNull { stream ->
        if (stream.isKnownNotReady) return@mapNotNull null
        val height = DebridStreamMetadata.heightOf(stream)
        val sameRelease = infoHash != null && stream.p2pInfoHash.equals(infoHash, ignoreCase = true) ||
            bingeGroup != null && stream.behaviorHints.bingeGroup?.trim() == bingeGroup
        if (!sameRelease && height != null && maxHeight != null && height > maxHeight) return@mapNotNull null
        Ranked(
            stream = stream,
            sameRelease = sameRelease,
            sameAddon = addonId != null && stream.addonId == addonId,
            cinema = filmedInCinema.containsMatchIn(stream.releaseText()),
            height = height ?: 0,
        )
    }
    .sortedWith(
        compareByDescending<Ranked> { it.sameRelease && it.sameAddon }
            .thenByDescending { it.sameRelease }
            .thenBy { it.cinema }
            .thenByDescending { it.height }
            .thenByDescending { it.sameAddon },
    )
    .map { it.stream }

private class Ranked(
    val stream: StreamItem,
    val sameRelease: Boolean,
    val sameAddon: Boolean,
    val cinema: Boolean,
    val height: Int,
)

private fun StreamItem.releaseText(): String =
    listOfNotNull(name, title, description, behaviorHints.filename).joinToString(" ").lowercase()
