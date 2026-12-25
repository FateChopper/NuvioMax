package com.nuvio.app.features.themestore

import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import nuvio.composeapp.generated.resources.Res

/**
 * Made-up titles for the previews while the user has none of their own, as at the first launch. The art is the app's own,
 * rendered in Blender, in `composeResources/files/sample`.
 */
internal val SampleHome: SkinHomeState by lazy {
    val films = listOf(
        sample("m7", "Undertow Signal", "2020", "6.6", "Action", backdrop = true),
        sample("m1", "Hinge of Dawn", "2024", "8.1", "Sci-Fi"),
        sample("m4", "Lanterns Over Vell", "2024", "7.8", "Adventure"),
        sample("m6", "Glass Orchard", "2023", "8.4", "Fantasy"),
        sample("m2", "Paper Harbor", "2023", "7.4", "Mystery"),
        sample("m8", "A Map of Folding Rooms", "2024", "7.7", "Romance"),
        sample("m3", "The Quiet Crease", "2022", "6.9", "Thriller"),
        sample("m5", "Northbound Static", "2021", "7.0", "Drama"),
    )
    val series = listOf(
        sample("s1", "The Tabletop Society", "2024", "8.6", "Comedy", backdrop = true),
        sample("s5", "Kindling Coast", "2021", "7.5", "Drama"),
        sample("s2", "Cover Screen", "2023", "7.9", "Thriller"),
        sample("s4", "Seams", "2024", "7.2", "Crime"),
        sample("s3", "Halfway Open", "2022", "8.0", "Sci-Fi"),
    )
    previewState(
        heroes = listOf(films[0], series[0], films[1], films[2], films[3]),
        shelves = listOf(shelf("films", "Popular - Movies", films), shelf("series", "Popular - Series", series), shelf("new", "New - Movies", films.reversed())),
        resume = listOf(started(series[1], 0.35f, 44), started(films[4], 0.6f, 96), started(series[3], 0.2f, 50), started(films[5], 0.75f, 107), started(series[4], 0.5f, 46)),
    )
}

/** Buttons are left out where nothing can be opened, and a preview must show them. */
internal fun previewState(heroes: List<MetaPreview>, shelves: List<SkinShelf>, resume: List<ContinueWatchingItem> = emptyList()) = SkinHomeState(
    heroes = heroes,
    resume = resume,
    shelves = shelves,
    onTitle = {},
    onTitleMenu = {},
    onResume = {},
    onFolder = { _, _ -> },
    onShelf = {},
)

private fun started(title: MetaPreview, share: Float, minutes: Int): ContinueWatchingItem {
    val episode = if (title.type == "series") 1 else null
    return ContinueWatchingItem(
        parentMetaId = title.id, parentMetaType = title.type, videoId = title.id, title = title.name, subtitle = "", imageUrl = title.poster,
        poster = title.poster, background = title.banner, seasonNumber = episode, episodeNumber = episode?.plus(2),
        resumePositionMs = (minutes * 60_000L * share).toLong(), durationMs = minutes * 60_000L, progressFraction = share,
    )
}

private fun shelf(key: String, title: String, items: List<MetaPreview>) =
    SkinTitles(key, HomeCatalogSection(key, title, "", "", CatalogTarget.Addon("", items.first().type, key), items), items, opensAll = false)

private fun sample(id: String, name: String, year: String, rating: String, genre: String, backdrop: Boolean = false) = MetaPreview(
    id = "sample-$id",
    type = if (id.startsWith("s")) "series" else "movie",
    name = name,
    poster = Res.getUri("files/sample/poster-$id.webp"),
    banner = if (backdrop) Res.getUri("files/sample/backdrop-$id.webp") else null,
    releaseInfo = year,
    imdbRating = rating,
    genres = listOf(genre),
)
