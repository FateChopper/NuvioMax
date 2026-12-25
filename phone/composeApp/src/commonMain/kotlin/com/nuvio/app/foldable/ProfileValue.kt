package com.nuvio.app.foldable

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * One small value per profile, kept on this device as JSON in [FoldProfileStorage]. [baseKey] has to be on
 * `AccountDefaultsWipeKeys`, and the value in [ProfileValues.all], so sign-out and a deleted profile clear it.
 */
internal class ProfileValue<T>(
    private val baseKey: String,
    private val serializer: KSerializer<T>,
    private val default: T,
) {
    private val cache = MutableStateFlow<Map<Int, T>>(emptyMap())
    val state: StateFlow<Map<Int, T>> = cache.asStateFlow()

    /** The active profile's value. */
    val current: T get() = of(ProfileRepository.activeProfileId)

    fun of(profileId: Int): T = cache.value[profileId] ?: run {
        val loaded = FoldProfileStorage.load(ProfileScopedKey.of(baseKey, profileId))
            ?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }
            ?: default
        @Suppress("UNCHECKED_CAST")
        cache.updateAndGet { if (profileId in it) it else it + (profileId to loaded) }[profileId] as T
    }

    fun update(profileId: Int = ProfileRepository.activeProfileId, transform: (T) -> T) {
        val previous = of(profileId)
        val next = transform(previous)
        if (next == previous) return
        cache.update { it + (profileId to next) }
        val payload = if (next == default) null else json.encodeToString(serializer, next)
        FoldProfileStorage.save(ProfileScopedKey.of(baseKey, profileId), payload)
    }

    /** The active profile's value for a settings backup, or null while it is the default. */
    fun export(): Pair<String, JsonElement>? =
        current.takeIf { it != default }?.let { baseKey to json.encodeToJsonElement(serializer, it) }

    /** Takes the value from a backup that [export] filled. A backup without it means the default. */
    fun import(values: JsonObject) {
        val value = values[baseKey]?.let { runCatching { json.decodeFromJsonElement(serializer, it) }.getOrNull() }
        update { value ?: default }
    }

    /** A deleted profile's value goes, in memory and on disk, so a new profile in its slot starts with the default. */
    fun forgetProfile(profileId: Int) {
        cache.update { it - profileId }
        FoldProfileStorage.save(ProfileScopedKey.of(baseKey, profileId), null)
    }

    /** Sign-out: memory goes here, and the platform wipe removes what is stored. */
    fun clearLocalState() {
        cache.value = emptyMap()
    }

    /** The active profile's value, following changes to it and of the profile. */
    @Composable
    fun collect(): T {
        val profiles by ProfileRepository.state.collectAsStateWithLifecycle()
        val values by state.collectAsStateWithLifecycle()
        return remember(profiles, values) { current }
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    }
}
