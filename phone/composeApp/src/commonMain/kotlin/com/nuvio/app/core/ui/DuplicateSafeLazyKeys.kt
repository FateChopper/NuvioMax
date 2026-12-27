package com.nuvio.app.core.ui

internal data class DuplicateSafeLazyEntry<T>(
    val value: T,
    val lazyKey: Any,
)

internal fun <T> List<T>.withDuplicateSafeLazyKeys(key: (T) -> Any): List<DuplicateSafeLazyEntry<T>> {
    val keyCounts = groupingBy(key).eachCount()
    val occurrences = mutableMapOf<String, Int>()

    return map { entry ->
        val baseKey = key(entry)
        val lazyKey = if (keyCounts[baseKey] == 1) {
            baseKey
        } else {
            // An ID from a provider can already end in "#0". Reserve original keys
            // even when they come later, and share a counter for equal string forms.
            val prefix = baseKey.toString()
            var occurrence = occurrences[prefix] ?: 0
            while ("$prefix#$occurrence" in keyCounts) occurrence++
            occurrences[prefix] = occurrence + 1
            "$prefix#$occurrence"
        }
        DuplicateSafeLazyEntry(value = entry, lazyKey = lazyKey)
    }
}
