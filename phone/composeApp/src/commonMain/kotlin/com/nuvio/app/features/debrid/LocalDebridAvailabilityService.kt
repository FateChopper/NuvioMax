package com.nuvio.app.features.debrid

import com.nuvio.app.features.streams.AddonStreamGroup
import com.nuvio.app.features.streams.StreamDebridCacheState
import com.nuvio.app.features.streams.StreamDebridCacheStatus
import com.nuvio.app.features.streams.StreamItem
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

object LocalDebridAvailabilityService {
    fun hasPendingCacheCheck(
        groups: List<AddonStreamGroup>,
        eligibleGroupIds: Set<String>? = null,
    ): Boolean {
        if (cacheCheckAccounts().isEmpty()) return false
        return groups
            .filter { group -> eligibleGroupIds == null || group.addonId in eligibleGroupIds }
            .any { group ->
                group.streams.any { stream ->
                    stream.localAvailabilityHash() != null &&
                        stream.debridCacheStatus?.state !in FINAL_CACHE_STATES
                }
            }
    }

    fun markChecking(
        groups: List<AddonStreamGroup>,
        eligibleGroupIds: Set<String>? = null,
    ): List<AddonStreamGroup> {
        val account = cacheCheckAccounts().firstOrNull() ?: return groups
        return groups.updateAvailabilityStatus(eligibleGroupIds) { stream ->
            if (stream.localAvailabilityHash() == null || stream.debridCacheStatus?.state == StreamDebridCacheState.CACHED) {
                stream
            } else {
                stream.copy(
                    debridCacheStatus = StreamDebridCacheStatus(
                        providerId = account.provider.id,
                        providerName = account.provider.displayName,
                        state = StreamDebridCacheState.CHECKING,
                    ),
                )
            }
        }
    }

    suspend fun annotateCachedAvailability(
        groups: List<AddonStreamGroup>,
        eligibleGroupIds: Set<String>? = null,
    ): List<AddonStreamGroup> {
        val accounts = cacheCheckAccounts().ifEmpty { return groups }
        val hashes = groups
            .filter { group -> eligibleGroupIds == null || group.addonId in eligibleGroupIds }
            .flatMap { group ->
                group.streams.mapNotNull { stream ->
                    stream.localAvailabilityHash()
                        ?.takeUnless { stream.debridCacheStatus?.state in FINAL_CACHE_STATES }
                }
            }
            .distinct()
        if (hashes.isEmpty()) return groups

        val answers = coroutineScope {
            accounts.map { account ->
                async { account.provider to LocalDebridService.checkCached(account = account, hashes = hashes) }
            }.awaitAll()
        }
        val everyAccountAnswered = answers.all { (_, held) -> held != null } && !hasResolverWithoutCacheCheck()

        return groups.updateAvailabilityStatus(eligibleGroupIds) { stream ->
            val hash = stream.localAvailabilityHash() ?: return@updateAvailabilityStatus stream
            if (stream.debridCacheStatus?.state in FINAL_CACHE_STATES) return@updateAvailabilityStatus stream
            stream.copy(debridCacheStatus = debridCacheStatusOf(hash, answers, everyAccountAnswered))
        }
    }

    /**
     * Identifies the accounts used for cache checks, without the raw key, so a source search
     * checked with another account or none is not reused.
     */
    fun cacheCheckConfiguration(): String =
        cacheCheckAccounts()
            .joinToString(",") { account -> "${account.provider.id}:${account.apiKey.hashCode()}" }
            .ifEmpty { "none" }

    private fun cacheCheckAccounts(): List<DebridServiceCredential> {
        val settings = DebridSettingsRepository.snapshot()
        if (!settings.canResolvePlayableLinks) return emptyList()
        return settings.orderedResolverServices
            .filter { credential -> credential.provider.supports(DebridProviderCapability.LocalTorrentCacheCheck) }
    }

    /** Real-Debrid may still hold what the others don't, and only tells when asked for a link. */
    private fun hasResolverWithoutCacheCheck(): Boolean =
        DebridSettingsRepository.snapshot().resolverServices.any { credential ->
            credential.provider.supports(DebridProviderCapability.LocalTorrentResolve) &&
                !credential.provider.supports(DebridProviderCapability.LocalTorrentCacheCheck)
        }
}

/**
 * What [answers], in the order the services are preferred, say about [hash]. Null for a service that
 * didn't answer; only when [everyAccountAnswered] is a torrent nobody holds known not to be ready.
 */
internal fun debridCacheStatusOf(
    hash: String,
    answers: List<Pair<DebridProvider, Map<String, LocalDebridCachedItem>?>>,
    everyAccountAnswered: Boolean,
): StreamDebridCacheStatus {
    val holder = answers.firstOrNull { (_, held) -> held?.containsKey(hash) == true }
    val provider = (holder ?: answers.first()).first
    val item = holder?.second?.get(hash)
    return StreamDebridCacheStatus(
        providerId = provider.id,
        providerName = provider.displayName,
        state = when {
            holder != null -> StreamDebridCacheState.CACHED
            everyAccountAnswered -> StreamDebridCacheState.NOT_CACHED
            else -> StreamDebridCacheState.UNKNOWN
        },
        cachedName = item?.name,
        cachedSize = item?.size,
    )
}

private val FINAL_CACHE_STATES = setOf(
    StreamDebridCacheState.CACHED,
    StreamDebridCacheState.NOT_CACHED,
)

internal fun StreamItem.localAvailabilityHash(): String? =
    infoHash
        ?.trim()
        ?.lowercase()
        ?.takeIf { isInstalledAddonStream && needsLocalDebridResolve && it.isNotBlank() }

private fun List<AddonStreamGroup>.updateAvailabilityStatus(
    eligibleGroupIds: Set<String>?,
    transform: (StreamItem) -> StreamItem,
): List<AddonStreamGroup> =
    map { group ->
        if (eligibleGroupIds != null && group.addonId !in eligibleGroupIds) return@map group
        var changed = false
        val updatedStreams = group.streams.map { stream ->
            val updated = transform(stream)
            if (updated != stream) changed = true
            updated
        }
        if (changed) group.copy(streams = updatedStreams) else group
    }
