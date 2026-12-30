package com.nuvio.app.features.home

import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.addons.canBeRequestedWith
import com.nuvio.app.features.addons.requiredGenreDefault
import com.nuvio.app.features.catalog.fetchCatalogPage
import com.nuvio.app.core.poster.CustomPosterUrlRepository
import com.nuvio.app.core.poster.reapplyCustomPosterUrls
import com.nuvio.app.core.poster.withCustomPosterUrls
import com.nuvio.app.features.collection.Collection
import com.nuvio.app.features.collection.CollectionRepository
import com.nuvio.app.features.collection.CollectionSource
import com.nuvio.app.features.collection.TmdbCollectionSourceResolver
import com.nuvio.app.features.collection.builtin.LiveCollectionId
import com.nuvio.app.features.collection.catalogRouteKey
import com.nuvio.app.features.collection.findCollectionCatalog
import com.nuvio.app.features.home.personal.isPersonalKey
import com.nuvio.app.features.servers.ServerCatalog
import com.nuvio.app.features.trakt.TraktPublicListSourceResolver
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.absoluteValue
import kotlin.random.Random

object HomeRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null
    private var activeRequestKey: String? = null
    private var currentRequestKey: String? = null
    private var currentDefinitions: List<HomeCatalogDefinition> = emptyList()
    private var cachedSections: Map<String, HomeCatalogSection> = emptyMap()
    /** The rows Home makes by itself. They need no fetching here: whoever makes them hands them over whole. */
    private val _personalSections = MutableStateFlow<List<HomeCatalogSection>>(emptyList())
    internal val personalSections: StateFlow<List<HomeCatalogSection>> = _personalSections.asStateFlow()
    private var cachedCollectionHeroItems: List<MetaPreview> = emptyList()
    private var collectionHeroJob: Job? = null
    private var collectionHeroAnswered = false

    /** Whether the collections were asked for titles, with or without an answer. */
    private var collectionHeroAsked = false
    private var collectionHeroRequestKey: String? = null
    private var lastPublishedCatalogHeroEmpty: Boolean = true
    private var lastErrorMessage: String? = null
    private var restoredHome: RestoredHome? = null
    private var restoreJob: Job? = null
    private var saveJob: Job? = null
    private var savedSnapshot: HomeSnapshot? = null

    /** Shows the profile's last Home while its add-ons answer. Called when a profile opens. */
    private fun restoreLastHome() {
        restoreJob?.cancel()
        val owner = HomeSnapshotStore.currentOwner() ?: return
        restoreJob = scope.launch {
            val stored = HomeSnapshotStore.load(owner) ?: return@launch
            if (owner != HomeSnapshotStore.currentOwner()) return@launch
            val (personal, rows) = stored.rows.partition { isPersonalKey(it.section.key) }
            if (_personalSections.value.isEmpty() && personal.isNotEmpty()) setPersonalSections(personal.map { it.section })
            val addonCatalogs = HomeCatalogSettingsRepository.snapshot().addonCatalogs
            val snapshot = stored.copy(rows = if (addonCatalogs) rows else rows.filter { it.section.target !is CatalogTarget.Addon })
            if (cachedSections.isNotEmpty() || owner != HomeSnapshotStore.currentOwner()) return@launch
            savedSnapshot = stored
            restoredHome = RestoredHome(snapshot)
            applyCurrentSettings()
        }
    }

    /** Waits a moment, so the write never competes with the first scroll. */
    private fun saveHomeSoon() {
        val owner = HomeSnapshotStore.currentOwner() ?: return
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(HOME_SNAPSHOT_SAVE_DELAY_MS)
            val state = _uiState.value
            val cacheKeys = currentDefinitions.associate { it.key to it.cacheKey }
            val rows = state.sections.mapNotNull { section ->
                cacheKeys[section.key]?.let { HomeSnapshotRow(it, section) }
            } + _personalSections.value.map { HomeSnapshotRow(it.key, it) }
            val snapshot = HomeSnapshot(rows, state.heroItems)
            if (rows.isEmpty() || snapshot == savedSnapshot || owner != HomeSnapshotStore.currentOwner()) return@launch
            HomeSnapshotStore.save(owner, snapshot)
            savedSnapshot = snapshot
        }
    }

    /** Shows these rows, instead of the last ones, as the rows Home made by itself. */
    internal fun setPersonalSections(sections: List<HomeCatalogSection>) {
        HomeCatalogSettingsRepository.syncPersonalRows(sections)
        if (_personalSections.value == sections) return
        _personalSections.value = sections
        applyCurrentSettings()
        saveHomeSoon()
    }

    /** Every title of a row Home made by itself. */
    internal fun personalTitles(key: String): List<MetaPreview> =
        _personalSections.value.firstOrNull { it.key == key }?.items.orEmpty()

    fun refresh(
        addons: List<ManagedAddon>,
        force: Boolean = false,
        definitions: List<HomeCatalogDefinition>? = null,
    ) {
        val activeAddons = addons.enabledAddons()
        val requests = definitions ?: homeCatalogDefinitions(activeAddons)
        currentDefinitions = requests
        val requestCacheKeys = requests.mapTo(mutableSetOf(), HomeCatalogDefinition::cacheKey)
        cachedSections = cachedSections.filterKeys(requestCacheKeys::contains)
        val requestKey = requests.joinToString(separator = "|", transform = HomeCatalogDefinition::cacheKey)
        currentRequestKey = requestKey

        if (!force && activeRequestKey == requestKey && _uiState.value.isLoading) return
        activeRequestKey = requestKey

        if (requests.isEmpty()) {
            activeJob?.cancel()
            activeJob = null
            activeRequestKey = null
            cachedSections = emptyMap()
            lastErrorMessage = null
            publishCurrentState(
                isLoading = false,
                requestKey = requestKey,
            )
            ensureCollectionHeroFallback(
                addons = activeAddons,
                forceRefresh = force,
                refreshSources = true,
                requestKey = requestKey,
            )
            return
        }

        activeJob?.cancel()
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        activeJob = scope.launch {
            val settingsSnapshot = HomeCatalogSettingsRepository.snapshot()
            val prioritizedRequests = prioritizeDefinitions(
                definitions = requests,
                snapshot = settingsSnapshot,
            )
            val loadedSections = linkedMapOf<String, HomeCatalogSection>().apply {
                putAll(cachedSections)
            }
            val heroSourceKeys = prioritizedRequests
                .filter { definition ->
                    settingsSnapshot.heroEnabled &&
                        settingsSnapshot.preferences[definition.key]?.heroSourceEnabled != false
                }
                .mapTo(mutableSetOf(), HomeCatalogDefinition::cacheKey)
            val attemptedKeys = mutableSetOf<String>()
            var firstErrorMessage: String? = null
            var waiting = prioritizedRequests.size

            fun take(answer: Pair<HomeCatalogDefinition, Result<HomeCatalogSection>>) {
                val (request, result) = answer
                waiting--
                attemptedKeys += request.cacheKey
                result.getOrNull()?.let { loadedSections[request.cacheKey] = it }
                if (firstErrorMessage == null) firstErrorMessage = result.exceptionOrNull()?.message
            }

            // Each answer makes room for the next question, so a slow row holds no other one back.
            val answers = Channel<Pair<HomeCatalogDefinition, Result<HomeCatalogSection>>>(Channel.UNLIMITED)
            val turns = Semaphore(HOME_CATALOGS_AT_ONCE)
            val questions = prioritizedRequests.map { request ->
                launch(start = CoroutineStart.UNDISPATCHED) { // so that they take their turns in this order
                    turns.withPermit { answers.send(request to runCatching { request.toSection(forceRefresh = force) }) }
                }
            }
            // The rows on top come together, unless one of them takes long. Later ones come a few at a time.
            var awaited = questions.take(HOME_ROWS_ON_TOP)
            var patienceMs = HOME_TOP_ROWS_PATIENCE_MS
            while (waiting > 0) {
                take(answers.receive())
                withTimeoutOrNull(patienceMs) { awaited.joinAll() }
                while (true) take(answers.tryReceive().getOrNull() ?: break)
                awaited = questions
                patienceMs = HOME_ROWS_GATHER_MS
                if (activeRequestKey != requestKey) return@launch

                val heroSourcesResolved = attemptedKeys.containsAll(heroSourceKeys)
                cachedSections = loadedSections.toMap()
                lastErrorMessage = firstErrorMessage
                if (waiting > 0) {
                    publishCurrentState(
                        isLoading = true,
                        requestKey = requestKey,
                        heroSourcesResolved = heroSourcesResolved,
                    )
                }
            }

            if (activeRequestKey != requestKey) return@launch

            cachedSections = loadedSections.toMap()
            lastErrorMessage = firstErrorMessage
            activeRequestKey = null
            publishCurrentState(
                isLoading = false,
                requestKey = requestKey,
            )
            saveHomeSoon()
            ensureCollectionHeroFallback(
                addons = activeAddons,
                forceRefresh = force,
                refreshSources = true,
                requestKey = requestKey,
            )
        }
    }

    fun applyCurrentSettings() {
        publishCurrentState(
            isLoading = _uiState.value.isLoading,
            requestKey = currentRequestKey,
        )
        ensureCollectionHeroFallback(
            addons = AddonRepository.uiState.value.addons.enabledAddons(),
            forceRefresh = false,
            refreshSources = false,
            requestKey = currentRequestKey,
        )
    }

    fun clear() {
        activeJob?.cancel()
        activeJob = null
        activeRequestKey = null
        currentRequestKey = null
        currentDefinitions = emptyList()
        cachedSections = emptyMap()
        _personalSections.value = emptyList()
        cachedCollectionHeroItems = emptyList()
        collectionHeroJob?.cancel()
        collectionHeroJob = null
        collectionHeroAnswered = false
        collectionHeroAsked = false
        collectionHeroRequestKey = null
        lastPublishedCatalogHeroEmpty = true
        lastErrorMessage = null
        restoredHome = null
        savedSnapshot = null
        saveJob?.cancel()
        _uiState.value = HomeUiState()
        restoreLastHome()
    }

    private fun publishCurrentState(
        isLoading: Boolean,
        requestKey: String?,
        heroSourcesResolved: Boolean = !isLoading,
    ) {
        val snapshot = HomeCatalogSettingsRepository.snapshot()
        val preferences = snapshot.preferences
        val todayIsoDate = if (snapshot.hideUnreleasedContent) CurrentDateProvider.todayIsoDate() else null
        CustomPosterUrlRepository.ensureLoaded()
        val posterPattern = CustomPosterUrlRepository.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.HOME)
        fun HomeCatalogSection.withReleaseFilter(): HomeCatalogSection =
            if (todayIsoDate == null) this else filterReleasedItems(todayIsoDate)
        fun HomeCatalogSection.withPosterOverlay(): HomeCatalogSection =
            copy(items = items.reapplyCustomPosterUrls(posterPattern))

        val restored = restoredHome
        val loadedSections = currentDefinitions
            .sortedBy { definition -> preferences[definition.key]?.order ?: Int.MAX_VALUE }
            .mapNotNull { definition ->
                val preference = preferences[definition.key]
                if (preference?.enabled == false) return@mapNotNull null

                val section = (cachedSections[definition.cacheKey] ?: restored?.rows?.get(definition.cacheKey)?.section)
                    ?.withPosterOverlay()
                    ?.withReleaseFilter()
                    ?: return@mapNotNull null
                if (section.items.isEmpty()) return@mapNotNull null
                val customTitle = preference?.customTitle.orEmpty()
                section.copy(
                    title = customTitle.ifBlank { definition.titleFor(snapshot.showCatalogType) },
                )
            }

        val waitingRows = restored?.waitingRows(
            knownCacheKeys = currentDefinitions.mapTo(mutableSetOf(), HomeCatalogDefinition::cacheKey),
            pendingManifests = AddonRepository.pendingManifestUrls(),
        ).orEmpty().mapNotNull { row ->
            val section = row.section.withPosterOverlay().withReleaseFilter()
            section.takeIf { preferences[it.key]?.enabled != false && it.items.isNotEmpty() }
        }
        val personalSections = _personalSections.value.mapNotNull { section ->
            val preference = preferences[section.key]
            if (preference?.enabled == false) return@mapNotNull null
            section.withPosterOverlay().withReleaseFilter()
                .takeIf { it.items.isNotEmpty() }
                ?.copy(title = preference?.customTitle.orEmpty().ifBlank { section.title })
        }
        val sections = if (waitingRows.isEmpty() && personalSections.isEmpty()) {
            loadedSections
        } else {
            (loadedSections + waitingRows + personalSections).sortedBy { preferences[it.key]?.order ?: Int.MAX_VALUE }
        }
        val waitingItems = waitingRows.map { section ->
            HomeCatalogSettingsItem(
                key = section.key,
                defaultTitle = section.title,
                addonName = section.addonName,
                order = preferences[section.key]?.order ?: Int.MAX_VALUE,
            )
        }

        if (snapshot.heroEnabled && !heroSourcesResolved) {
            _uiState.value = HomeUiState(
                isLoading = isLoading,
                heroItems = _uiState.value.heroItems.ifEmpty { restored?.heroItems.orEmpty() },
                sections = sections,
                waitingItems = waitingItems,
                errorMessage = if (sections.isEmpty()) lastErrorMessage else null,
            )
            return
        }

        val catalogHeroItems = if (snapshot.heroEnabled) {
            val heroRandom = Random((requestKey?.hashCode() ?: 0).absoluteValue + 1)
            val personalSources = _personalSections.value.filter { preferences[it.key]?.heroSourceEnabled == true }
            (
                currentDefinitions
                    .filter { definition -> preferences[definition.key]?.heroSourceEnabled != false }
                    .mapNotNull { definition -> cachedSections[definition.cacheKey] } + personalSources
                )
                .map { section -> section.withPosterOverlay().withReleaseFilter() }
                .flatMap { section -> section.items }
                .distinctBy { item -> "${item.type}:${item.id}" }
                .shuffled(heroRandom)
                .take(HOME_HERO_ITEM_LIMIT)
        } else {
            emptyList()
        }
        val restoredHeroItems = restored?.heroItems?.takeIf { waitingRows.isNotEmpty() }.orEmpty()
        // The collections' titles take a moment too. Until then the last ones stay over the rows, instead of nothing.
        val lastHeroItems = restored?.heroItems?.takeIf { !collectionHeroAnswered && sections.isNotEmpty() }.orEmpty()
        lastPublishedCatalogHeroEmpty = snapshot.heroEnabled && catalogHeroItems.isEmpty() && restoredHeroItems.isEmpty()
        val heroItems = if (snapshot.heroEnabled) {
            catalogHeroItems
                .ifEmpty { cachedCollectionHeroItems }
                .ifEmpty { restoredHeroItems }
                .ifEmpty { lastHeroItems }
                .ifEmpty { if (collectionHeroAsked) personalSections.flatMap { it.items }.distinctBy { it.stableKey() }.take(HOME_HERO_ITEM_LIMIT) else emptyList() }
        } else {
            emptyList()
        }

        _uiState.value = HomeUiState(
            isLoading = isLoading,
            heroItems = heroItems,
            sections = sections,
            waitingItems = waitingItems,
            errorMessage = if (sections.isEmpty()) lastErrorMessage else null,
        )
    }

    private suspend fun HomeCatalogDefinition.toSection(forceRefresh: Boolean): HomeCatalogSection {
        serverConnectionId?.let { connectionId -> return toServerSection(connectionId) }
        CustomPosterUrlRepository.ensureLoaded()
        val pattern = CustomPosterUrlRepository.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.HOME)
        val page = fetchCatalogPage(
            manifestUrl = manifestUrl,
            type = type,
            catalogId = catalogId,
            genre = genre,
            maxItems = HOME_CATALOG_PREVIEW_FETCH_LIMIT,
            forceRefresh = forceRefresh,
        )
        val items = if (pattern.isNotBlank()) {
            page.items.withCustomPosterUrls(pattern)
        } else {
            page.items
        }
        if (items.isEmpty()) {
            return HomeCatalogSection(
                key = key,
                title = defaultTitle,
                subtitle = addonName,
                addonName = addonName,
                target = CatalogTarget.Addon(
                    manifestUrl = manifestUrl,
                    contentType = type,
                    catalogId = catalogId,
                    genre = genre,
                    supportsPagination = supportsPagination,
                ),
                items = emptyList(),
                availableItemCount = 0,
                hasMore = false,
            )
        }

        return HomeCatalogSection(
            key = key,
            title = defaultTitle,
            subtitle = addonName,
            addonName = addonName,
            target = CatalogTarget.Addon(
                manifestUrl = manifestUrl,
                contentType = type,
                catalogId = catalogId,
                genre = genre,
                supportsPagination = supportsPagination,
            ),
            items = items,
            availableItemCount = page.rawItemCount,
            hasMore = supportsPagination && page.nextSkip != null,
        )
    }

    private suspend fun HomeCatalogDefinition.toServerSection(connectionId: String): HomeCatalogSection {
        val target = CatalogTarget.Server(connectionId, catalogId, type)
        val page = ServerCatalog.page(target, skip = 0, limit = HOME_CATALOG_PREVIEW_FETCH_LIMIT)
        return HomeCatalogSection(
            key = key,
            title = defaultTitle,
            subtitle = addonName,
            addonName = addonName,
            target = target,
            items = page.items,
            availableItemCount = page.rawItemCount,
            hasMore = page.nextSkip != null,
        )
    }

    private fun ensureCollectionHeroFallback(
        addons: List<ManagedAddon>,
        forceRefresh: Boolean,
        refreshSources: Boolean,
        requestKey: String?,
    ) {
        if (!lastPublishedCatalogHeroEmpty) return
        val snapshot = HomeCatalogSettingsRepository.snapshot()
        if (!snapshot.heroEnabled) return
        val collections = enabledCollectionsForHero(snapshot)
        if (collections.isEmpty()) {
            cachedCollectionHeroItems = emptyList()
            collectionHeroRequestKey = null
            // All switched off, and not just still to be read: nobody else will answer.
            if (!collectionHeroAsked && CollectionRepository.collections.value.isNotEmpty()) {
                collectionHeroAsked = true
                publishCurrentState(isLoading = _uiState.value.isLoading, requestKey = requestKey)
            }
            return
        }

        val nextRequestKey = collectionHeroRequestKey(
            collections = collections,
            addons = addons,
            snapshot = snapshot,
            requestKey = requestKey,
        )
        if (!refreshSources && collectionHeroRequestKey == nextRequestKey) return

        collectionHeroJob?.cancel()
        collectionHeroRequestKey = nextRequestKey

        collectionHeroJob = scope.launch {
            val sources = collectionHeroSources(collections)
            val sourceResults = sources.map { source ->
                async {
                    runCatching {
                        source.resolveCollectionHeroItems(
                            addons = addons,
                            forceRefresh = forceRefresh,
                        )
                    }.getOrDefault(emptyList())
                }
            }.awaitAll()
            val random = Random((nextRequestKey.hashCode()).absoluteValue + 7)
            // Offline, or while an addon only starts, the ones that are there are better than none.
            val items = roundRobinCollectionHeroItems(sourceResults)
                .distinctBy { item -> item.stableKey() }
                .shuffled(random)
                .take(HOME_HERO_ITEM_LIMIT)
            collectionHeroAsked = true
            val hasSources = sources.any { source ->
                source.isTmdb || source.isTrakt || source.addonCatalogSource()?.let(addons::findCollectionCatalog) != null
            }
            if (items.isNotEmpty() || !hasSources) {
                cachedCollectionHeroItems = items
                collectionHeroAnswered = true
            }
            publishCurrentState(
                isLoading = _uiState.value.isLoading,
                requestKey = requestKey,
            )
        }
    }

    private fun enabledCollectionsForHero(snapshot: HomeCatalogSettingsSnapshot): List<Collection> {
        val preferences = snapshot.preferences
        return CollectionRepository.collections.value.onHome(snapshot.addonCatalogs)
            .filter { collection ->
                collection.folders.isNotEmpty() && collection.id != LiveCollectionId &&
                    preferences["collection_${collection.id}"]?.enabled != false
            }
            .sortedBy { collection ->
                preferences["collection_${collection.id}"]?.order ?: Int.MAX_VALUE
            }
    }

    private fun collectionHeroSources(collections: List<Collection>): List<CollectionSource> =
        collections
            .flatMap { collection -> collection.folders }
            .flatMap { folder -> folder.resolvedSources }
            .take(HOME_COLLECTION_HERO_SOURCE_LIMIT)

    private suspend fun CollectionSource.resolveCollectionHeroItems(
        addons: List<ManagedAddon>,
        forceRefresh: Boolean,
    ): List<MetaPreview> {
        val page = when {
            isTmdb -> TmdbCollectionSourceResolver.resolve(source = this, page = 1)
            isTrakt -> TraktPublicListSourceResolver.resolve(source = this, page = 1)
            else -> {
                val catalogSource = addonCatalogSource() ?: return emptyList()
                val resolvedCatalog = addons.findCollectionCatalog(catalogSource) ?: return emptyList()
                val genre = catalogSource.genre?.takeIf { it.isNotBlank() }
                    ?: resolvedCatalog.catalog.requiredGenreDefault()
                if (!resolvedCatalog.catalog.canBeRequestedWith(genre)) return emptyList()
                fetchCatalogPage(
                    manifestUrl = resolvedCatalog.addon.manifestUrl,
                    type = catalogSource.type,
                    catalogId = catalogSource.catalogId,
                    genre = genre,
                    maxItems = HOME_COLLECTION_HERO_SOURCE_ITEM_LIMIT,
                    forceRefresh = forceRefresh,
                )
            }
        }
        val items = page.items
        return if (HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent) {
            items.filterReleasedItems(CurrentDateProvider.todayIsoDate())
        } else {
            items
        }
    }

    private fun roundRobinCollectionHeroItems(sourceResults: List<List<MetaPreview>>): List<MetaPreview> {
        val iterators = sourceResults.filter { it.isNotEmpty() }.map { it.iterator() }
        if (iterators.isEmpty()) return emptyList()
        val merged = mutableListOf<MetaPreview>()
        var hasMore = true
        while (hasMore && merged.size < HOME_COLLECTION_HERO_SOURCE_LIMIT * HOME_COLLECTION_HERO_SOURCE_ITEM_LIMIT) {
            hasMore = false
            iterators.forEach { iterator ->
                if (iterator.hasNext()) {
                    merged.add(iterator.next())
                    hasMore = true
                }
            }
        }
        return merged
    }

    private fun collectionHeroRequestKey(
        collections: List<Collection>,
        addons: List<ManagedAddon>,
        snapshot: HomeCatalogSettingsSnapshot,
        requestKey: String?,
    ): String = buildString {
        append(requestKey.orEmpty())
        append("|hideUnreleased=")
        append(snapshot.hideUnreleasedContent)
        append("|collections=")
        collections.forEach { collection ->
            val preference = snapshot.preferences["collection_${collection.id}"]
            append(collection.id)
            append(":")
            append(preference?.order ?: Int.MAX_VALUE)
            append(":")
            collection.folders.forEach { folder ->
                append(folder.id)
                append("[")
                folder.resolvedSources.forEach { source ->
                    append(collectionSourceKey(source))
                    append(",")
                }
                append("]")
            }
            append(";")
        }
        append("|addons=")
        addons.forEach { addon ->
            append(addon.manifest?.id.orEmpty())
            append(":")
            append(addon.manifestUrl)
            append(":")
            append(addon.manifest?.catalogs?.size ?: 0)
            append(";")
        }
    }

    private fun collectionSourceKey(source: CollectionSource): String =
        source.catalogRouteKey()
}

private const val HOME_HERO_ITEM_LIMIT = 8
private const val HOME_COLLECTION_HERO_SOURCE_LIMIT = 6
private const val HOME_COLLECTION_HERO_SOURCE_ITEM_LIMIT = 8
private const val HOME_CATALOGS_AT_ONCE = 6
private const val HOME_ROWS_ON_TOP = 4
private const val HOME_TOP_ROWS_PATIENCE_MS = 300L
private const val HOME_ROWS_GATHER_MS = 200L
private const val HOME_CATALOG_PREVIEW_FETCH_LIMIT = 18

private fun prioritizeDefinitions(
    definitions: List<HomeCatalogDefinition>,
    snapshot: HomeCatalogSettingsSnapshot,
): List<HomeCatalogDefinition> {
    val orderedDefinitions = definitions.sortedBy { definition ->
        snapshot.preferences[definition.key]?.order ?: Int.MAX_VALUE
    }
    val (priority, remainder) = orderedDefinitions.partition { definition ->
        val preference = snapshot.preferences[definition.key]
        if (preference == null) {
            true
        } else {
            preference.enabled || (snapshot.heroEnabled && preference.heroSourceEnabled)
        }
    }
    return priority + remainder
}

private const val HOME_SNAPSHOT_SAVE_DELAY_MS = 1_500L
