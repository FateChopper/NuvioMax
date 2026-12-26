package com.nuvio.app.features.streams

import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.features.debrid.DebridProviderCapability
import com.nuvio.app.features.debrid.DebridProviders
import com.nuvio.app.features.debrid.supports
import com.nuvio.app.features.usenet.UsenetPlayback
import com.nuvio.app.features.usenet.UsenetRepository

object StreamAutoPlaySelector {
    /** Torrents to try in a row that no connected service said are ready. */
    const val MAX_GUESSES = 2

    fun orderAddonStreams(
        groups: List<AddonStreamGroup>,
        installedOrder: List<String>,
        preferredGroupIds: Set<String> = emptySet(),
    ): List<AddonStreamGroup> {
        if (groups.isEmpty()) return groups
        if (preferredGroupIds.isNotEmpty()) {
            val (preferred, rest) = groups.partition { it.addonId in preferredGroupIds }
            return preferred + orderAddonStreams(rest, installedOrder)
        }

        val addonRankByName = HashMap<String, Int>(installedOrder.size)
        installedOrder.forEachIndexed { index, addonName ->
            if (addonName !in addonRankByName) {
                addonRankByName[addonName] = index
            }
        }

        val (directDebridEntries, remainingEntries) = groups.partition { group ->
            group.addonId.startsWith("debrid:") ||
                group.streams.any { stream -> stream.isAddonDebridCandidate && stream.isDirectDebridStream }
        }
        if (installedOrder.isEmpty()) return directDebridEntries + remainingEntries

        val (addonEntries, pluginEntries) = remainingEntries.partition { group ->
            group.addonName in addonRankByName
        }
        val orderedAddons = addonEntries.sortedBy { group ->
            addonRankByName.getValue(group.addonName)
        }
        return directDebridEntries + orderedAddons + pluginEntries
    }

    fun selectAutoPlayStream(
        streams: List<StreamItem>,
        mode: StreamAutoPlayMode,
        regexPattern: String,
        source: StreamAutoPlaySource,
        installedAddonNames: Set<String>,
        selectedAddons: Set<String>,
        selectedPlugins: Set<String>,
        preferredBingeGroup: String? = null,
        preferBingeGroupInSelection: Boolean = false,
        bingeGroupOnly: Boolean = false,
        debridEnabled: Boolean = true,
        resolverProviderIds: Set<String> = emptySet(),
        maxGuesses: Int = MAX_GUESSES,
    ): StreamItem? =
        evaluateAutoPlayStream(
            streams = streams,
            mode = mode,
            regexPattern = regexPattern,
            source = source,
            installedAddonNames = installedAddonNames,
            selectedAddons = selectedAddons,
            selectedPlugins = selectedPlugins,
            preferredBingeGroup = preferredBingeGroup,
            preferBingeGroupInSelection = preferBingeGroupInSelection,
            bingeGroupOnly = bingeGroupOnly,
            debridEnabled = debridEnabled,
            resolverProviderIds = resolverProviderIds,
            maxGuesses = maxGuesses,
        ).stream

    fun evaluateAutoPlayStream(
        streams: List<StreamItem>,
        mode: StreamAutoPlayMode,
        regexPattern: String,
        source: StreamAutoPlaySource,
        installedAddonNames: Set<String>,
        selectedAddons: Set<String>,
        selectedPlugins: Set<String>,
        preferredBingeGroup: String? = null,
        preferBingeGroupInSelection: Boolean = false,
        bingeGroupOnly: Boolean = false,
        debridEnabled: Boolean = true,
        resolverProviderIds: Set<String> = emptySet(),
        maxGuesses: Int = MAX_GUESSES,
    ): StreamAutoPlayEvaluation {
        if (streams.isEmpty()) return StreamAutoPlayEvaluation()

        val sourceScopedStreams = when (source) {
            StreamAutoPlaySource.ALL_SOURCES -> streams
            StreamAutoPlaySource.INSTALLED_ADDONS_ONLY -> streams.filter { it.serverTarget != null || it.addonName in installedAddonNames }
            StreamAutoPlaySource.ENABLED_PLUGINS_ONLY -> streams.filter { it.addonName !in installedAddonNames }
        }
        val candidateStreams = sourceScopedStreams.filter { stream ->
            val isAddonStream = stream.addonName in installedAddonNames
            if (stream.serverTarget != null) {
                true
            } else if (isAddonStream) {
                selectedAddons.isEmpty() || stream.addonName in selectedAddons
            } else {
                selectedPlugins.isEmpty() || stream.addonName in selectedPlugins
            }
        }
        if (candidateStreams.isEmpty()) return StreamAutoPlayEvaluation()
        if (mode == StreamAutoPlayMode.MANUAL && !bingeGroupOnly) {
            return StreamAutoPlayEvaluation()
        }

        val targetBingeGroup = preferredBingeGroup?.trim().orEmpty()
        val bingeGroupCandidates = if (preferBingeGroupInSelection && targetBingeGroup.isNotEmpty()) {
            candidateStreams.filter { stream -> stream.behaviorHints.bingeGroup == targetBingeGroup }
        } else {
            emptyList()
        }
        val preferredReadyStream = bingeGroupCandidates.firstOrNull { stream ->
            stream.isAutoPlayable(debridEnabled, resolverProviderIds)
        } ?: bingeGroupCandidates.firstOrNull { stream ->
            bingeGroupOnly && maxGuesses > 0 && stream.isGuess(debridEnabled, resolverProviderIds)
        }
        if (bingeGroupOnly) {
            val readyStreams = preferredReadyStream?.let(::listOf).orEmpty()
            return StreamAutoPlayEvaluation(
                stream = preferredReadyStream,
                readyStreams = readyStreams,
                hasPendingDebridCandidate = preferredReadyStream == null &&
                    bingeGroupCandidates.any {
                        it.isPendingDebridAutoPlay(debridEnabled, resolverProviderIds)
                    },
            )
        }
        if (mode == StreamAutoPlayMode.MANUAL) {
            return StreamAutoPlayEvaluation()
        }
        val preferredStream = if (preferBingeGroupInSelection && targetBingeGroup.isNotEmpty()) {
            candidateStreams.firstOrNull { stream ->
                stream.behaviorHints.bingeGroup == targetBingeGroup &&
                    stream.isAutoPlayable(debridEnabled, resolverProviderIds)
            }
        } else {
            null
        }
        val matchingStreams = when (mode) {
            StreamAutoPlayMode.MANUAL -> emptyList()
            StreamAutoPlayMode.FIRST_STREAM -> candidateStreams
            StreamAutoPlayMode.REGEX_MATCH -> {
                val pattern = regexPattern.trim()

                val userRegex = runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }.getOrNull()
                    ?: return StreamAutoPlayEvaluation()

                val exclusionMatches = Regex("\\(\\?![^)]*?\\(([^)]+)\\)").findAll(pattern)

                val exclusionWords = exclusionMatches
                    .flatMap { match -> match.groupValues[1].split("|") }
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .toList()

                val excludeRegex = if (exclusionWords.isNotEmpty()) {
                    Regex(
                        "\\b(${exclusionWords.joinToString("|") { Regex.escape(it) }})\\b",
                        RegexOption.IGNORE_CASE,
                    )
                } else null

                candidateStreams.filter { stream ->
                    val url = stream.playableDirectUrl.orEmpty()

                    val searchableText = buildString {
                        append(stream.addonName).append(' ')
                        append(stream.name.orEmpty()).append(' ')
                        append(stream.streamLabel).append(' ')
                        append(stream.description.orEmpty()).append(' ')
                        append(url)
                    }

                    if (!userRegex.containsMatchIn(searchableText)) return@filter false

                    if (excludeRegex != null && excludeRegex.containsMatchIn(searchableText)) {
                        return@filter false
                    }

                    true
                }
            }
        }
        if (matchingStreams.isEmpty() && preferredStream == null) return StreamAutoPlayEvaluation()

        val readyStreams = buildList {
            preferredStream?.let(::add)
            matchingStreams
                .filter { it.isAutoPlayable(debridEnabled, resolverProviderIds) }
                .filterNot { it == preferredStream }
                .forEach(::add)
            matchingStreams
                .filter { it.isGuess(debridEnabled, resolverProviderIds) }
                .sortedByDescending { targetBingeGroup.isNotEmpty() && it in bingeGroupCandidates }
                .take(maxGuesses)
                .forEach(::add)
        }
        val selected = readyStreams.firstOrNull()
        if (selected != null) {
            return StreamAutoPlayEvaluation(
                stream = selected,
                readyStreams = readyStreams,
            )
        }

        return StreamAutoPlayEvaluation(
            readyStreams = readyStreams,
            hasPendingDebridCandidate = matchingStreams.any {
                it.isPendingDebridAutoPlay(debridEnabled, resolverProviderIds)
            },
        )
    }

    /**
     * How many [isDebridGuess] streams may be tried while more streams are still coming in: none if one
     * of those may be known to be ready.
     */
    fun guessesWhileLoading(resolverProviderIds: Set<String>): Int =
        if (resolverProviderIds.any(::checksCache)) 0 else MAX_GUESSES

    /**
     * [streams] worth trying one after another without the user choosing them: those known not to be
     * ready are left out, and only the first few guesses stay.
     */
    fun worthTrying(
        streams: List<StreamItem>,
        debridEnabled: Boolean,
        resolverProviderIds: Set<String>,
    ): List<StreamItem> {
        var guesses = 0
        return streams.filter { stream ->
            !stream.isKnownNotReady &&
                (!stream.isGuess(debridEnabled, resolverProviderIds) || guesses++ < MAX_GUESSES)
        }
    }

    /**
     * A torrent the connected services get to play, though none said that it is ready. Real-Debrid only
     * tells once it is added to the account, so each try adds one there and may delete it again.
     */
    fun isDebridGuess(stream: StreamItem, debridEnabled: Boolean, resolverProviderIds: Set<String>): Boolean =
        stream.isGuess(debridEnabled, resolverProviderIds)

    private fun StreamItem.isGuess(debridEnabled: Boolean, resolverProviderIds: Set<String>): Boolean =
        goesToDebrid(debridEnabled, resolverProviderIds) &&
            debridCacheStatus?.state != StreamDebridCacheState.CACHED &&
            !isKnownNotReady &&
            !isPendingDebridAutoPlay(debridEnabled, resolverProviderIds)

    private fun StreamItem.goesToDebrid(debridEnabled: Boolean, resolverProviderIds: Set<String>): Boolean =
        debridEnabled && isInstalledAddonStream && needsLocalDebridResolve &&
            resolverProviderIds.any { DebridProviders.byId(it)?.supports(DebridProviderCapability.LocalTorrentResolve) == true }

    private fun StreamItem.isAutoPlayable(
        debridEnabled: Boolean,
        resolverProviderIds: Set<String>,
    ): Boolean =
        playableDirectUrl != null ||
            serverTarget != null ||
            // A release already found unplayable with these providers is never chosen automatically.
            (isUsenet && UsenetRepository.isSupported && !UsenetPlayback.isMarkedUnavailable(this)) ||
            (
                AppFeaturePolicy.p2pEnabled &&
                    needsLocalDebridResolve &&
                    p2pInfoHash != null &&
                    // Listed so that it can be saved to the cloud, not to be shared from this device unasked.
                    !isKnownNotReady &&
                    !goesToDebrid(debridEnabled, resolverProviderIds) &&
                    !isPendingDebridAutoPlay(debridEnabled, resolverProviderIds)
            ) ||
            (debridEnabled && isAddonDebridCandidate && isReadyDebridAutoPlay(resolverProviderIds)) ||
            // nuvio:// links open a page inside Nuvio, unlike other external links.
            (shouldOpenExternally && externalOpenUrl?.startsWith("nuvio://", ignoreCase = true) == true)

    private fun StreamItem.isReadyDebridAutoPlay(resolverProviderIds: Set<String>): Boolean =
        when {
            isDirectDebridStream -> clientResolve?.service.matchesResolver(resolverProviderIds)
            isCachedDebridTorrentStream -> debridCacheStatus?.providerId.matchesResolver(resolverProviderIds)
            else -> false
        }

    private fun StreamItem.isPendingDebridAutoPlay(
        debridEnabled: Boolean,
        resolverProviderIds: Set<String>,
    ): Boolean {
        if (!debridEnabled || !isInstalledAddonStream || !needsLocalDebridResolve) return false
        if (!debridCacheStatus?.providerId.matchesResolver(resolverProviderIds)) return false
        // Without a service that can be asked, no answer is on its way.
        if (resolverProviderIds.isNotEmpty() && resolverProviderIds.none(::checksCache)) return false
        val state = debridCacheStatus?.state
        return state == null || state == StreamDebridCacheState.CHECKING
    }

    private fun checksCache(providerId: String): Boolean =
        DebridProviders.byId(providerId)?.supports(DebridProviderCapability.LocalTorrentCacheCheck) == true

    private fun String?.matchesResolver(resolverProviderIds: Set<String>): Boolean {
        return resolverProviderIds.isEmpty() || this == null || resolverProviderIds.any { equals(it, ignoreCase = true) }
    }
}

data class StreamAutoPlayEvaluation(
    val stream: StreamItem? = null,
    val readyStreams: List<StreamItem> = emptyList(),
    val hasPendingDebridCandidate: Boolean = false,
)
