package com.nuvio.app.features.settings

import com.nuvio.app.core.sync.ProfileSettingsSync
import com.nuvio.app.features.addons.AddAddonResult
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.collection.CollectionRepository
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.SyncHomeCatalogPayload
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.foldable.ProfileValues
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * One profile's settings as a file. Sign-ins and API keys never go in. Links can hold a key of their own, so
 * add-ons and the poster service only go in when the person asks for them. Idea from Nuvio Enhanced (GPL-3.0).
 */
@Serializable
internal data class SettingsBackup(
    val format: String = Format,
    val version: Int = Version,
    val settings: JsonObject = JsonObject(emptyMap()),
    /** The settings that stay on the device otherwise, by their storage key. */
    val device: JsonObject = JsonObject(emptyMap()),
    val home: SyncHomeCatalogPayload? = null,
    /** The collections in the same text that the Collections page shares. */
    val collections: String? = null,
    @SerialName("addon_links") val addonLinks: List<String> = emptyList(),
) {
    fun toJson(): String = json.encodeToString(serializer(), this)

    companion object {
        const val Format = "nuvio_max_settings"
        const val Version = 1
        const val MaxBytes = 8 * 1024 * 1024
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

        /** Null when the text isn't one of these files, or comes from a newer app. */
        fun parse(text: String): SettingsBackup? =
            runCatching { json.decodeFromString(serializer(), text.removePrefix("\uFEFF").trim()) }.getOrNull()
                ?.takeIf { it.format == Format && it.version <= Version }
    }
}

internal object SettingsBackups {
    fun fileName(): String = "nuvio-max-settings-${CurrentDateProvider.todayIsoDate()}.json"

    fun create(includeLinks: Boolean): SettingsBackup = SettingsBackup(
        settings = ProfileSettingsSync.exportForBackup(includeLinks),
        device = ProfileValues.export(),
        home = HomeCatalogSettingsRepository.exportToSyncPayload(),
        collections = CollectionRepository.exportToJson(),
        addonLinks = if (includeLinks) AddonRepository.uiState.value.addons.map { it.manifestUrl } else emptyList(),
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * Puts the file's settings in place and gives the number of add-ons that couldn't be added. Null when something in
     * the file can't be read. Goes on when the page closes, so that a profile never gets half of a file.
     */
    suspend fun restore(backup: SettingsBackup): Int? = scope.async {
        runCatching { put(backup) }.getOrNull()
    }.await()

    private suspend fun put(backup: SettingsBackup): Int {
        val profileId = ProfileRepository.activeProfileId
        ProfileSettingsSync.applyBackup(backup.settings)
        ProfileValues.import(backup.device)
        val installed = AddonRepository.uiState.value.addons.mapTo(HashSet()) { it.manifestUrl }
        val failed = backup.addonLinks.filter { it !in installed }
            .count { ProfileRepository.activeProfileId != profileId || AddonRepository.addAddon(it) !is AddAddonResult.Success }
        if (ProfileRepository.activeProfileId != profileId) return failed
        backup.collections?.takeIf { it.isNotBlank() && it != "[]" }?.let(CollectionRepository::importFromJson)
        backup.home?.let(HomeCatalogSettingsRepository::applyFromRemote)
        return failed
    }
}
