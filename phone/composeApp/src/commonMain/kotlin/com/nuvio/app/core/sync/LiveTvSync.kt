package com.nuvio.app.core.sync

import co.touchlab.kermit.Logger
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.network.SupabaseProvider
import com.nuvio.app.features.livetv.LiveTvFiles
import com.nuvio.app.features.livetv.LiveTvRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.foldable.ProfileValue
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val LIVE_TV_PUSH_DEBOUNCE_MS = 500L

/** NUVIO MAX's own settings in the account, shared by its phone, TV and desktop apps. Nuvio's apps never touch them. */
private const val NUVIO_MAX_SYNC_PLATFORM = "nuvio-max"

@Serializable
private data class NuvioMaxSettings(
    @SerialName("settings_json") val settings: JsonObject? = null,
)

/** What the Live TV playlists were in the account of [userId] at the last sync, as marks that hold no login. */
@Serializable
internal data class LiveTvAgreement(
    val userId: String = "",
    val marks: Map<String, String> = emptyMap(),
) {
    companion object {
        val stored = ProfileValue("fold_synced_live_tv", serializer(), LiveTvAgreement())
    }
}

/**
 * Keeps each profile's Live TV logins and playlist links the same in the account and here. Playlist files, favourites
 * and reminders stay on the device. Errors are never logged whole, because the server can repeat a login in them.
 */
object LiveTvSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val log = Logger.withTag("LiveTvSync")
    private val syncMutex = Mutex()
    private var observeJob: Job? = null

    @OptIn(FlowPreview::class)
    fun startObserving() {
        if (observeJob?.isActive == true || !LiveTvFiles.supported) return
        observeJob = scope.launch {
            LiveTvRepository.state
                .map { it.profileId to liveTvMarks(it.playlists) }
                .distinctUntilChanged()
                .debounce(LIVE_TV_PUSH_DEBOUNCE_MS)
                .collect { (profileId, marks) ->
                    val userId = profileId?.let(::syncingUser) ?: return@collect
                    val agreed = LiveTvAgreement.stored.of(profileId)
                    // The first sync of a profile comes with the rest of its data.
                    if (agreed.userId != userId || agreed.marks == marks) return@collect
                    try {
                        syncFromRemote(profileId)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Throwable) {
                        log.w { "Live TV change of profile $profileId waits for the next sync: ${error::class.simpleName}" }
                    }
                }
        }
    }

    fun clearAccountState() {
        observeJob?.cancel()
        observeJob = null
    }

    suspend fun syncFromRemote(profileId: Int) = syncMutex.withLock {
        val session = LiveTvRepository.session
        val userId = syncingUser(profileId) ?: return@withLock
        try {
            val remote = pull(profileId)
            if (syncingUser(profileId) != userId) return@withLock
            LiveTvRepository.activate(profileId, session)
            val local = LiveTvRepository.state.value.playlists
            val agreed = LiveTvAgreement.stored.of(profileId)
            val merged = mergeLiveTv(local, agreed.marks.takeIf { agreed.userId == userId }.orEmpty(), remote)
            if (!LiveTvRepository.applySync(profileId, local, merged.playlists, session)) return@withLock
            remember(profileId, userId, merged.remoteMarks)
            if (merged.upload != null) {
                push(profileId, merged.upload)
                if (syncingUser(profileId) != userId) return@withLock
                remember(profileId, userId, liveTvMarks(merged.playlists))
            }
        } catch (error: RestException) {
            // A server that doesn't keep these settings leaves the playlists on this device.
            if (!AuthRepository.signOutIfSessionInvalid(error, "Live TV sync")) {
                log.w { "The account didn't take the Live TV playlists: ${error.statusCode}" }
            }
        }
    }

    private fun remember(profileId: Int, userId: String, marks: Map<String, String>) =
        LiveTvAgreement.stored.update(profileId) { LiveTvAgreement(userId, marks) }

    private suspend fun pull(profileId: Int): JsonObject? = SupabaseProvider.client.postgrest
        .rpc(
            "sync_pull_profile_settings_blob",
            buildJsonObject {
                put("p_profile_id", profileId)
                put("p_platform", NUVIO_MAX_SYNC_PLATFORM)
            },
        )
        .decodeList<NuvioMaxSettings>()
        .firstOrNull()
        ?.settings

    private suspend fun push(profileId: Int, settings: JsonObject) {
        SupabaseProvider.client.postgrest.rpc(
            "sync_push_profile_settings_blob",
            buildJsonObject {
                put("p_profile_id", profileId)
                put("p_platform", NUVIO_MAX_SYNC_PLATFORM)
                put("p_settings_json", settings)
                putSyncOriginClientId()
            },
        )
    }

    /** Whose account [profileId] syncs with now. Null while it isn't active or nobody is signed in. */
    private fun syncingUser(profileId: Int): String? {
        val state = AuthRepository.state.value as? AuthState.Authenticated ?: return null
        return state.userId.takeIf {
            LiveTvFiles.supported && !state.isAnonymous && ProfileRepository.activeProfileId == profileId
        }
    }
}
