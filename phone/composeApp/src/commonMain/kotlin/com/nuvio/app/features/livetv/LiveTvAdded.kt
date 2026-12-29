package com.nuvio.app.features.livetv

import com.nuvio.app.core.storage.AppFileCache
import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.addons.requiredExtraNames
import com.nuvio.app.features.catalog.fetchCatalogPage
import com.nuvio.app.features.home.MetaPreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val ChannelTypes = setOf("tv", "channel")
private const val MaxRequests = 40
private const val AtOnce = 4
private const val MaxGenres = 12
private const val MaxPages = 3
private const val FullPage = 50
private const val MaxFromOneList = 400

/** One list of channels of an add-on, and the topics that its name says. */
internal data class LiveTvRequest(val manifestUrl: String, val type: String, val catalogId: String, val genre: String?, val topics: Int)

/** The lists of channels that these add-ons have. Those with something to say about a topic are asked by genre too. */
internal fun List<ManagedAddon>.liveTvRequests(country: LiveTvCountry?): List<LiveTvRequest> =
    enabledAddons().mapNotNull { it.manifest }.filterNot { it.behaviorHints.adult }.flatMap { manifest ->
        manifest.catalogs.flatMap { it.liveTvRequests(manifest.transportUrl, country) }
    }.distinct().take(MaxRequests)

private fun AddonCatalog.liveTvRequests(manifestUrl: String, country: LiveTvCountry?): List<LiveTvRequest> {
    val required = requiredExtraNames()
    // One that needs something else, such as a search, has no list of its own.
    if (type !in ChannelTypes || isAdultLiveTv(name) || required.any { !it.equals("genre", ignoreCase = true) }) return emptyList()
    val own = liveTopicsOf(name)
    fun request(genre: String?, topics: Int) = LiveTvRequest(manifestUrl, type, id, genre, own or topics)
    val genres = extra.filter { it.name.trim().equals("genre", ignoreCase = true) }.flatMap { it.options }.filterNot(::isAdultLiveTv)
    val known = genres
        .map { it to (liveTopicsOf(it) or if (country?.hasGroup(it) == true) LiveTopic.Country.bit else 0) }
        .filter { it.second != 0 }
        .take(MaxGenres)
        .map { (genre, topics) -> request(genre, topics) }
    return when {
        required.isEmpty() -> listOf(request(null, 0)) + known
        else -> known.ifEmpty { genres.take(3).map { request(it, 0) } }
    }
}

/** What the add-ons answered. When some of their lists didn't come, [isWhole] is false. */
internal class AddedAnswer(val channels: List<AddedChannel>, val isWhole: Boolean) {
    /** These channels, with those of [before] that may only be missing because their list didn't come. */
    fun after(before: List<AddedChannel>): List<AddedChannel> {
        if (isWhole) return channels
        val answered = channels.mapTo(HashSet()) { it.title.id }
        return channels + before.filterNot { it.title.id in answered }
    }
}

/** Asks the add-ons for their channels, a few lists at a time. Null when none of them answered. */
internal suspend fun List<LiveTvRequest>.ask(): AddedAnswer? = coroutineScope {
    val turns = Semaphore(AtOnce)
    val answers = map { request -> async { turns.withPermit { request.channels() } } }.awaitAll()
    if (answers.isNotEmpty() && answers.all { it == null }) return@coroutineScope null
    val found = LinkedHashMap<String, AddedChannel>()
    forEachIndexed { index, request ->
        for (title in answers[index].orEmpty()) {
            if (title.type !in ChannelTypes || isAdultLiveTv(title.name) || title.genres.any(::isAdultLiveTv)) continue
            val known = found[title.id]
            found[title.id] = if (known != null) {
                known.copy(topics = known.topics or request.topics)
            } else {
                val topics = title.genres.fold(request.topics) { all, genre -> all or liveTopicsOf(genre) }
                AddedChannel(title, if (topics != 0) topics else liveTopicsOf(title.name))
            }
        }
    }
    AddedAnswer(found.values.toList(), isWhole = answers.none { it == null })
}

/** The first pages of this list, or null when it doesn't answer. */
private suspend fun LiveTvRequest.channels(): List<MetaPreview>? {
    val found = LinkedHashMap<String, MetaPreview>()
    var skip = 0
    for (index in 0 until MaxPages) {
        val page = try {
            fetchCatalogPage(manifestUrl, type, catalogId, genre, skip = skip.takeIf { it > 0 })
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return found.values.toList().takeIf { index > 0 }
        }
        // An add-on without pages sends the same again.
        if (page.items.firstOrNull()?.let { it.id !in found } != true) break
        page.items.forEach { found[it.id] = it }
        skip = page.nextSkip ?: break
        if (page.rawItemCount < FullPage || found.size >= MaxFromOneList) break
    }
    return found.values.take(MaxFromOneList)
}

/** The add-ons' channels as the device keeps them between starts, for as long as the same lists are asked. */
internal object AddedChannelStore {
    private val json = Json { ignoreUnknownKeys = true }

    class Kept(val readAtMs: Long, val channels: List<AddedChannel>)

    fun load(profileId: Int, requests: List<LiveTvRequest>): Kept? {
        val saved = AppFileCache.read(pathFor(profileId))
            ?.let { runCatching { json.decodeFromString(Saved.serializer(), it) }.getOrNull() }
            ?.takeIf { it.asked == fingerprint(requests) } ?: return null
        return Kept(
            saved.readAtMs,
            saved.channels.map { AddedChannel(MetaPreview(id = it.id, type = it.type, name = it.name, poster = it.poster, logo = it.logo), it.topics) },
        )
    }

    fun save(profileId: Int, requests: List<LiveTvRequest>, kept: Kept) {
        val channels = kept.channels.map { (title, topics) -> SavedChannel(title.id, title.type, title.name, title.poster, title.logo, topics) }
        AppFileCache.write(pathFor(profileId), json.encodeToString(Saved.serializer(), Saved(fingerprint(requests), kept.readAtMs, channels)))
    }

    fun forgetProfile(profileId: Int) = AppFileCache.delete(pathFor(profileId))

    /** The addresses can hold a login, so only this is kept of them. */
    private fun fingerprint(requests: List<LiveTvRequest>): String =
        liveTvChannelId("added", requests.joinToString("\n") { "${it.manifestUrl} ${it.type} ${it.catalogId} ${it.genre}" })

    private fun pathFor(profileId: Int) = "live_tv/$profileId.json"

    @Serializable
    private data class Saved(val asked: String, val readAtMs: Long, val channels: List<SavedChannel>)

    @Serializable
    private data class SavedChannel(
        val id: String,
        val type: String,
        val name: String,
        val poster: String? = null,
        val logo: String? = null,
        val topics: Int = 0,
    )
}
