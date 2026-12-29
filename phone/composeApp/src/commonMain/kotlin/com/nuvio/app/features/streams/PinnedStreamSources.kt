package com.nuvio.app.features.streams

import com.nuvio.app.foldable.ProfileValue
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

/** The add-on sources whose streams come first, in the order they were pinned. */
internal object PinnedStreamSources {
    val value = ProfileValue("fold_pinned_sources", ListSerializer(String.serializer()), emptyList())

    fun keyFor(stream: StreamItem): String =
        stream.sourceName?.trim()?.takeIf { it.isNotEmpty() }?.let { "${stream.addonId}|$it" } ?: stream.addonId

    fun toggle(stream: StreamItem) {
        val key = keyFor(stream)
        value.update { if (key in it) it - key else it + key }
    }

    /** [groups] with the pinned sources first, each as a group of its own; the same list when nothing here is pinned. */
    fun arrange(groups: List<AddonStreamGroup>, pinned: List<String>): List<AddonStreamGroup> {
        if (pinned.isEmpty()) return groups
        val rank = pinned.withIndex().associate { (index, key) -> key to index }
        val first = mutableListOf<Pair<Int, AddonStreamGroup>>()
        val rest = mutableListOf<AddonStreamGroup>()
        groups.forEach { group ->
            val bySource = group.streams.groupBy(::keyFor)
            val pinnedKeys = bySource.keys.filter { it in rank }
            if (pinnedKeys.isEmpty()) {
                rest += group
                return@forEach
            }
            pinnedKeys.forEach { key ->
                val streams = bySource.getValue(key)
                val name = streams.first().sourceName?.takeIf { it.isNotBlank() } ?: group.addonName
                first += rank.getValue(key) to group.copy(addonName = name, streams = streams, isLoading = false, error = null)
            }
            val left = group.streams.filter { keyFor(it) !in rank }
            if (left.isNotEmpty() || group.isLoading) rest += group.copy(streams = left)
        }
        return if (first.isEmpty()) groups else first.sortedBy { it.first }.map { it.second } + rest
    }
}
