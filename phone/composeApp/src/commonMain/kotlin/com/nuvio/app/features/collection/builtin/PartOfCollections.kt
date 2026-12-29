package com.nuvio.app.features.collection.builtin

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioShelfSection
import com.nuvio.app.core.ui.PosterLandscapeAspectRatio
import com.nuvio.app.core.ui.landscapePosterWidth
import com.nuvio.app.core.ui.nuvioHorizontalScrollBleed
import com.nuvio.app.core.ui.posterCardClickable
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.features.collection.Collection
import com.nuvio.app.features.collection.CollectionRepository
import com.nuvio.app.features.collection.TmdbCollectionSourceType
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.TitleMarks
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.collection_part_of
import org.jetbrains.compose.resources.stringResource

private const val MostFolders = 14

/** The folders of these collections that [meta] is in, the closest first: its franchise before its country, its genres last. */
internal fun List<Collection>.with(meta: MetaDetails): List<FoundFolder> =
    flatMap { collection -> collection.folders.map { FoundFolder(collection, it) } }
        .filter { it.folder.resolvedSources.isNotEmpty() && !isSeasonalCollectionId(it.collection.id) }
        .mapNotNull { found -> builtInFolder(found.folder.id)?.closenessTo(meta)?.let { it to found } }
        .sortedBy { it.first }
        .map { it.second }
        .distinctBy { it.folder.id }
        .take(MostFolders)

/** How close [meta] is to this folder, from 0 for its franchise. Null when it isn't in it. */
private fun BuiltInFolder.closenessTo(meta: MetaDetails): Int? {
    val marks = meta.marks ?: TitleMarks(isSeries = meta.type == "series")
    // Without TMDB the names are all there is.
    val name = (title as? BuiltInTitle.Name)?.text
    fun List<String>.name() = name != null && any { it.equals(name, ignoreCase = true) }
    fun has(ids: String) = ids.split(',').all { it.toIntOrNull() in marks.genres }
    return when (query) {
        is BuiltInQuery.Tmdb -> when (query.type) {
            TmdbCollectionSourceType.COLLECTION -> 0.takeIf { marks.franchise == query.id }
            TmdbCollectionSourceType.NETWORK -> 1.takeIf { query.id in marks.networks || meta.networks.map { it.name }.name() }
            TmdbCollectionSourceType.COMPANY -> 2.takeIf { query.id in marks.companies || meta.productionCompanies.map { it.name }.name() }
            TmdbCollectionSourceType.DIRECTOR -> 3.takeIf { query.id in marks.directors || meta.director.name() }
            else -> null
        }
        is BuiltInQuery.Discover -> 5.takeIf {
            query.series && marks.keywords.any { it.isWord(query.keyword.orEmpty()) } && query.genres?.let(::has) != false
        }
        is BuiltInQuery.Asked -> {
            val filters = query.movies ?: query.series
            val star = filters?.withCast?.toIntOrNull()
            when {
                star != null -> 4.takeIf { star in marks.cast || (marks.cast.isEmpty() && meta.cast.take(8).map { it.name }.name()) }
                // Anime has a genre of films and one of series for the same thing, so only the plainest folders count.
                id == "anime-series" || id == "anime-films" ->
                    6.takeIf { marks.language == "ja" && 16 in marks.genres && marks.isSeries == (id == "anime-series") }
                !id.startsWith("world-") -> null
                filters?.withOriginCountry != null -> 7.takeIf { marks.countries.firstOrNull() == filters.withOriginCountry }
                else -> 7.takeIf { marks.language != null && marks.language in filters?.withOriginalLanguage.orEmpty().split('|') }
            }
        }
        is BuiltInQuery.Years -> 8.takeIf { (meta.releaseInfo?.take(4)?.toIntOrNull() ?: 0) in (query.from ?: 1)..query.to }
        is BuiltInQuery.Genres -> if (query.preferTmdb) {
            null // a mood is more than its genres
        } else {
            val named = meta.genres.any { genre -> query.names.any { it.equals(genre, ignoreCase = true) } }
            9.takeIf { named || if (marks.isSeries) query.tmdbSeries?.let(::has) == true else has(query.tmdbMovie) }
        }
        is BuiltInQuery.Live, is BuiltInQuery.LiveTv -> null
    }
}

/** TMDB tells keywords with one name apart by a note, as in "spy (intelligence)". */
private fun String.isWord(word: String): Boolean = startsWith(word, ignoreCase = true) && drop(word.length).let { it.isEmpty() || it.startsWith(" (") }

@Composable
internal fun rememberCollectionsWith(meta: MetaDetails): List<FoundFolder> {
    val collections by CollectionRepository.collections.collectAsStateWithLifecycle()
    return remember(collections, meta.marks, meta.genres, meta.networks, meta.productionCompanies, meta.director, meta.cast, meta.releaseInfo) {
        collections.with(meta)
    }
}

/** The collections a title is in, as their own tiles: from one film to everything like it. */
@Composable
internal fun PartOfCollections(meta: MetaDetails, showHeader: Boolean, horizontalScrollPadding: Dp) {
    val found = rememberCollectionsWith(meta)
    val links = LocalCollectionLinks.current
    if (found.isEmpty() || links == null) return
    val style = rememberPosterCardStyleUiState()
    NuvioShelfSection(
        title = if (showHeader) stringResource(Res.string.collection_part_of) else "",
        entries = found,
        rowContentPadding = PaddingValues(horizontal = horizontalScrollPadding),
        rowModifier = Modifier.nuvioHorizontalScrollBleed(horizontalScrollPadding),
        key = { it.folder.id },
    ) { (collection, folder) ->
        FolderCover(
            folder,
            Modifier
                .width(landscapePosterWidth(style.widthDp))
                .aspectRatio(PosterLandscapeAspectRatio)
                .clip(RoundedCornerShape(style.cornerRadiusDp.dp))
                .semantics { contentDescription = folder.title }
                .posterCardClickable(onClick = { links.open(collection.id, folder.id) }, onLongClick = null),
            showTitle = true,
        )
    }
}
