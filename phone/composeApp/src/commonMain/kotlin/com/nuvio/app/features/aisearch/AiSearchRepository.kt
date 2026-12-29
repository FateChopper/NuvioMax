package com.nuvio.app.features.aisearch

import com.nuvio.app.core.poster.CustomPosterScreen
import com.nuvio.app.core.poster.CustomPosterUrlRepository
import com.nuvio.app.core.poster.withCustomPosterUrls
import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.catalog.fetchCatalogPage
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.filterReleasedItems
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.search.supportsSearch
import com.nuvio.app.features.servers.ServerCatalog
import com.nuvio.app.features.servers.ServerMediaKind
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/** One place to look a title up: an add-on's search catalog or a media server. */
internal class AiSearchSource(
    val isSeries: Boolean,
    val search: suspend (title: String) -> List<MetaPreview>,
)

object AiSearchRepository {
    private const val PARALLEL_LOOKUPS = 4
    private const val LOOKUP_TIMEOUT_MS = 10_000L
    private const val PAUSE_MS = 900L
    private const val SHORTEST_REQUEST = 3

    /** How long the page says it is searching while slow add-ons are read. What they have is added after that too. */
    private const val PATIENCE_MS = 12_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _uiState = MutableStateFlow(AiSearchUiState())
    val uiState: StateFlow<AiSearchUiState> = _uiState.asStateFlow()

    private val _setup = MutableStateFlow<AiSearchSetup>(AiSearchSetup.Checking)
    val setup: StateFlow<AiSearchSetup> = _setup.asStateFlow()

    internal var ai: PhoneAi? = phoneAi()

    /** False where the large model should not even be offered. */
    val isOffered: Boolean get() = ai != null

    private var activeJob: Job? = null
    private var submitted: CompletableDeferred<Unit>? = null
    private var setupJob: Job? = null
    private var searchedFrom: List<String> = emptyList()

    /** Finds out whether the phone's AI can be used. Never starts a download the user didn't ask for. */
    fun checkSetup() {
        if (setupJob?.isActive == true) return
        setupJob = scope.launch {
            _setup.value = when (ai?.status()) {
                PhoneAiStatus.Ready -> AiSearchSetup.Ready
                PhoneAiStatus.NeedsDownload -> AiSearchSetup.NeedsDownload()
                // Started earlier, perhaps before the app was last closed.
                PhoneAiStatus.Downloading -> follow(ai!!)
                PhoneAiStatus.Unavailable, null -> AiSearchSetup.Unavailable
            }
        }
    }

    fun download() {
        val ai = ai ?: return
        if (setupJob?.isActive == true) return
        setupJob = scope.launch { _setup.value = follow(ai) }
    }

    private suspend fun follow(ai: PhoneAi): AiSearchSetup {
        _setup.value = AiSearchSetup.Downloading(null)
        return try {
            ai.download().collect { _setup.value = AiSearchSetup.Downloading(it) }
            AiSearchSetup.Ready
        } catch (error: AiSearchException) {
            AiSearchSetup.NeedsDownload(error.problem)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // The phone's download manager can be switched off or refuse the file.
            AiSearchSetup.NeedsDownload(AiSearchProblem.DownloadFailed)
        }
    }

    /** Stops a running download, or deletes the model to free its space. */
    fun removeModel() {
        val ai = ai ?: return
        val running = setupJob
        stopThinking()
        setupJob = scope.launch {
            running?.cancelAndJoin()
            ai.remove()
            _setup.value = AiSearchSetup.NeedsDownload()
        }
    }

    /**
     * Adds what the AI finds for [request] to a search. Titles that are about the same thing come at once. The large
     * model, where there is one, is asked when typing has paused, or sooner after [submit].
     */
    fun search(request: String, addons: List<ManagedAddon>, again: Boolean = false) {
        val wanted = request.trim()
        val from = addons.enabledAddons().mapNotNull { it.manifest?.transportUrl }
        if (!again && wanted == _uiState.value.request && from == searchedFrom) return
        searchedFrom = from
        search(wanted, sourcesFrom(addons)) { TitlePool.of(addons) }
    }

    internal fun search(request: String, sources: List<AiSearchSource>, pool: suspend () -> List<PooledTitle>) {
        activeJob?.cancel()
        _uiState.value = AiSearchUiState(request, isLoading = request.isNotEmpty())
        if (request.isEmpty()) return
        val submitted = CompletableDeferred<Unit>()
        this.submitted = submitted
        activeJob = scope.launch {
            val alike = launch { findAlike(request, pool()) }
            withTimeoutOrNull(PAUSE_MS) { submitted.await() }
            val ai = ai
            if (ai != null && request.length >= SHORTEST_REQUEST && ai.status() == PhoneAiStatus.Ready) {
                answer(ai, request, sources, pool)
            }
            withTimeoutOrNull(PATIENCE_MS) { alike.join() }
            publish(request) { it.copy(isLoading = false) }
        }
    }

    /** The user is done typing. */
    fun submit() {
        submitted?.complete(Unit)
    }

    /** A film begins, which needs the memory and the graphics chip. What was found so far stays. */
    fun stopThinking() {
        activeJob?.cancel()
        _uiState.update { it.copy(isLoading = false) }
        TitlePool.rest()
    }

    private suspend fun findAlike(request: String, pool: List<PooledTitle>) {
        val titles = pool.alike(request, TitlePool.meaning(), CurrentDateProvider.todayIsoDate().year())
        publish(request) { it.copy(alike = titles.wanted()) }
    }

    /**
     * Asks twice: which titles the AI knows for [request], and which of the newest titles in the pool fit it, because
     * the AI has never heard of those.
     */
    private suspend fun answer(
        ai: PhoneAi,
        request: String,
        sources: List<AiSearchSource>,
        pool: suspend () -> List<PooledTitle>,
    ) = coroutineScope {
        val known = MutableStateFlow(emptyMap<Int, MetaPreview>())
        val new = MutableStateFlow(emptyList<MetaPreview>())
        // Read inside the change: of two titles found at once, the later one to show must not take the other away.
        fun showSoFar() = publish(request) {
            // The best known title stays first, in case one particular title was meant.
            val titles = inTurn(listOf(known.value.entries.sortedBy { it.key }.map { it.value }, new.value))
            it.copy(titles = titles.distinctBy(MetaPreview::stableKey).wanted())
        }
        // Each title is looked up as soon as the AI has written it down.
        var place = 0
        val permits = Semaphore(PARALLEL_LOOKUPS)
        ai.suggestTitles(request).unlessItFails().collect { suggestion ->
            val at = place++
            launch {
                val item = permits.withPermit { firstMatch(suggestion, sources) } ?: return@launch
                known.update { it + (at to item) }
                showSoFar()
            }
        }
        // One question at a time: the phone runs one model.
        val newest = pool().newest(request, TitlePool.meaning(), CurrentDateProvider.todayIsoDate())
        if (newest.isEmpty()) return@coroutineScope
        ai.pickFrom(newest, request).unlessItFails().collect { pick ->
            new.update { it + pick }
            showSoFar()
        }
    }

    /** When the large model fails, what was found until then stands, and so does everything else. */
    private fun <T> Flow<T>.unlessItFails(): Flow<T> = catch { if (it !is AiSearchException) throw it }

    private fun List<MetaPreview>.wanted(): List<MetaPreview> =
        if (HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent) filterReleasedItems(CurrentDateProvider.todayIsoDate()) else this

    fun clear() {
        activeJob?.cancel()
        _uiState.value = AiSearchUiState()
    }

    /** Nothing changes when another request has taken over, or the search was cleared. */
    private fun publish(request: String, change: (AiSearchUiState) -> AiSearchUiState) =
        _uiState.update { if (it.request == request) change(it) else it }

    private suspend fun firstMatch(suggestion: AiSuggestion, sources: List<AiSearchSource>): MetaPreview? =
        // The AI mixes up films and series, so the other kind is worth a look too.
        sources.sortedBy { it.isSeries != suggestion.isSeries }.firstNotNullOfOrNull { source ->
            val candidates = try {
                withTimeoutOrNull(LOOKUP_TIMEOUT_MS) { source.search(suggestion.title) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
            candidates?.let { bestMatch(suggestion, it) }
        }

    private fun sourcesFrom(addons: List<ManagedAddon>): List<AiSearchSource> {
        val catalogs = addons.enabledAddons().flatMap { addon ->
            val manifest = addon.manifest ?: return@flatMap emptyList()
            manifest.catalogs
                .filter { it.supportsSearch() && it.type in TITLE_TYPES }
                .map { catalog ->
                    AiSearchSource(isSeries = catalog.type != "movie") { title ->
                        catalogTitles(manifest.transportUrl, catalog, search = title)
                    }
                }
        }
        val servers = ServerCatalog.searchTargets()
            .filter { it.kind == ServerMediaKind.MOVIE || it.kind == ServerMediaKind.SERIES }
            .map { target ->
                AiSearchSource(isSeries = target.kind == ServerMediaKind.SERIES) { title ->
                    ServerCatalog.searchSection(target, title).items
                }
            }
        return catalogs + servers
    }
}

/** The catalogs that hold films and series. */
internal val TITLE_TYPES = setOf("movie", "series", "anime")

/** One page of [catalog], with the same custom posters as normal search. */
internal suspend fun catalogTitles(
    transportUrl: String,
    catalog: AddonCatalog,
    genre: String? = null,
    search: String? = null,
): List<MetaPreview> {
    val items = fetchCatalogPage(transportUrl, catalog.type, catalog.id, genre = genre, search = search).items
    CustomPosterUrlRepository.ensureLoaded()
    return items.withCustomPosterUrls(CustomPosterUrlRepository.patternForScreen(CustomPosterScreen.SEARCH))
}
