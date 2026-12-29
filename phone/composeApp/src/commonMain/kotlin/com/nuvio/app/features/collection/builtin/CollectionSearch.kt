package com.nuvio.app.features.collection.builtin

import com.nuvio.app.features.collection.Collection
import com.nuvio.app.features.collection.CollectionFolder
import com.nuvio.app.features.livetv.plainWords

/** A folder that was found, and the collection to open it in. */
internal data class FoundFolder(val collection: Collection, val folder: CollectionFolder)

/**
 * The folders of these collections with every word of [query] in their name or in their collection's. Those that carry
 * one in their own name come first: "best" alone would bring half of them.
 */
internal fun List<Collection>.foldersNamed(query: String): List<FoundFolder> {
    val asked = query.plainWords().split(' ').filter(String::isNotEmpty)
    if (asked.isEmpty()) return emptyList()
    fun List<String>.begin(word: String) = any { it.startsWith(word) }
    val own = mutableListOf<FoundFolder>()
    val around = mutableListOf<FoundFolder>()
    for (collection in this) {
        if (collection.isWaitingForSources()) continue
        val shared = collection.title.plainWords().split(' ')
        for (folder in collection.folders) {
            val name = folder.title.plainWords().split(' ')
            if (!asked.all { name.begin(it) || shared.begin(it) }) continue
            (if (asked.any(name::begin)) own else around) += FoundFolder(collection, folder)
        }
    }
    return (own + around).distinctBy { it.folder.id }
}
