package com.nuvio.app.features.home

import com.nuvio.app.core.storage.AppFileCache
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.details.MetaExternalRating
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The rows and hero of the last finished Home, kept on the device, so the next start shows them at once
 * while the add-ons answer. Idea and format from Nuvio Enhanced (GPL-3.0).
 */
internal data class HomeSnapshot(
    val rows: List<HomeSnapshotRow>,
    val heroItems: List<MetaPreview>,
)

/** One row and the [cacheKey] of the catalog that it came from. */
internal data class HomeSnapshotRow(val cacheKey: String, val section: HomeCatalogSection)

/** The snapshot's rows that still belong on Home. A row leaves once its own catalog answers or its add-on goes. */
internal class RestoredHome(snapshot: HomeSnapshot) {
    val rows = snapshot.rows.associateBy(HomeSnapshotRow::cacheKey)
    val heroItems = snapshot.heroItems

    /**
     * Rows of catalogs that Home doesn't know yet because their add-on's manifest is still on its way.
     * [pendingManifests] is null while the add-ons themselves aren't read yet, when every row may stay.
     */
    fun waitingRows(knownCacheKeys: Set<String>, pendingManifests: Set<String>?): List<HomeSnapshotRow> =
        rows.values.filter { row ->
            val target = row.section.target as? CatalogTarget.Addon
            row.cacheKey !in knownCacheKeys &&
                (pendingManifests == null || (target != null && target.manifestUrl in pendingManifests))
        }
}

internal object HomeSnapshotStore {
    /** The account and the profile, so a snapshot is never shown to someone else. */
    fun currentOwner(): HomeSnapshotOwner? =
        ProfileRepository.state.value.activeProfile?.let { HomeSnapshotOwner("${it.userId}|${it.id}", it.profileIndex) }

    fun load(owner: HomeSnapshotOwner): HomeSnapshot? =
        AppFileCache.read(pathFor(owner.profileIndex))?.let { decodeHomeSnapshot(it, owner) }

    fun save(owner: HomeSnapshotOwner, snapshot: HomeSnapshot) =
        AppFileCache.write(pathFor(owner.profileIndex), encodeHomeSnapshot(snapshot, owner))

    fun forgetProfile(profileIndex: Int) = AppFileCache.delete(pathFor(profileIndex))

    private fun pathFor(profileIndex: Int) = "home/$profileIndex.json"
}

internal data class HomeSnapshotOwner(val account: String, val profileIndex: Int)

private val snapshotJson = Json { ignoreUnknownKeys = true }

internal fun encodeHomeSnapshot(snapshot: HomeSnapshot, owner: HomeSnapshotOwner): String =
    snapshotJson.encodeToString(
        StoredHome.serializer(),
        StoredHome(
            account = owner.account,
            rows = snapshot.rows.mapNotNull { row ->
                StoredRow(
                    cacheKey = row.cacheKey,
                    key = row.section.key,
                    title = row.section.title,
                    subtitle = row.section.subtitle,
                    addonName = row.section.addonName,
                    target = row.section.target.toStored() ?: return@mapNotNull null,
                    items = row.section.items.map(MetaPreview::toStored),
                    availableItemCount = row.section.availableItemCount,
                    hasMore = row.section.hasMore,
                )
            },
            heroItems = snapshot.heroItems.map(MetaPreview::toStored),
        ),
    )

/** Null when the text is broken or belongs to another account. */
internal fun decodeHomeSnapshot(payload: String, owner: HomeSnapshotOwner): HomeSnapshot? = runCatching {
    snapshotJson.decodeFromString(StoredHome.serializer(), payload)
}.getOrNull()?.takeIf { it.account == owner.account }?.let { stored ->
    HomeSnapshot(
        rows = stored.rows.mapNotNull { row ->
            HomeSnapshotRow(
                cacheKey = row.cacheKey,
                section = HomeCatalogSection(
                    key = row.key,
                    title = row.title,
                    subtitle = row.subtitle,
                    addonName = row.addonName,
                    target = row.target.toTarget() ?: return@mapNotNull null,
                    items = row.items.map(StoredItem::toMetaPreview),
                    availableItemCount = row.availableItemCount,
                    hasMore = row.hasMore,
                ),
            )
        },
        heroItems = stored.heroItems.map(StoredItem::toMetaPreview),
    )
}

@Serializable
private data class StoredHome(
    val account: String,
    val rows: List<StoredRow> = emptyList(),
    val heroItems: List<StoredItem> = emptyList(),
)

@Serializable
private data class StoredRow(
    val cacheKey: String,
    val key: String,
    val title: String,
    val subtitle: String,
    val addonName: String,
    val target: StoredTarget,
    val items: List<StoredItem>,
    val availableItemCount: Int,
    val hasMore: Boolean = false,
)

@Serializable
private data class StoredTarget(
    val contentType: String,
    val manifestUrl: String? = null,
    val catalogId: String? = null,
    val genre: String? = null,
    val supportsPagination: Boolean = false,
    val connectionId: String? = null,
    val libraryId: String? = null,
    val collectionId: String? = null,
    val personalKey: String? = null,
)

@Serializable
private data class StoredItem(
    val id: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val banner: String? = null,
    val logo: String? = null,
    val posterShape: String? = null,
    val description: String? = null,
    val releaseInfo: String? = null,
    val rawReleaseDate: String? = null,
    val popularity: Double? = null,
    val voteCount: Int? = null,
    val imdbRating: String? = null,
    val genres: List<String> = emptyList(),
    val rawPosterUrl: String? = null,
    val landscapePoster: String? = null,
    val rawLandscapePosterUrl: String? = null,
    val runtime: String? = null,
    val status: String? = null,
    val ageRating: String? = null,
    val language: String? = null,
    val externalRatings: List<StoredRating> = emptyList(),
)

@Serializable
private data class StoredRating(val source: String, val value: Double, val certified: Boolean = false)

private fun CatalogTarget.toStored(): StoredTarget? = when (this) {
    is CatalogTarget.Addon -> StoredTarget(
        contentType = contentType,
        manifestUrl = manifestUrl,
        catalogId = catalogId,
        genre = genre,
        supportsPagination = supportsPagination,
    )
    is CatalogTarget.Server -> StoredTarget(
        contentType = contentType,
        connectionId = connectionId,
        libraryId = libraryId,
        collectionId = collectionId,
    )
    is CatalogTarget.Personal -> StoredTarget(contentType = contentType, personalKey = rowKey)
    is CatalogTarget.Library, is CatalogTarget.CollectionSource -> null
}

private fun StoredTarget.toTarget(): CatalogTarget? = when {
    personalKey != null -> CatalogTarget.Personal(rowKey = personalKey, contentType = contentType)
    manifestUrl != null && catalogId != null -> CatalogTarget.Addon(
        manifestUrl = manifestUrl,
        contentType = contentType,
        catalogId = catalogId,
        genre = genre,
        supportsPagination = supportsPagination,
    )
    connectionId != null -> CatalogTarget.Server(
        connectionId = connectionId,
        libraryId = libraryId,
        contentType = contentType,
        collectionId = collectionId,
    )
    else -> null
}

private fun MetaPreview.toStored() = StoredItem(
    id = id,
    type = type,
    name = name,
    poster = poster,
    banner = banner,
    logo = logo,
    posterShape = posterShape.name,
    description = description,
    releaseInfo = releaseInfo,
    rawReleaseDate = rawReleaseDate,
    popularity = popularity,
    voteCount = voteCount,
    imdbRating = imdbRating,
    genres = genres,
    rawPosterUrl = rawPosterUrl,
    landscapePoster = landscapePoster,
    rawLandscapePosterUrl = rawLandscapePosterUrl,
    runtime = runtime,
    status = status,
    ageRating = ageRating,
    language = language,
    externalRatings = externalRatings.map { StoredRating(it.source, it.value, it.isCertified) },
)

private fun StoredItem.toMetaPreview() = MetaPreview(
    id = id,
    type = type,
    name = name,
    poster = poster,
    banner = banner,
    logo = logo,
    posterShape = PosterShape.entries.firstOrNull { it.name == posterShape } ?: PosterShape.Poster,
    description = description,
    releaseInfo = releaseInfo,
    rawReleaseDate = rawReleaseDate,
    popularity = popularity,
    voteCount = voteCount,
    imdbRating = imdbRating,
    genres = genres,
    rawPosterUrl = rawPosterUrl,
    landscapePoster = landscapePoster,
    rawLandscapePosterUrl = rawLandscapePosterUrl,
    runtime = runtime,
    status = status,
    ageRating = ageRating,
    language = language,
    externalRatings = externalRatings.map { MetaExternalRating(it.source, it.value, it.certified) },
)
