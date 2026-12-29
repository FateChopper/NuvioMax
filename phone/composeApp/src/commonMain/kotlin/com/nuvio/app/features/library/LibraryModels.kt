package com.nuvio.app.features.library

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.PosterShape
import com.nuvio.app.features.tracking.TrackingAttributedItem
import com.nuvio.app.features.tracking.TrackingListStatus
import kotlinx.serialization.Serializable

@Serializable
data class LibraryItem(
    val id: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val banner: String? = null,
    val logo: String? = null,
    val description: String? = null,
    val releaseInfo: String? = null,
    val imdbRating: String? = null,
    val genres: List<String> = emptyList(),
    val posterShape: PosterShape = PosterShape.Poster,
    val addonBaseUrl: String? = null,
    val listKeys: Set<String> = emptySet(),
    val traktRank: Int? = null,
    val listRanks: Map<String, Int> = emptyMap(),
    val imdbId: String? = null,
    val tmdbId: Int? = null,
    val traktId: Int? = null,
    /** Original media category from the tracking provider (e.g. "anime").
     *  Used for UI filtering while [type] stays as "movie"/"series" for meta addon compatibility. */
    val mediaCategory: String? = null,
    val rawPosterUrl: String? = null,
    val landscapePoster: String? = null,
    override val trackingProviderId: String? = null,
    override val trackingProviderItemId: String? = null,
    override val trackingSourceUrl: String? = null,
    val savedAtEpochMs: Long,
    val status: TrackingListStatus? = null,
    val statusUpdatedAt: Long = 0L,
) : TrackingAttributedItem {
    override val trackingContentId: String
        get() = id

    val effectiveStatus: TrackingListStatus
        get() = status ?: TrackingListStatus.PLAN_TO_WATCH
}

data class LibraryStatusChange(
    val contentId: String,
    val contentType: String,
    val status: TrackingListStatus,
    val statusUpdatedAt: Long,
)

data class LibrarySection(
    val type: String,
    val displayTitle: String,
    val items: List<LibraryItem>,
)

/** A tracking service may name a list twice; the Library tells its rows apart by their type. */
internal fun List<LibrarySection>.onePerType(): List<LibrarySection> =
    if (distinctBy { it.type }.size == size) this
    else groupBy { it.type }.values.map { same -> same.first().copy(items = same.flatMap { it.items }.distinctBy(::libraryDisplayItemKey)) }

internal fun librarySectionItemKey(sectionType: String, item: LibraryItem): String =
    "$sectionType|${item.type}|${item.id}"

enum class LibrarySourceMode {
    LOCAL,
    TRAKT,
    SIMKL,
    MDBLIST,
}

data class LibraryUiState(
    val sourceMode: LibrarySourceMode = LibrarySourceMode.LOCAL,
    val items: List<LibraryItem> = emptyList(),
    val sections: List<LibrarySection> = emptyList(),
    val isLoaded: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
)

fun MetaDetails.toLibraryItem(savedAtEpochMs: Long): LibraryItem =
    LibraryItem(
        id = id,
        type = type,
        name = name,
        poster = poster,
        banner = background,
        logo = logo,
        description = description,
        releaseInfo = releaseInfo,
        imdbRating = imdbRating,
        genres = genres,
        posterShape = PosterShape.Poster,
        imdbId = id.takeIf { it.startsWith("tt") },
        savedAtEpochMs = savedAtEpochMs,
    )

fun MetaPreview.toLibraryItem(savedAtEpochMs: Long): LibraryItem =
    LibraryItem(
        id = id,
        type = type,
        name = name,
        poster = rawPosterUrl ?: poster,
        banner = banner,
        logo = logo,
        description = description,
        releaseInfo = releaseInfo,
        imdbRating = imdbRating,
        genres = genres,
        posterShape = posterShape,
        imdbId = id.takeIf { it.startsWith("tt") },
        savedAtEpochMs = savedAtEpochMs,
    )

fun LibraryItem.toMetaPreview(): MetaPreview =
    MetaPreview(
        id = id,
        type = type,
        name = name,
        poster = poster,
        banner = banner,
        logo = logo,
        posterShape = posterShape,
        description = description,
        releaseInfo = releaseInfo,
        imdbRating = imdbRating,
        genres = genres,
        rawPosterUrl = rawPosterUrl,
        landscapePoster = landscapePoster,
    )
