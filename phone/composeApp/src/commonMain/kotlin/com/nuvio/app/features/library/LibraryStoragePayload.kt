package com.nuvio.app.features.library

import com.nuvio.app.features.library.sync.LibrarySyncKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal data class StoredLibraryPayload(
    val items: List<LibraryItem> = emptyList(),
    val deltaCursorEventId: Long = 0L,
    val deltaInitialized: Boolean = false,
    val pendingUpsertKeys: List<LibrarySyncKey> = emptyList(),
    val pendingDeleteKeys: List<LibrarySyncKey> = emptyList(),
    val snapshotVersion: Int = 0,
)

internal object LibraryStoragePayloadCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun decode(payload: String): StoredLibraryPayload =
        runCatching {
            json.decodeFromString<StoredLibraryPayload>(payload)
        }.getOrDefault(StoredLibraryPayload())

    fun encode(snapshot: LibraryLocalSnapshot): String = json.encodeToString(snapshot.toStored())
}

internal fun LibraryLocalSnapshot.toStored() = StoredLibraryPayload(
    items = items.sortedByDescending(LibraryItem::savedAtEpochMs),
    deltaCursorEventId = deltaCursorEventId,
    deltaInitialized = deltaInitialized,
    pendingUpsertKeys = pendingUpsertKeys,
    pendingDeleteKeys = pendingDeleteKeys,
    snapshotVersion = snapshotVersion,
)
