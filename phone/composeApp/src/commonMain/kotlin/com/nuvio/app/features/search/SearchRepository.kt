package com.nuvio.app.features.search

import co.touchlab.kermit.Logger
import com.nuvio.app.core.i18n.localizedMediaTypeLabel
import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.AddonExtraProperty
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.addons.firstEnabledManifestError
import com.nuvio.app.features.addons.hasPendingEnabledManifests
import com.nuvio.app.features.servers.ServerCatalog
import com.nuvio.app.features.servers.ServerMediaKind
import com.nuvio.app.features.servers.serverMessage
import com.nuvio.app.features.servers.ServerRepository
import com.nuvio.app.features.catalog.CATALOG_PAGE_SIZE
import com.nuvio.app.features.catalog.CatalogPage
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.catalog.fetchCatalogPage
import com.nuvio.app.features.catalog.nextCatalogPaginationState
import com.nuvio.app.features.catalog.supportsPagination
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.filterReleasedItems
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.aisearch.inTurn
import com.nuvio.app.core.poster.CustomPosterScreen
import com.nuvio.app.core.poster.CustomPosterUrlRepository
import com.nuvio.app.core.poster.withCustomPosterUrls
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

internal fun <T> canReuseRequestState(
    forceRefresh: Boolean,
    requestKey: T,
    cachedRequestKey: T?,
): Boolean = !forceRefresh && requestKey == cachedRequestKey

private data class DiscoverRequestKey(
    val sources: List<DiscoverCatalogOption>,
    val hideUnreleasedContent: Boolean,
    val hasPendingAddonManifests: Boolean,
)

object SearchRepository {
    private val log = Logger.withTag("SearchRepository")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()
    private val _discoverUiState = MutableStateFlow(DiscoverUiState())
    val discoverUiState: StateFlow<DiscoverUiState> = _discoverUiState.asStateFlow()

    private var activeJob: Job? = null
    private var activeDiscoverJob: Job? = null
    private var lastRequestKey: String? = null
    private var discoverSources: List<DiscoverCatalogOption> = emptyList()
    private var discoverFeed = DiscoverFeed(emptyList())
    private var lastDiscoverRequestKey: DiscoverRequestKey? = null

    fun search(
        query: String,
        addons: List<ManagedAddon>,
        forceRefresh: Boolean = false,
    ) {
        val normalizedQuery = query.trim()
        if (normalizedQuery.isBlank()) {
            clear()
            return
        }

        val enabledAddons = addons.enabledAddons()
        val hasPendingAddonManifests = enabledAddons.hasPendingEnabledManifests()
        val addonManifestErrorMessage = enabledAddons.firstEnabledManifestError()
        val activeAddons = enabledAddons.filter { it.manifest != null }
        val serverSearches = ServerCatalog.searchTargets()
        if (activeAddons.isEmpty() && serverSearches.isEmpty()) {
            activeJob?.cancel()
            lastRequestKey = null
            _uiState.value = SearchUiState(
                isLoading = hasPendingAddonManifests,
                emptyStateReason = when {
                    hasPendingAddonManifests -> null
                    addonManifestErrorMessage != null -> SearchEmptyStateReason.RequestFailed
                    else -> SearchEmptyStateReason.NoActiveAddons
                },
                errorMessage = addonManifestErrorMessage,
            )
            return
        }

        val requests = buildSearchRequests(
            addons = activeAddons,
            query = normalizedQuery,
        )
        if (requests.isEmpty() && serverSearches.isEmpty()) {
            activeJob?.cancel()
            lastRequestKey = null
            _uiState.value = SearchUiState(
                isLoading = hasPendingAddonManifests,
                emptyStateReason = if (hasPendingAddonManifests) null else SearchEmptyStateReason.NoSearchCatalogs,
            )
            return
        }

        val requestKey = buildString {
            append(normalizedQuery.lowercase())
            append('|')
            append(HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent)
            append('|')
            append(hasPendingAddonManifests)
            append('|')
            append(
                requests.joinToString(separator = "|") { request ->
                    "${request.addon.manifestUrl}:${request.type}:${request.catalogId}"
                },
            )
            serverSearches.forEach { ref ->
                append("|server:${ref.connection.id}:${ref.kind.contentType}:")
                append(ref.connection.selectedLibraries(ref.kind).joinToString(",") { it.id })
            }
        }
        val loaders: List<suspend () -> HomeCatalogSection> =
            requests.map { request -> suspend { request.toSection(forceRefresh = forceRefresh) } } +
                serverSearches.map { ref ->
                    suspend {
                        ServerCatalog.searchSection(ref, normalizedQuery).also { section ->
                            require(section.items.isNotEmpty()) {
                                getString(Res.string.search_error_no_results_for_catalog, section.title)
                            }
                        }
                    }
                }
        if (canReuseRequestState(forceRefresh, requestKey, lastRequestKey)) return
        lastRequestKey = requestKey

        activeJob?.cancel()
        _uiState.value = SearchUiState(isLoading = true)

        activeJob = scope.launch {
            val resultChannel = Channel<IndexedSearchResult>(Channel.UNLIMITED)
            val jobs = loaders.mapIndexed { index, load ->
                launch {
                    runCatching { load() }
                        .fold(
                            onSuccess = { section ->
                                resultChannel.trySend(
                                    IndexedSearchResult(
                                        index = index,
                                        section = section,
                                    ),
                                )
                            },
                            onFailure = { error ->
                                if (error is CancellationException) throw error
                                resultChannel.trySend(
                                    IndexedSearchResult(
                                        index = index,
                                        error = error,
                                    ),
                                )
                            },
                        )
                }
            }
            val closeChannelJob = launch {
                jobs.joinAll()
                resultChannel.close()
            }
            val results = arrayOfNulls<IndexedSearchResult>(loaders.size)

            try {
                for (result in resultChannel) {
                    results[result.index] = result
                    val sections = results.orderedSections()
                    if (sections.isNotEmpty()) {
                        _uiState.value = SearchUiState(
                            isLoading = true,
                            sections = sections,
                        )
                    }
                }
            } finally {
                closeChannelJob.cancel()
                resultChannel.close()
            }

            val completedResults = results.filterNotNull()
            val sections = results.orderedSections()
            val firstFailure = completedResults.firstNotNullOfOrNull { result -> result.error?.let { it.serverMessage() ?: it.message } }
            val allFailed = completedResults.isNotEmpty() && completedResults.all { it.error != null }

            _uiState.value = SearchUiState(
                isLoading = sections.isEmpty() && hasPendingAddonManifests,
                sections = sections,
                emptyStateReason = when {
                    sections.isNotEmpty() -> null
                    hasPendingAddonManifests -> null
                    allFailed -> SearchEmptyStateReason.RequestFailed
                    else -> SearchEmptyStateReason.NoResults
                },
                errorMessage = if (allFailed) firstFailure else null,
            )
        }
    }

    fun clear() {
        activeJob?.cancel()
        lastRequestKey = null
        _uiState.value = SearchUiState()
    }

    fun reset() {
        activeJob?.cancel()
        activeDiscoverJob?.cancel()
        lastRequestKey = null
        discoverSources = emptyList()
        lastDiscoverRequestKey = null
        discoverFeed = DiscoverFeed(emptyList())
        _uiState.value = SearchUiState()
        _discoverUiState.value = DiscoverUiState()
    }

    fun refreshDiscover(
        addons: List<ManagedAddon>,
        forceRefresh: Boolean = false,
    ) {
        val enabledAddons = addons.enabledAddons()
        val hasPendingAddonManifests = enabledAddons.hasPendingEnabledManifests()
        val addonManifestErrorMessage = enabledAddons.firstEnabledManifestError()
        val activeAddons = enabledAddons.filter { it.manifest != null }
        val serverLibraries = ServerCatalog.titleLibraries()
        if (activeAddons.isEmpty() && serverLibraries.isEmpty()) {
            activeDiscoverJob?.cancel()
            discoverSources = emptyList()
            lastDiscoverRequestKey = null
            log.d { "Discover refresh aborted: no active addons" }
            _discoverUiState.value = DiscoverUiState(
                isLoading = hasPendingAddonManifests,
                emptyStateReason = when {
                    hasPendingAddonManifests -> null
                    addonManifestErrorMessage != null -> DiscoverEmptyStateReason.RequestFailed
                    else -> DiscoverEmptyStateReason.NoActiveAddons
                },
                errorMessage = addonManifestErrorMessage,
            )
            return
        }

        val sources = buildDiscoverSources(activeAddons) + serverLibraries.filter { it.library.kind != ServerMediaKind.MIXED }.map { ref ->
            DiscoverCatalogOption(
                key = ref.target.let { "server:${it.connectionId}:${it.libraryId}" },
                addonName = ServerRepository.sourceLabel(ref.connection),
                manifestUrl = "",
                type = ref.library.kind.contentType,
                catalogId = ref.library.id,
                catalogName = ref.title,
                supportsPagination = true,
                server = ref.target,
            )
        }
        val requestKey = DiscoverRequestKey(
            sources = sources,
            hideUnreleasedContent = HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent,
            hasPendingAddonManifests = hasPendingAddonManifests,
        )
        if (canReuseRequestState(forceRefresh, requestKey, lastDiscoverRequestKey)) return

        discoverSources = sources
        lastDiscoverRequestKey = requestKey
        if (sources.isEmpty()) {
            activeDiscoverJob?.cancel()
            log.d { "Discover refresh found no compatible discover catalogs" }
            _discoverUiState.value = DiscoverUiState(
                isLoading = hasPendingAddonManifests,
                emptyStateReason = if (hasPendingAddonManifests) null else DiscoverEmptyStateReason.NoDiscoverCatalogs,
            )
            return
        }
        val current = _discoverUiState.value
        discover(current.selectedType, current.selectedCatalogKey, current.selectedGenre, forceRefresh)
    }

    fun selectDiscoverType(type: String?) = discover(type, null, _discoverUiState.value.selectedGenre)

    fun selectDiscoverCatalog(catalogKey: String?) = with(_discoverUiState.value) { discover(selectedType, catalogKey, selectedGenre) }

    fun selectDiscoverGenre(genre: String?) = with(_discoverUiState.value) { discover(selectedType, selectedCatalogKey, genre) }

    /** Starts the mixed list anew. A choice that the sources no longer offer falls away. */
    private fun discover(type: String?, catalogKey: String?, genre: String?, forceRefresh: Boolean = false) {
        val types = discoverSources.map { it.type }.distinct().sortedBy { it.typeSortKey() }
        val selectedType = type?.takeIf(types::contains)
        val catalogs = discoverSources.filter { selectedType == null || it.type == selectedType }
        val catalog = catalogs.firstOrNull { it.key == catalogKey }
        val asked = catalog?.let(::listOf)
            ?: catalogs.filterNot { it.isAdult }.ifEmpty { if (selectedType != null) catalogs else emptyList() }
        val genres = genresIn(asked.map { it.genreOptions })
        val selectedGenre = genres.firstOrNull { it.plainGenre() == genre?.plainGenre() }
        // When every catalog needs a genre, each starts with its first.
        discoverFeed = asked.mapNotNull { it.asked(selectedGenre, alone = catalog != null) }
            .ifEmpty { asked.mapNotNull { it.asked(selectedGenre, alone = true) } }
            .groupBy { it.source.type }.values.let { DiscoverFeed(inTurn(it.toList())) }
        _discoverUiState.value = DiscoverUiState(
            typeOptions = types,
            selectedType = selectedType,
            catalogOptions = catalogs,
            selectedCatalogKey = catalog?.key,
            genreOptions = genres,
            selectedGenre = selectedGenre,
        )
        loadDiscoverFeed(forceRefresh)
    }

    fun loadMoreDiscover() {
        val current = _discoverUiState.value
        if (!current.isLoading && current.canLoadMore) loadDiscoverFeed(forceRefresh = false)
    }

    private fun buildSearchRequests(
        addons: List<ManagedAddon>,
        query: String,
    ): List<SearchCatalogRequest> =
        addons.mapNotNull { addon ->
            val manifest = addon.manifest ?: return@mapNotNull null
            addon to manifest
        }.flatMap { (addon, manifest) ->
            manifest.catalogs
                .filter { catalog -> catalog.supportsSearch() }
                .map { catalog ->
                    SearchCatalogRequest(
                        addon = addon,
                        catalogId = catalog.id,
                        catalogName = catalog.name,
                        type = catalog.type,
                        query = query,
                        supportsPagination = catalog.supportsPagination(),
                    )
                }
        }

    private fun buildDiscoverSources(addons: List<ManagedAddon>): List<DiscoverCatalogOption> =
        addons.mapNotNull { addon ->
            val manifest = addon.manifest ?: return@mapNotNull null
            addon to manifest
        }.flatMap { (addon, manifest) ->
            manifest.catalogs
                .filter { catalog -> catalog.supportsDiscover() }
                .map { catalog ->
                    val genreExtra = catalog.genreExtra()
                    DiscoverCatalogOption(
                        key = "${manifest.id}:${catalog.type}:${catalog.id}",
                        addonName = addon.displayTitle,
                        manifestUrl = addon.manifestUrl,
                        type = catalog.type,
                        catalogId = catalog.id,
                        catalogName = catalog.name,
                        genreOptions = genreExtra?.options.orEmpty(),
                        genreRequired = genreExtra?.isRequired == true,
                        supportsPagination = catalog.supportsPagination(),
                        isAdult = manifest.behaviorHints.adult,
                    )
                }
        }

    private suspend fun SearchCatalogRequest.toSection(forceRefresh: Boolean): HomeCatalogSection {
        val manifest = requireNotNull(addon.manifest)
        val page = fetchCatalogPage(
            manifestUrl = manifest.transportUrl,
            type = type,
            catalogId = catalogId,
            search = query,
            forceRefresh = forceRefresh,
        ).withUnreleasedFilter()
        CustomPosterUrlRepository.ensureLoaded()
        val posterPattern = CustomPosterUrlRepository.patternForScreen(CustomPosterScreen.SEARCH)
        val items = page.items.withCustomPosterUrls(posterPattern)
        require(items.isNotEmpty()) {
            getString(Res.string.search_error_no_results_for_catalog, catalogName)
        }

        return HomeCatalogSection(
            key = "${manifest.id}:search:$type:$catalogId:${query.lowercase()}",
            title = getString(Res.string.discover_catalog_context, catalogName, type.displayLabel()),
            subtitle = addon.displayTitle,
            addonName = addon.displayTitle,
            target = CatalogTarget.Addon(
                manifestUrl = manifest.transportUrl,
                contentType = type,
                catalogId = catalogId,
                supportsPagination = supportsPagination,
            ),
            items = items,
            availableItemCount = page.rawItemCount,
            hasMore = supportsPagination && page.nextSkip != null,
        )
    }

    /** Asks the next few catalogs in the queue for a page each, and mixes what they send. */
    private fun loadDiscoverFeed(forceRefresh: Boolean) {
        activeDiscoverJob?.cancel()
        val feed = discoverFeed
        _discoverUiState.update { it.copy(isLoading = true, emptyStateReason = null, errorMessage = null) }
        activeDiscoverJob = scope.launch {
            var failure: Throwable? = null
            var items = _discoverUiState.value.items
            val shown = items.size
            val catalogOf = _discoverUiState.value.catalogOf.toMutableMap()
            CustomPosterUrlRepository.ensureLoaded()
            val pattern = CustomPosterUrlRepository.patternForScreen(CustomPosterScreen.SEARCH)
            while (feed.queue.isNotEmpty() && items.size == shown) {
                val asked = feed.queue.take(DISCOVER_CATALOGS_AT_ONCE)
                val pages = asked.map { position ->
                    async {
                        try {
                            position.page(forceRefresh)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            log.w(error) { "Discover request failed catalogKey=${position.source.key}" }
                            failure = error
                            null
                        }
                    }
                }.awaitAll()
                ensureActive()
                val known = items.mapTo(mutableSetOf()) { it.stableKey() }
                feed.queue = feed.queue.drop(asked.size) + asked.zip(pages).mapNotNull { (position, page) ->
                    page?.let { position.after(it, isNew = page.items.any { item -> item.stableKey() !in known }) }
                }
                asked.zip(pages).forEach { (position, page) -> page?.items?.forEach { catalogOf.getOrPut(it.titleKey()) { position.source.key } } }
                items = (items + inTurn(pages.map { it?.items.orEmpty() }).withCustomPosterUrls(pattern)).withoutCopies()
            }
            val loaded = items
            _discoverUiState.update {
                // Another choice was made meanwhile.
                if (feed !== discoverFeed) return@update it
                it.copy(
                    items = loaded,
                    isLoading = false,
                    canLoadMore = feed.queue.isNotEmpty(),
                    catalogOf = catalogOf,
                    hasUnaskedCatalogs = feed.queue.any { position -> position.skip == 0 },
                    emptyStateReason = when {
                        loaded.isNotEmpty() -> null
                        failure != null -> DiscoverEmptyStateReason.RequestFailed
                        else -> DiscoverEmptyStateReason.NoResults
                    },
                    errorMessage = failure?.takeIf { loaded.isEmpty() }?.message,
                )
            }
        }
    }
}

/** The catalogs still to ask, each with where to go on. */
private class DiscoverFeed(var queue: List<DiscoverPosition>)

/** How far a catalog of the mixed list has been read. */
private data class DiscoverPosition(
    val source: DiscoverCatalogOption,
    val genre: String?,
    val skip: Int = 0,
    val duplicatePages: Int = 0,
) {
    suspend fun page(forceRefresh: Boolean): CatalogPage =
        if (source.server != null) {
            ServerCatalog.page(source.server, skip = skip)
        } else {
            fetchCatalogPage(
                manifestUrl = source.manifestUrl,
                type = source.type,
                catalogId = source.catalogId,
                genre = genre,
                skip = skip.takeIf { it > 0 },
                forceRefresh = forceRefresh,
            )
        }.withUnreleasedFilter()

    /** Where to go on, or null at the end of the catalog. */
    fun after(page: CatalogPage, isNew: Boolean): DiscoverPosition? {
        val next = nextCatalogPaginationState(
            supportsPagination = source.supportsPagination || page.rawItemCount >= CATALOG_PAGE_SIZE,
            requestedSkip = skip,
            page = page,
            loadedNewItems = isNew,
            consecutiveDuplicatePages = duplicatePages,
        )
        return next.nextSkip?.let { copy(skip = it, duplicatePages = next.consecutiveDuplicatePages) }
    }
}

/** Null when this catalog can't be asked for [genre], or not without one unless it is the only one. */
private fun DiscoverCatalogOption.asked(genre: String?, alone: Boolean): DiscoverPosition? {
    val own = genre?.let { wanted -> genreOptions.firstOrNull { it.plainGenre() == wanted.plainGenre() } }
    return when {
        genre != null -> own?.let { DiscoverPosition(this, it) }
        !genreRequired -> DiscoverPosition(this, null)
        alone -> DiscoverPosition(this, genreOptions.firstOrNull())
        else -> null
    }
}

private const val DISCOVER_CATALOGS_AT_ONCE = 6

private data class IndexedSearchResult(
    val index: Int,
    val section: HomeCatalogSection? = null,
    val error: Throwable? = null,
)

private fun Array<IndexedSearchResult?>.orderedSections(): List<HomeCatalogSection> =
    mapNotNull { result -> result?.section }

private fun CatalogPage.withUnreleasedFilter(): CatalogPage {
    if (!HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent) return this
    val filteredItems = items.filterReleasedItems(CurrentDateProvider.todayIsoDate())
    return if (filteredItems.size == items.size) this else copy(items = filteredItems)
}

private data class SearchCatalogRequest(
    val addon: ManagedAddon,
    val catalogId: String,
    val catalogName: String,
    val type: String,
    val query: String,
    val supportsPagination: Boolean,
)

internal fun AddonCatalog.supportsSearch(): Boolean =
    extra.any { property -> property.name == "search" } &&
        extra.none { property -> property.isRequired && property.name != "search" }

internal fun AddonCatalog.supportsDiscover(): Boolean {
    if (extra.any { property -> property.name == "search" && property.isRequired }) {
        return false
    }

    return extra.none { property ->
        when (property.name) {
            "genre" -> property.isRequired && property.options.isEmpty()
            "skip" -> false
            "search" -> false
            else -> property.isRequired
        }
    }
}

private fun AddonCatalog.genreExtra(): AddonExtraProperty? =
    extra.firstOrNull { property -> property.name == "genre" }

private fun String.displayLabel(): String =
    localizedMediaTypeLabel(this)

internal fun String.typeSortKey(): String =
    when (lowercase()) {
        "movie" -> "0_movie"
        "series" -> "1_series"
        "anime" -> "2_anime"
        else -> "9_$this"
    }
