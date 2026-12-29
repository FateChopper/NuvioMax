package com.nuvio.app.features.aisearch

import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.isUnreleased
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.search.isGenre
import com.nuvio.app.features.search.supportsDiscover
import com.nuvio.app.features.search.titleKey
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.WatchProgressClock
import kotlin.concurrent.Volatile
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import nuvio.composeapp.generated.resources.Res

private const val MAX_PAGES = 24
private const val PARALLEL_PAGES = 4
private const val PAGE_TIMEOUT_MS = 10_000L

/** Below this, titles have little to do with what was asked. */
private const val LEAST_ALIKE = 0.33f
private const val MAX_ALIKE = 24

/** What the large model reads along with the question: it takes a second for each few of them on a phone. */
private const val MAX_NEW = 24

/** A title, and the point that stands for what it is about. */
internal class PooledTitle(val item: MetaPreview, val about: FloatArray?)

/** One catalog page to read titles from. */
internal class PoolPage(val priority: Int, val load: suspend () -> List<MetaPreview>)

/**
 * The popular and the newest titles of the user's add-ons, about two thousand of them. Search finds those that are
 * about what was typed, even when no word is the same. Read once, the first time something is searched.
 */
internal object TitlePool {
    private const val RETRY_MS = 60_000L

    /** One read of the add-ons, which every search that needs it waits for. */
    private class Reading(val key: Any, val begunAtMs: Long, val titles: Deferred<List<PooledTitle>>)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()
    private var reading: Reading? = null
    @Volatile
    private var titles: List<PooledTitle> = emptyList()
    @Volatile
    private var model: Meaning? = null

    suspend fun meaning(): Meaning = lock.withLock {
        model ?: Meaning(Res.readBytes("files/meaning.bin")).also { model = it }
    }

    suspend fun of(addons: List<ManagedAddon>): List<PooledTitle> {
        val today = CurrentDateProvider.todayIsoDate()
        val wanted = addons.enabledAddons().mapNotNull { it.manifest?.transportUrl } + today
        val now = WatchProgressClock.nowEpochMs()
        val current = lock.withLock {
            // Without a connection there is nothing to keep, so it is tried again after a while.
            reading?.takeIf { it.key == wanted && (it.titles.isActive || titles.isNotEmpty() || now - it.begunAtMs in 0..RETRY_MS) }
                ?: Reading(wanted, now, scope.async { read(addons, today) }).also {
                    reading?.titles?.cancel()
                    reading = it
                }
        }
        return current.titles.await()
    }

    private suspend fun read(addons: List<ManagedAddon>, today: String): List<PooledTitle> {
        val read = pooled(readPages(poolPages(addons, today.year())), meaning())
        coroutineContext.ensureActive() // a newer read may have taken over
        titles = read
        return read
    }

    /** Gives back the memory of the model, which is read again in a moment. */
    fun rest() {
        model = null
    }

    /** What is known already, without waiting for anything. */
    fun genresOf(item: MetaPreview): List<String> =
        titles.firstOrNull { it.item.titleKey() == item.titleKey() }?.item?.genres.orEmpty()
}

internal fun pooled(items: List<MetaPreview>, meaning: Meaning): List<PooledTitle> = items.map { item ->
    PooledTitle(item, meaning.of("${item.name}. ${item.genres.joinToString(" ")}. ${item.description.orEmpty()}"))
}

/** The pages of the user's add-ons that tell most about what there is: the newest, the most popular, and by genre. */
internal fun poolPages(addons: List<ManagedAddon>, year: Int): List<PoolPage> =
    addons.enabledAddons().flatMap { addon ->
        val manifest = addon.manifest?.takeUnless { it.behaviorHints.adult } ?: return@flatMap emptyList()
        manifest.catalogs
            .filter { it.type in TITLE_TYPES && it.supportsDiscover() }
            .flatMap { catalog ->
                catalog.poolGenres(year).map { (genre, priority) ->
                    PoolPage(priority) { catalogTitles(manifest.transportUrl, catalog, genre = genre) }
                }
            }
    }.sortedBy(PoolPage::priority).take(MAX_PAGES)

/** The genre filters to read this catalog with, null for none, each with how promising it is (lowest first). */
internal fun AddonCatalog.poolGenres(year: Int): List<Pair<String?, Int>> {
    val genre = extra.firstOrNull { it.name == "genre" }
    val options = genre?.options.orEmpty()
    // Some catalogs, such as Cinemeta's "New", are filtered by year instead of by genre.
    val years = listOf(year, year - 1).map(Int::toString).filter(options::contains)
    if (years.isNotEmpty()) return years.map { it to 0 }
    val genres = options.filterNot { it.matches(aYear) }.mapIndexed { index, option -> option to 2 + index }
    return if (genre?.isRequired == true) genres else listOf(null to 1) + genres
}

/** All titles on [pages], one from each in turn. A page that fails is left out. */
internal suspend fun readPages(pages: List<PoolPage>): List<MetaPreview> {
    val permits = Semaphore(PARALLEL_PAGES)
    val loaded = coroutineScope {
        pages.map { page ->
            async {
                permits.withPermit {
                    try {
                        withTimeoutOrNull(PAGE_TIMEOUT_MS) { page.load() }.orEmpty()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            }
        }.awaitAll()
    }
    return inTurn(loaded).distinctBy { it.stableKey() }
}

/** The first of each list, then the second of each, and so on. */
internal fun <T> inTurn(lists: List<List<T>>): List<T> =
    (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { index -> lists.mapNotNull { it.getOrNull(index) } }

private val kinds = mapOf(
    "movie" to false, "movies" to false, "film" to false, "films" to false,
    "series" to true, "show" to true, "shows" to true, "tv" to true,
)
private val newWords = setOf("new", "newest", "latest", "recent")
private val smallWords = setOf("", "a", "an", "the", "of", "from", "in", "some", "good", "best", "popular", "great")
private val notInWords = Regex("""[^\p{L}\p{N}]+""")
private val decade = Regex("""\b(?:(?:19|20)\d0|[1-9]0)'?s\b""")

/** What a request says about the kind and the years of the titles, and what is left of it then. */
internal data class Wish(val series: Boolean?, val years: IntRange?, val about: String)

internal fun wishIn(request: String, thisYear: Int): Wish {
    var rest = request.lowercase()
    fun take(what: Regex): String? = what.find(rest)?.value?.also { rest = rest.replaceFirst(it, " ") }
    val years = take(decade)?.filter(Char::isDigit)?.toInt()?.let { from ->
        val start = if (from >= 1000) from else if (from <= thisYear % 100) 2000 + from else 1900 + from
        start..start + 9
    }
        ?: take(aYear)?.toInt()?.let { it..it }
        ?: if (take(Regex("""\bthis year\b""")) != null) thisYear..thisYear else null
    val words = rest.split(Regex("""\s+""")).filter(String::isNotEmpty)
    val series = words.mapNotNull(kinds::get).distinct().singleOrNull()
    val asksForNew = words.any(newWords::contains)
    return Wish(
        series = series,
        years = years ?: if (asksForNew) thisYear - 1..thisYear else null,
        about = words.filterNot { it in kinds || it in newWords }.joinToString(" "),
    )
}

/** The titles about what was asked, the closest first. */
internal fun List<PooledTitle>.alike(request: String, meaning: Meaning, thisYear: Int): List<MetaPreview> {
    val wish = wishIn(request, thisYear)
    val suited = filter { title ->
        (wish.series == null || wish.series == (title.item.type != "movie")) &&
            (wish.years == null || title.item.year() in wish.years)
    }
    // "New movies" and "movies from the 90s" say it all.
    val asked = wish.about.split(notInWords).filterNot(smallWords::contains).joinToString(" ")
    if (asked.isEmpty()) {
        return if (wish.years == null && wish.series == null) emptyList() else suited.take(MAX_ALIKE).map { it.item }
    }
    // A genre finds all that is of it, first what is popular.
    val ofGenre = suited.map { it.item }.filter { item -> item.genres.any { it.isGenre(asked) } }
    val closest = meaning.of(wish.about)?.let { suited.closest(it, MAX_ALIKE, LEAST_ALIKE) }.orEmpty()
    return (ofGenre + closest).distinctBy { it.stableKey() }.take(MAX_ALIKE)
}

/** The titles of this year and last that are out by [today] and closest to the request, for the large model. */
internal fun List<PooledTitle>.newest(request: String, meaning: Meaning, today: String): List<MetaPreview> {
    val new = filter { it.item.isNew(today) }
    val about = meaning.of(request) ?: return new.take(MAX_NEW).map { it.item }
    return new.closest(about, MAX_NEW, least = -1f)
}

private fun List<PooledTitle>.closest(about: FloatArray, most: Int, least: Float): List<MetaPreview> =
    mapNotNull { title -> title.about?.let { title.item to (it near about) } }
        .filter { it.second >= least }
        .sortedByDescending { it.second }
        .take(most)
        .map { it.first }

private fun MetaPreview.isNew(today: String): Boolean {
    val year = year() ?: return false
    return year in (today.year() - 1)..today.year() && !isUnreleased(today)
}

/** The year of an ISO date. */
internal fun String.year(): Int = take(4).toInt()
