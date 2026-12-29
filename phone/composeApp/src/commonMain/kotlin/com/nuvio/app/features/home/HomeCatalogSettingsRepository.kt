package com.nuvio.app.features.home

import androidx.compose.ui.text.intl.Locale
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.collection.Collection
import com.nuvio.app.features.collection.CollectionRepository
import com.nuvio.app.features.collection.builtin.BuiltInIdPrefix
import com.nuvio.app.features.collection.builtin.isBuiltInCollectionId
import com.nuvio.app.features.home.personal.isPersonalKey
import com.nuvio.app.features.servers.ServerCatalog
import com.nuvio.app.features.servers.ServerRepository
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

data class HomeCatalogSettingsItem(
    val key: String,
    val defaultTitle: String,
    val addonName: String,
    val customTitle: String = "",
    val enabled: Boolean = true,
    val heroSourceEnabled: Boolean = true,
    val order: Int = 0,
    val isCollection: Boolean = false,
    val collectionId: String? = null,
    val isPinnedToTop: Boolean = false,
    val canReorder: Boolean = true,
    val addonKey: String? = null,
) {
    val displayTitle: String
        get() = customTitle.ifBlank { defaultTitle }
}

data class HomeCatalogSettingsUiState(
    val heroEnabled: Boolean = true,
    val showCatalogType: Boolean = true,
    val hideUnreleasedContent: Boolean = false,
    val followAddonsOrder: Boolean = false,
    val addonCatalogs: Boolean = false,
    val items: List<HomeCatalogSettingsItem> = emptyList(),
) {
    val signature: String
        get() = buildString {
            append(heroEnabled)
            append('|')
            append(showCatalogType)
            append('|')
            append(hideUnreleasedContent)
            append('|')
            append(followAddonsOrder)
            append('|')
            append(addonCatalogs)
            append('|')
            append(
                items.joinToString(separator = "|") { item ->
                    "${item.key}:${item.order}:${item.enabled}:${item.heroSourceEnabled}:${item.customTitle}"
                }
            )
        }
}

internal data class HomeCatalogPreference(
    val customTitle: String,
    val enabled: Boolean,
    val heroSourceEnabled: Boolean,
    val order: Int,
)

internal data class HomeCatalogSettingsSnapshot(
    val heroEnabled: Boolean,
    val showCatalogType: Boolean,
    val hideUnreleasedContent: Boolean,
    val addonCatalogs: Boolean,
    val preferences: Map<String, HomeCatalogPreference>,
)

@Serializable
private data class StoredHomeCatalogPreference(
    val key: String,
    val customTitle: String = "",
    val enabled: Boolean = true,
    val heroSourceEnabled: Boolean = true,
    val order: Int = 0,
)

@Serializable
private data class StoredHomeCatalogSettingsPayload(
    val heroEnabled: Boolean = true,
    val showCatalogType: Boolean = true,
    val hideUnreleasedContent: Boolean = false,
    val followAddonsOrder: Boolean = false,
    /** Whether Home has the rows and collections that come from addons. */
    val addonCatalogs: Boolean = false,
    /** The [HomeLayout] the rows were put in order for. */
    val layout: Int = 0,
    val items: List<StoredHomeCatalogPreference> = emptyList(),
)

object HomeCatalogSettingsRepository {
    const val HERO_SOURCE_SELECTION_LIMIT = 2

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _uiState = MutableStateFlow(HomeCatalogSettingsUiState())
    val uiState: StateFlow<HomeCatalogSettingsUiState> = _uiState.asStateFlow()

    private var hasLoaded = false
    private var definitions: List<HomeCatalogDefinition> = emptyList()
    private var collectionDefinitions: List<CollectionCatalogDefinition> = emptyList()
    private var personalDefinitions: List<PersonalRowDefinition> = emptyList()
    private var lastCatalogSync: CatalogSyncInput? = null
    private var lastCollectionSync: Pair<List<Collection>, String>? = null
    private val preferencesRef = atomic<Map<String, StoredHomeCatalogPreference>>(emptyMap())
    private var preferences: Map<String, StoredHomeCatalogPreference>
        get() = preferencesRef.value
        set(value) {
            preferencesRef.value = value
        }
    private var heroEnabled = true
    private var showCatalogType = true
    private var hideUnreleasedContent = false
    private var followAddonsOrder = false
    private var addonCatalogs = false

    /** The addons' order has no meaning without their catalogs. */
    private val followsAddons get() = followAddonsOrder && addonCatalogs

    fun onProfileChanged() {
        hasLoaded = false
        preferences = emptyMap()
        heroEnabled = true
        showCatalogType = true
        hideUnreleasedContent = false
        followAddonsOrder = false
        addonCatalogs = false
        definitions = emptyList()
        collectionDefinitions = emptyList()
        personalDefinitions = emptyList()
        lastCatalogSync = null
        lastCollectionSync = null
        _uiState.value = HomeCatalogSettingsUiState()
    }

    fun clearLocalState() {
        hasLoaded = false
        definitions = emptyList()
        collectionDefinitions = emptyList()
        personalDefinitions = emptyList()
        lastCatalogSync = null
        lastCollectionSync = null
        preferences = emptyMap()
        heroEnabled = true
        showCatalogType = true
        hideUnreleasedContent = false
        followAddonsOrder = false
        addonCatalogs = false
        _uiState.value = HomeCatalogSettingsUiState()
    }

    fun syncCatalogs(
        addons: List<ManagedAddon>,
        catalogDefinitions: List<HomeCatalogDefinition>? = null,
    ) {
        ensureLoaded()
        val collections = CollectionRepository.collections.value
        val syncInput = CatalogSyncInput(addons, collections, Locale.current.toLanguageTag(), ServerRepository.uiState.value.revision, addonCatalogs)
        if (lastCatalogSync == syncInput) return
        definitions = catalogDefinitions ?: homeCatalogDefinitions(addons)
        collectionDefinitions = buildCollectionDefinitions(collections.onHome(addonCatalogs))
        lastCatalogSync = syncInput
        lastCollectionSync = lastCollectionSync?.takeIf {
            it.first == collections && it.second == syncInput.locale
        }
        if (definitions.isEmpty() && collectionDefinitions.isEmpty() && personalDefinitions.isEmpty()) {
            publish()
            return
        }
        normalizePreferences()
        enforcePinnedCollectionsAtTop()
        publish()
        persist()
    }

    fun syncCollections(collections: List<Collection>) {
        ensureLoaded()
        val syncInput = collections to Locale.current.toLanguageTag()
        if (lastCollectionSync == syncInput) return
        collectionDefinitions = buildCollectionDefinitions(collections.onHome(addonCatalogs))
        lastCatalogSync = lastCatalogSync?.takeIf {
            it.collections == collections && it.locale == syncInput.second
        }
        lastCollectionSync = syncInput
        normalizePreferences()
        enforcePinnedCollectionsAtTop()
        publish()
        persist()
        HomeRepository.applyCurrentSettings()
    }

    /** The rows Home makes by itself. The caller shows them. */
    internal fun syncPersonalRows(sections: List<HomeCatalogSection>) {
        ensureLoaded()
        val rows = sections.map { PersonalRowDefinition(it.key, it.title, it.addonName) }
        if (personalDefinitions == rows) return
        personalDefinitions = rows
        normalizePreferences()
        enforcePinnedCollectionsAtTop()
        publish()
        persist()
    }

    internal fun snapshot(): HomeCatalogSettingsSnapshot {
        ensureLoaded()
        val effectiveOrder = effectiveOrderIndex()
        return HomeCatalogSettingsSnapshot(
            heroEnabled = heroEnabled,
            showCatalogType = showCatalogType,
            hideUnreleasedContent = hideUnreleasedContent,
            addonCatalogs = addonCatalogs,
            preferences = preferences.mapValues { (key, value) ->
                HomeCatalogPreference(
                    customTitle = value.customTitle,
                    enabled = value.enabled,
                    heroSourceEnabled = value.heroSourceEnabled,
                    order = effectiveOrder[key] ?: value.order,
                )
            },
        )
    }

    fun setHeroEnabled(enabled: Boolean) {
        ensureLoaded()
        heroEnabled = enabled
        publish()
        persist()
        HomeRepository.applyCurrentSettings()
    }

    fun setShowCatalogType(enabled: Boolean) {
        ensureLoaded()
        if (showCatalogType == enabled) return
        showCatalogType = enabled
        publish()
        persist()
        HomeRepository.applyCurrentSettings()
        HomeCatalogSettingsSyncService.triggerPush()
    }

    fun setHideUnreleasedContent(enabled: Boolean) {
        ensureLoaded()
        if (hideUnreleasedContent == enabled) return
        hideUnreleasedContent = enabled
        publish()
        persist()
        HomeRepository.applyCurrentSettings()
        HomeCatalogSettingsSyncService.triggerPush()
    }

    fun setFollowAddonsOrder(enabled: Boolean) {
        ensureLoaded()
        if (followAddonsOrder == enabled) return
        followAddonsOrder = enabled
        publish()
        persist()
        HomeRepository.applyCurrentSettings()
    }

    /** Shows or hides the rows and collections of addons. Whoever follows [uiState] then asks for the rows again. */
    fun setAddonCatalogs(enabled: Boolean) {
        ensureLoaded()
        if (addonCatalogs == enabled) return
        addonCatalogs = enabled
        publish()
        persist()
    }

    fun setHeroSourceEnabled(key: String, enabled: Boolean) {
        updatePreference(key, pushRemote = false) { preference ->
            if (!enabled) {
                preference.copy(heroSourceEnabled = false)
            } else if (selectedHeroSourceCount(excludingKey = key) >= HERO_SOURCE_SELECTION_LIMIT) {
                preference
            } else {
                preference.copy(heroSourceEnabled = true)
            }
        }
    }

    fun setEnabled(key: String, enabled: Boolean) {
        updatePreference(key) { preference ->
            preference.copy(enabled = enabled)
        }
    }

    fun setCustomTitle(key: String, title: String) {
        updatePreference(key) { preference ->
            preference.copy(customTitle = title)
        }
    }

    fun resetToDefaults() {
        ensureLoaded()
        heroEnabled = true
        showCatalogType = true
        hideUnreleasedContent = false
        followAddonsOrder = false
        addonCatalogs = false
        preferences = emptyMap()
        normalizePreferences()
        enforcePinnedCollectionsAtTop()
        publish()
        persist()
        HomeRepository.applyCurrentSettings()
        HomeCatalogSettingsSyncService.triggerPush()
    }

    fun moveUp(key: String) {
        move(key = key, direction = -1)
    }

    fun moveDown(key: String) {
        move(key = key, direction = 1)
    }

    fun moveByIndex(fromIndex: Int, toIndex: Int) {
        ensureLoaded()
        moveInEffectiveOrder(effectiveOrderedKeys(), fromIndex, toIndex)
    }

    fun moveByKey(fromKey: String, toKey: String): Boolean {
        ensureLoaded()
        val allKeys = effectiveOrderedKeys()
        return moveInEffectiveOrder(allKeys, allKeys.indexOf(fromKey), allKeys.indexOf(toKey))
    }

    private fun moveInEffectiveOrder(allKeys: List<String>, fromIndex: Int, toIndex: Int): Boolean {
        if (allKeys.isEmpty()) return false
        if (fromIndex !in allKeys.indices || toIndex !in allKeys.indices) return false
        if (fromIndex == toIndex) return false
        val pinnedKeys = pinnedCollectionKeys()
        if (allKeys[fromIndex] in pinnedKeys || allKeys[toIndex] in pinnedKeys) return false
        val orderedKeys = if (followsAddons) {
            dragCollectionOverAddonBlock(
                order = allKeys,
                key = allKeys[fromIndex],
                targetKey = allKeys[toIndex],
                collectionKeys = freeRowKeys().toSet(),
                pinnedKeys = pinnedKeys,
                ownerOf = catalogOwnerOf(),
            ) ?: return false
        } else {
            allKeys.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
        }
        val updatedPreferences = preferences.toMutableMap()
        orderedKeys.forEachIndexed { index, itemKey ->
            val current = updatedPreferences[itemKey] ?: return@forEachIndexed
            updatedPreferences[itemKey] = current.copy(order = index)
        }
        preferences = updatedPreferences
        publish()
        persist()
        HomeRepository.applyCurrentSettings()
        HomeCatalogSettingsSyncService.triggerPush()
        return true
    }

    private fun ensureLoaded() {
        if (hasLoaded) return
        hasLoaded = true

        val payload = HomeCatalogSettingsStorage.loadPayload().orEmpty().trim()
        if (payload.isEmpty()) return

        val parsedPayload = runCatching {
            json.decodeFromString<StoredHomeCatalogSettingsPayload>(payload)
        }.getOrNull()

        if (parsedPayload != null) {
            heroEnabled = parsedPayload.heroEnabled
            showCatalogType = parsedPayload.showCatalogType
            hideUnreleasedContent = parsedPayload.hideUnreleasedContent
            followAddonsOrder = parsedPayload.followAddonsOrder
            addonCatalogs = parsedPayload.addonCatalogs
            preferences = parsedPayload.items.associateBy { it.key }
            if (parsedPayload.layout < HomeLayout) arrange(::fromEarlierLayout)
            publish()
            return
        }

        val legacyItems = runCatching {
            json.decodeFromString<List<StoredHomeCatalogPreference>>(payload)
        }.getOrDefault(emptyList())

        preferences = legacyItems.associateBy { it.key }
        arrange(::fromEarlierLayout)
        publish()
    }

    private fun normalizePreferences() {
        val current = preferences
        data class UnifiedEntry(val key: String, val isCollection: Boolean, val isPersonal: Boolean = false)
        val catalogEntries = definitions.map { UnifiedEntry(it.key, false) }
        val collectionEntries = collectionDefinitions.map { UnifiedEntry(it.key, true) }
        val allEntries = catalogEntries + collectionEntries + personalDefinitions.map { UnifiedEntry(it.key, false, isPersonal = true) }
        val knownKeys = allEntries.mapTo(linkedSetOf(), UnifiedEntry::key)
        var nextOrder = (current.values.maxOfOrNull(StoredHomeCatalogPreference::order) ?: -1) + 1

        val orderedEntries = allEntries.mapIndexed { defaultIndex, entry ->
            Triple(
                entry,
                current[entry.key]?.order ?: (nextOrder + defaultIndex),
                defaultIndex,
            )
        }.sortedWith(
            compareBy<Triple<UnifiedEntry, Int, Int>>(
                { it.second },
                { it.third },
            ),
        ).map { it.first }

        val normalized = current
            .filterKeys { it !in knownKeys }
            .toMutableMap()
        var enabledHeroSourceCount = 0
        orderedEntries.forEach { entry ->
            val stored = current[entry.key]
            val heroSourceEnabled = if (entry.isCollection) {
                false
            } else {
                (stored?.heroSourceEnabled ?: !entry.isPersonal) &&
                    enabledHeroSourceCount < HERO_SOURCE_SELECTION_LIMIT
            }
            if (heroSourceEnabled) {
                enabledHeroSourceCount += 1
            }
            normalized[entry.key] = StoredHomeCatalogPreference(
                key = entry.key,
                customTitle = stored?.customTitle.orEmpty(),
                enabled = stored?.enabled ?: true,
                heroSourceEnabled = heroSourceEnabled,
                order = stored?.order ?: nextOrder++,
            )
        }
        preferences = normalized.toMap()
        val new = orderedEntries.map { it.key }.filter { it !in current }
        if (new.isNotEmpty()) arrange { placeOnHome(it, new) }
    }

    /** Gives every row the place that [order] puts its key in. */
    private fun arrange(order: (List<String>) -> List<String>) {
        val rows = preferences
        val keys = order(rows.values.sortedBy { it.order }.map { it.key })
        preferences = rows + keys.withIndex().associate { (place, key) -> key to rows.getValue(key).copy(order = place) }
    }

    private fun publish() {
        val collectionMap = collectionDefinitions.associateBy { it.key }
        val effectiveOrder = effectiveOrderIndex()
        val catalogItems = definitions
            .map { definition ->
                val preference = preferences[definition.key]
                HomeCatalogSettingsItem(
                    key = definition.key,
                    defaultTitle = definition.defaultTitle,
                    addonName = definition.addonName,
                    customTitle = preference?.customTitle.orEmpty(),
                    enabled = preference?.enabled ?: true,
                    heroSourceEnabled = preference?.heroSourceEnabled ?: true,
                    order = effectiveOrder[definition.key] ?: preference?.order ?: 0,
                    canReorder = !followsAddons,
                    addonKey = definition.addonKey(),
                )
            }

        val collectionItems = collectionDefinitions.map { colDef ->
            val preference = preferences[colDef.key]
            HomeCatalogSettingsItem(
                key = colDef.key,
                defaultTitle = colDef.title,
                addonName = colDef.subtitle,
                customTitle = preference?.customTitle.orEmpty(),
                enabled = preference?.enabled ?: true,
                heroSourceEnabled = false,
                order = effectiveOrder[colDef.key] ?: preference?.order ?: 0,
                isCollection = true,
                collectionId = colDef.collectionId,
                isPinnedToTop = colDef.isPinnedToTop,
            )
        }

        val personalItems = personalDefinitions.map { row ->
            val preference = preferences[row.key]
            HomeCatalogSettingsItem(
                key = row.key,
                defaultTitle = row.title,
                addonName = row.source,
                customTitle = preference?.customTitle.orEmpty(),
                enabled = preference?.enabled ?: true,
                heroSourceEnabled = preference?.heroSourceEnabled ?: false,
                order = effectiveOrder[row.key] ?: preference?.order ?: 0,
            )
        }

        val items = (catalogItems + collectionItems + personalItems)
            .sortedBy { it.order }

        _uiState.value = HomeCatalogSettingsUiState(
            heroEnabled = heroEnabled,
            showCatalogType = showCatalogType,
            hideUnreleasedContent = hideUnreleasedContent,
            followAddonsOrder = followsAddons,
            addonCatalogs = addonCatalogs,
            items = items,
        )
    }

    private fun persist() {
        HomeCatalogSettingsStorage.savePayload(
            json.encodeToString(
                StoredHomeCatalogSettingsPayload(
                    heroEnabled = heroEnabled,
                    showCatalogType = showCatalogType,
                    hideUnreleasedContent = hideUnreleasedContent,
                    followAddonsOrder = followAddonsOrder,
                    addonCatalogs = addonCatalogs,
                    layout = HomeLayout,
                    items = preferences.values.sortedBy { it.order },
                ),
            ),
        )
    }

    private fun updatePreference(
        key: String,
        pushRemote: Boolean = true,
        transform: (StoredHomeCatalogPreference) -> StoredHomeCatalogPreference,
    ) {
        ensureLoaded()
        val current = preferences[key] ?: defaultPreferenceForMissingKey(key) ?: return
        val updated = transform(current)
        if (updated == current) return
        preferences = preferences + (key to updated)
        publish()
        persist()
        HomeRepository.applyCurrentSettings()
        if (pushRemote) {
            HomeCatalogSettingsSyncService.triggerPush()
        }
    }

    private fun selectedHeroSourceCount(excludingKey: String? = null): Int {
        val catalogKeys = definitions.mapTo(mutableSetOf()) { it.key } + personalDefinitions.map { it.key }
        return preferences.count { (itemKey, preference) ->
            itemKey != excludingKey && itemKey in catalogKeys && preference.heroSourceEnabled
        }
    }

    private fun move(
        key: String,
        direction: Int,
    ) {
        ensureLoaded()
        val allKeys = effectiveOrderedKeys()
        if (allKeys.isEmpty()) return

        val orderedKeys = if (followsAddons) {
            moveCollectionInAddonsOrder(allKeys, key, direction) ?: return
        } else {
            val currentIndex = allKeys.indexOf(key)
            if (currentIndex == -1) return

            val targetIndex = currentIndex + direction
            if (targetIndex !in allKeys.indices) return

            allKeys.toMutableList().apply { add(targetIndex, removeAt(currentIndex)) }
        }

        val updatedPreferences = preferences.toMutableMap()
        orderedKeys.forEachIndexed { index, itemKey ->
            val current = updatedPreferences[itemKey] ?: return@forEachIndexed
            updatedPreferences[itemKey] = current.copy(order = index)
        }
        preferences = updatedPreferences

        publish()
        persist()
        HomeRepository.applyCurrentSettings()
        HomeCatalogSettingsSyncService.triggerPush()
    }

    fun exportToSyncPayload(): SyncHomeCatalogPayload {
        ensureLoaded()
        val catalogDefinitionsByKey = definitions.associateBy { it.key }
        val collectionDefinitionsByKey = collectionDefinitions.associateBy { it.key }
        val items = preferences.values.filterNot { ServerCatalog.isServerKey(it.key) || isPersonalKey(it.key) }.sortedBy { it.order }.map { pref ->
            val catalogDefinition = catalogDefinitionsByKey[pref.key]
            val collectionDefinition = collectionDefinitionsByKey[pref.key]
            val isCollection = collectionDefinition != null || pref.key.startsWith("collection_")
            if (isCollection) {
                SyncCatalogItem(
                    addonId = "",
                    type = "",
                    catalogId = "",
                    enabled = pref.enabled,
                    order = pref.order,
                    customTitle = pref.customTitle,
                    isCollection = true,
                    collectionId = collectionDefinition?.collectionId ?: pref.key.removePrefix("collection_"),
                    key = pref.key,
                )
            } else {
                val legacyParts = pref.key.split(':', limit = 3)
                SyncCatalogItem(
                    addonId = catalogDefinition?.addonIdForSync() ?: legacyParts.getOrElse(0) { "" },
                    type = catalogDefinition?.type ?: legacyParts.getOrElse(1) { "" },
                    catalogId = catalogDefinition?.catalogId ?: legacyParts.getOrElse(2) { "" },
                    enabled = pref.enabled,
                    order = pref.order,
                    customTitle = pref.customTitle,
                    isCollection = false,
                    key = pref.key,
                )
            }
        }
        return SyncHomeCatalogPayload(
            showCatalogType = showCatalogType,
            hideUnreleasedContent = hideUnreleasedContent,
            items = items,
        )
    }

    fun applyFromRemote(payload: SyncHomeCatalogPayload) {
        ensureLoaded()
        showCatalogType = payload.showCatalogType
        hideUnreleasedContent = payload.hideUnreleasedContent
        if (payload.items.isNotEmpty()) {
            val existingHeroState = preferences.mapValues { it.value.heroSourceEnabled }
            val remotePreferences = payload.items.associate { item ->
                val key = item.preferenceKey()
                key to StoredHomeCatalogPreference(
                    key = key,
                    customTitle = item.customTitle,
                    enabled = item.enabled,
                    heroSourceEnabled = existingHeroState[key] ?: true,
                    order = item.order,
                )
            }
            val remoteKeys = remotePreferences.keys
            val knownKeys = knownPreferenceKeys()
            val preservedPreferences = preferences.filterKeys { key ->
                key !in remoteKeys && (key in knownKeys || isPersonalKey(key) || key.requiresExplicitSyncKey())
            }
            preferences = preservedPreferences + remotePreferences
            // An order from before this layout, which another device still had.
            if (remoteKeys.any { it.startsWith(BuiltInRow) } && "${BuiltInRow}streaming" !in remoteKeys) arrange(::fromEarlierLayout)
            normalizePreferences()
        }
        hasLoaded = true
        publish()
        persist()
        HomeRepository.applyCurrentSettings()
    }

    private fun allOrderedKeys(): List<String> {
        val catalogKeys = definitions.map { it.key }
        return (catalogKeys + freeRowKeys())
            .sortedBy { key -> preferences[key]?.order ?: Int.MAX_VALUE }
    }

    /** The rows that belong to no addon, which can go anywhere even when the rest follows the addons' order. */
    private fun freeRowKeys(): List<String> = collectionDefinitions.map { it.key } + personalDefinitions.map { it.key }

    private fun pinnedCollectionKeys(): Set<String> =
        collectionDefinitions
            .asSequence()
            .filter { it.isPinnedToTop }
            .map { it.key }
            .toSet()

    private fun catalogOwnerOf(): (String) -> String? {
        val owners = definitions.associate { it.key to it.addonKey() }
        return owners::get
    }

    private fun effectiveOrderedKeys(): List<String> {
        val orderedKeys = allOrderedKeys()
        if (!followsAddons) return orderedKeys
        val pinnedKeys = pinnedCollectionKeys()
        return orderedKeys.filter { it in pinnedKeys } + followAddonsOrderKeys(
            addonKeys = definitions.map { it.key },
            collectionKeys = freeRowKeys().filterNot { it in pinnedKeys },
            referenceOrderKeys = orderedKeys.filterNot { it in pinnedKeys },
            ownerOf = catalogOwnerOf(),
        )
    }

    private fun effectiveOrderIndex(): Map<String, Int> {
        if (!followsAddons) return emptyMap()
        return effectiveOrderedKeys().withIndex().associate { (index, key) -> key to index }
    }

    private fun moveCollectionInAddonsOrder(
        orderedKeys: List<String>,
        key: String,
        direction: Int,
    ): List<String>? =
        moveCollectionAcrossAddonBlock(
            order = orderedKeys,
            key = key,
            direction = direction,
            collectionKeys = freeRowKeys().toSet(),
            pinnedKeys = pinnedCollectionKeys(),
            ownerOf = catalogOwnerOf(),
        )

    private fun enforcePinnedCollectionsAtTop() {
        val orderedKeys = allOrderedKeys()
        if (orderedKeys.isEmpty()) return

        val pinnedCollectionKeys = pinnedCollectionKeys()
        if (pinnedCollectionKeys.isEmpty()) return

        val pinnedKeys = orderedKeys.filter { it in pinnedCollectionKeys }
        if (pinnedKeys.isEmpty()) return

        val nonPinnedKeys = orderedKeys.filterNot { it in pinnedCollectionKeys }
        val reorderedKeys = pinnedKeys + nonPinnedKeys
        if (reorderedKeys == orderedKeys) return

        val updatedPreferences = preferences.toMutableMap()
        reorderedKeys.forEachIndexed { index, itemKey ->
            val current = updatedPreferences[itemKey] ?: return@forEachIndexed
            updatedPreferences[itemKey] = current.copy(order = index)
        }
        preferences = updatedPreferences
    }

    private fun defaultPreferenceForMissingKey(key: String): StoredHomeCatalogPreference? {
        val isCollection = collectionDefinitions.any { it.key == key }
        val isCatalog = definitions.any { it.key == key }
        if (!isCollection && !isCatalog && personalDefinitions.none { it.key == key }) return null

        return StoredHomeCatalogPreference(
            key = key,
            enabled = true,
            heroSourceEnabled = isCatalog &&
                selectedHeroSourceCount(excludingKey = key) < HERO_SOURCE_SELECTION_LIMIT,
            order = _uiState.value.items.firstOrNull { it.key == key }?.order
                ?: ((preferences.values.maxOfOrNull { it.order } ?: -1) + 1),
        )
    }

    private fun knownPreferenceKeys(): Set<String> =
        definitions.mapTo(mutableSetOf()) { it.key }.also { keys ->
            keys.addAll(freeRowKeys())
        }

    private fun HomeCatalogDefinition.addonKey(): String = serverConnectionId ?: manifestUrl

    private fun HomeCatalogDefinition.addonIdForSync(): String {
        val suffix = ":$type:$catalogId"
        return key.removeSuffix(suffix)
    }

    private fun SyncCatalogItem.preferenceKey(): String =
        key.ifBlank {
            if (isCollection) {
                "collection_$collectionId"
            } else {
                "$addonId:$type:$catalogId"
            }
        }

    private fun String.requiresExplicitSyncKey(): Boolean =
        !startsWith("collection_") && count { it == ':' } > 2
}

internal data class CollectionCatalogDefinition(
    val key: String,
    val collectionId: String,
    val title: String,
    val subtitle: String,
    val isPinnedToTop: Boolean,
)

internal fun visibleCollectionsWithUniqueIds(collections: List<Collection>): List<Collection> =
    collections
        .filter { collection -> collection.folders.isNotEmpty() }
        .distinctBy(Collection::id)

internal fun buildCollectionDefinitions(collections: List<Collection>): List<CollectionCatalogDefinition> =
    visibleCollectionsWithUniqueIds(collections).map { collection ->
        CollectionCatalogDefinition(
            key = "collection_${collection.id}",
            collectionId = collection.id,
            title = collection.title,
            subtitle = runBlocking { getString(Res.string.collections_folder_count, collection.folders.size) },
            isPinnedToTop = collection.pinToTop,
        )
    }

private const val BuiltInRow = "collection_$BuiltInIdPrefix"

/** These collections, but only with [addonCatalogs] those that have nothing but catalogs of addons in them. */
internal fun List<Collection>.onHome(addonCatalogs: Boolean): List<Collection> =
    if (addonCatalogs) this else filter { isBuiltInCollectionId(it.id) || !it.isOnlyAddonCatalogs() }

private fun Collection.isOnlyAddonCatalogs(): Boolean {
    val sources = folders.flatMap { it.resolvedSources }
    return sources.isNotEmpty() && sources.none { it.isTmdb || it.isTrakt }
}

private data class PersonalRowDefinition(val key: String, val title: String, val source: String)

private data class CatalogSyncInput(
    val addons: List<ManagedAddon>,
    val collections: List<Collection>,
    val locale: String,
    val serverRevision: Int,
    val addonCatalogs: Boolean,
)
