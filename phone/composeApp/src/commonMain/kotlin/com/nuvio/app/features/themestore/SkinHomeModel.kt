package com.nuvio.app.features.themestore

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import com.nuvio.app.core.ui.LocalFold
import com.nuvio.app.features.cloud.cloudLibraryDisplayArtworkUrl
import com.nuvio.app.features.collection.Collection
import com.nuvio.app.features.collection.builtin.FolderPicture
import com.nuvio.app.features.collection.builtin.LiveTiles
import com.nuvio.app.features.collection.builtin.builtInPicture
import com.nuvio.app.features.collection.builtin.pictureUrl
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.shouldBlurContinueWatchingArtwork
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.player.bookPostureOrNull
import com.nuvio.app.features.watchprogress.ContinueWatchingItem

/** One row of Home, in the user's order. */
@Immutable
internal sealed interface SkinShelf {
    val key: String
    val title: String
}

/** A catalog: the titles Home shows of it, and [opensAll] if there are more behind it. */
internal class SkinTitles(
    override val key: String,
    val section: HomeCatalogSection,
    items: List<MetaPreview>,
    val opensAll: Boolean,
) : SkinShelf {
    val items = items.distinctBy { it.stableKey() }
    override val title get() = section.title
}

internal class SkinFolders(override val key: String, collection: Collection) : SkinShelf {
    val collection = collection.copy(folders = collection.folders.distinctBy { it.id })
    override val title get() = collection.title
}

/**
 * What a skin's Home shows and does. HomeScreen builds it from the same state as the app's own Home.
 *
 * Add-ons and synced progress can name a title twice, and two items with one key close the app. So each is here once,
 * whichever way a skin lays them out.
 */
@Immutable
internal class SkinHomeState(
    heroes: List<MetaPreview> = emptyList(),
    resume: List<ContinueWatchingItem> = emptyList(),
    upcoming: List<ContinueWatchingItem> = emptyList(),
    shelves: List<SkinShelf> = emptyList(),
    val blurUnwatched: Boolean = false,
    val showRatings: Boolean = false,
    val animateGifs: Boolean = false,
    val watchedKeys: Set<String> = emptySet(),
    val fullyWatchedKeys: Set<String> = emptySet(),
    val onTitle: ((MetaPreview) -> Unit)? = null,
    val onTitleMenu: ((MetaPreview) -> Unit)? = null,
    val onResume: ((ContinueWatchingItem) -> Unit)? = null,
    val onResumeMenu: ((ContinueWatchingItem) -> Unit)? = null,
    val onFolder: ((collectionId: String, folderId: String) -> Unit)? = null,
    val onShelf: ((HomeCatalogSection) -> Unit)? = null,
) {
    // The same title can come from several sources, and a pager or a row must have it only once.
    val heroes = heroes.distinctBy { it.stableKey() }
    val resume = resume.distinctBy { it.skinKey() }
    val upcoming = upcoming.distinctBy { it.skinKey() }
    val shelves = shelves.distinctBy { it.key }
}

/** One key per episode. The lengths keep apart what the ids of two sources may contain. */
internal fun ContinueWatchingItem.skinKey(): String =
    "${parentMetaType.length}:$parentMetaType:${parentMetaId.length}:$parentMetaId:$seasonNumber:$episodeNumber:$videoId"

/** The scroll position of a Home that is not one list; tapping the Home tab again calls [toTop]. */
internal class SkinHomeScroll(val list: LazyListState) {
    var toTop: suspend () -> Unit = { list.animateScrollToItem(0) }
}

/** How the screen is held, for a Home that puts something else on each half. */
internal enum class SkinPosture {
    Flat, Book, Tabletop;

    companion object {
        @Composable
        @ReadOnlyComposable
        fun current(): SkinPosture = when {
            LocalFold.current != null -> Tabletop
            bookPostureOrNull() != null -> Book
            else -> Flat
        }
    }
}

/** One square of the console skins, whatever it opens. [art] is null for the tile that opens the rest of a catalog. */
@Immutable
internal class SkinTile(
    val key: String,
    val title: String,
    val detail: String?,
    val about: String?,
    val art: String?,
    val fallbackArt: String? = null,
    val wideArt: String? = null,
    val blurred: Boolean = false,
    val progress: Float? = null,
    val opensAll: Boolean = false,
    val meta: MetaPreview? = null,
    val open: (() -> Unit)? = null,
    val menu: (() -> Unit)? = null,
    /** Its picture is only one of the titles in it, so its own name belongs on it. */
    val isFolder: Boolean = false,
    /** Says where to look in [art] and which logo goes on it, for a folder that shows its built-in picture. */
    val picture: FolderPicture? = null,
)

/** The same tile with its wide picture in front. */
internal fun SkinTile.wide(progress: Float? = this.progress) = SkinTile(
    key, title, detail, about, wideArt ?: art, art ?: fallbackArt, wideArt, blurred, progress, opensAll, meta, open, menu, isFolder, picture,
)

/** The same tile, but a tap calls [onChoose] instead of opening it. */
internal fun SkinTile.choosing(onChoose: () -> Unit) =
    SkinTile(key, title, detail, about, art, fallbackArt, wideArt, blurred, progress, opensAll, meta, onChoose, menu, isFolder, picture)

/** A named run of tiles: a page set in Plaza, a tab in Handheld. */
@Immutable
internal class SkinTileGroup(val key: String, val title: String, val tiles: List<SkinTile>)

/** Its tiles without the one that opens the rest of the catalog. */
internal fun SkinTileGroup.titles() = tiles.filter { !it.opensAll }

/** What opens the rest of the catalog, if there is more of it. */
internal fun SkinTileGroup.opensAll() = tiles.lastOrNull { it.opensAll }?.open

/** The rows below what to resume; what is still to come goes last. */
internal fun List<SkinTileGroup>.browse() = filter { it.key != "resume" }.sortedBy { it.key == "upcoming" }

/** Only the user's own rows. */
internal fun List<SkinTileGroup>.shelves() = filter { it.key != "resume" && it.key != "upcoming" }

/** Everything on Home as tiles, what to resume first. */
internal fun SkinHomeState.tileGroups(resumeTitle: String, upcomingTitle: String, allTitle: String, live: LiveTiles = LiveTiles()): List<SkinTileGroup> = buildList {
    if (resume.isNotEmpty()) add(SkinTileGroup("resume", resumeTitle, resume.map { tile(it) }))
    if (upcoming.isNotEmpty()) add(SkinTileGroup("upcoming", upcomingTitle, upcoming.map { tile(it) }))
    for (shelf in shelves) {
        val tiles = when (shelf) {
            is SkinTitles -> shelf.items.map { tile(it) } + listOfNotNull(
                onShelf?.takeIf { shelf.opensAll }?.let { open ->
                    SkinTile("all", allTitle, shelf.title, null, art = null, opensAll = true, open = { open(shelf.section) })
                },
            )
            is SkinFolders -> shelf.collection.folders.map { folder ->
                val picture = folder.builtInPicture()
                // Never a poster: its lettering would lie under the folder's name.
                val trend = live.covers[folder.id]?.takeIf { picture != null }
                SkinTile(
                    key = folder.id,
                    title = folder.title,
                    detail = shelf.title,
                    about = null,
                    art = trend ?: folder.pictureUrl(),
                    fallbackArt = picture?.backupUrl,
                    wideArt = folder.heroBackdropUrl ?: trend ?: folder.pictureUrl(),
                    picture = picture.takeIf { trend == null },
                    isFolder = true,
                    open = onFolder?.let { { it(shelf.collection.id, folder.id) } },
                )
            }
        }
        // Some catalogs list a title twice, and two tiles with one key crash a row.
        if (tiles.isNotEmpty()) add(SkinTileGroup(shelf.key, shelf.title, tiles.distinctBy { it.key }))
    }
}

internal fun SkinHomeState.tile(item: MetaPreview) = SkinTile(
    key = item.stableKey(),
    title = item.name,
    detail = item.factLine(),
    about = item.description,
    art = item.poster ?: item.banner,
    fallbackArt = item.rawPosterUrl,
    wideArt = item.banner ?: item.landscapePoster,
    meta = item,
    open = onTitle?.let { { it(item) } },
    menu = onTitleMenu?.let { { it(item) } },
)

private fun SkinHomeState.tile(item: ContinueWatchingItem): SkinTile {
    val art = item.skinArt(wide = false)
    return SkinTile(
        key = item.skinKey(),
        title = item.title,
        detail = item.subtitle,
        about = item.pauseDescription.takeUnless { blurUnwatched },
        art = art,
        wideArt = item.skinArt(wide = true),
        blurred = item.shouldBlurContinueWatchingArtwork(blurUnwatched, true, art),
        progress = item.skinProgress(),
        open = onResume?.let { { it(item) } },
        menu = onResumeMenu?.let { { it(item) } },
    )
}

/** Year, first genres and running time, as far as they are known. */
internal fun MetaPreview.factLine(): String? =
    listOfNotNull(releaseInfo, genres.take(2).joinToString(", ").ifBlank { null }, runtime).joinToString("  ·  ").ifBlank { null }

/** The show's or film's art, not the episode's: a still from an episode can give it away. */
internal fun ContinueWatchingItem.skinArt(wide: Boolean): String? {
    val own = if (wide) listOf(background, poster) else listOf(poster, background)
    return cloudLibraryDisplayArtworkUrl((own + imageUrl).firstOrNull { !it.isNullOrBlank() })
}

internal fun ContinueWatchingItem.skinProgress(): Float? =
    (resumeProgressFraction ?: progressFraction).coerceIn(0f, 1f).takeIf { !isNextUp && it > 0f }
