package com.nuvio.app.core.sync

import co.touchlab.kermit.Logger
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.network.SupabaseProvider
import com.nuvio.app.features.livetv.LiveTvFiles
import com.nuvio.app.features.livetv.LiveTvRepository
import com.nuvio.app.features.livetv.SharedLiveTvProfile
import com.nuvio.app.features.profiles.MAX_PROFILES
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.watchprogress.WatchProgressClock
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
private const val SEE_ALL_EVERY_MS = 24L * 60 * 60 * 1000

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
    /** When the lists that beta.13 keeps for each profile were last all looked through. */
    val sawAllAtMs: Long = 0,
) {
    companion object {
        val stored = ProfileValue("fold_synced_live_tv", serializer(), LiveTvAgreement())

        /** What is kept here can't be read. Forgets the last sync, so that this doesn't count as removed by the user. */
        fun forget() = (1..MAX_PROFILES).forEach { profileId -> stored.update(profileId) { LiveTvAgreement() } }
    }
}

/**
 * Keeps the Live TV logins and playlist links of all profiles the same in the account and here. The account has them in
 * the first profile's settings. Playlist files, favourites and reminders stay on the device.
 * Errors are never logged whole, because the server can repeat a login in them.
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
                    val agreed = LiveTvAgreement.stored.of(SharedLiveTvProfile)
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
        fun isStillSyncing() = session == LiveTvRepository.session && syncingUser(profileId) == userId
        try {
            LiveTvRepository.activate(profileId, session) // which also says when what is kept here can't be read
            val agreed = LiveTvAgreement.stored.of(SharedLiveTvProfile).takeIf { it.userId == userId } ?: LiveTvAgreement()
            val now = WatchProgressClock.nowEpochMs()
            // Beta.13 on another device may still add playlists to any profile.
            val profiles = if (now - agreed.sawAllAtMs in 0..SEE_ALL_EVERY_MS) emptyList() else ProfileRepository.state.value.profiles.map { it.profileIndex }
            val isFirst = agreed.sawAllAtMs == 0L
            if (isFirst && profiles.isEmpty()) return@withLock // they aren't loaded yet
            val own = (profiles + profileId).distinct().filter { it != SharedLiveTvProfile }.associateWith { pullOwn(it, userId, isFirst) }
            val remote = pull(SharedLiveTvProfile)
            if (!isStillSyncing()) return@withLock
            val local = LiveTvRepository.state.value.playlists
            val shared = mergeSharedLiveTv(
                local, agreed.marks, remote, LiveTvRepository.joined(), own.filterNotNullValues(), LiveTvRepository.spares(),
            )
            val playlists = shared.merge.playlists
            val sawEach = own.values.none { it == null }
            // Only a profile that didn't answer knows whether a playlist of its own moved, or went.
            val isUnsure = local.any { mine -> playlists.none { it.id == mine.id } } ||
                LiveTvRepository.joined().values.any { it in own && own[it] == null }
            if (isFirst && !sawEach && isUnsure) return@withLock
            if (!LiveTvRepository.applySync(profileId, local, playlists, session, shared.spares)) return@withLock
            remember(agreed.copy(userId = userId, marks = shared.merge.remoteMarks))
            if (shared.upload != null) {
                push(SharedLiveTvProfile, shared.upload)
                if (!isStillSyncing()) return@withLock
            }
            // Not those of the list here: a login can be in it twice, with a password that the account doesn't have yet.
            val marks = shared.upload?.let(::liveTvMarks) ?: shared.merge.remoteMarks
            remember(agreed.copy(userId = userId, marks = marks))
            shared.notes.forEach { (other, note) ->
                // Beta.13 may have changed it meanwhile, and what is sent replaces all of it.
                val settings = pull(other)
                if (!isStillSyncing()) return@withLock
                push(other, settings.noteMoved(note))
            }
            if (profiles.isNotEmpty() && sawEach && isStillSyncing()) {
                remember(LiveTvAgreement(userId, marks, sawAllAtMs = now))
                LiveTvRepository.forgetJoined()
            }
        } catch (error: RestException) {
            // A server that doesn't keep these settings leaves the playlists on this device.
            if (!AuthRepository.signOutIfSessionInvalid(error, "Live TV sync")) {
                log.w { "The account didn't take the Live TV playlists: ${error.statusCode}" }
            }
        }
    }

    private fun remember(agreement: LiveTvAgreement) = LiveTvAgreement.stored.update(SharedLiveTvProfile) { agreement }

    /** What [profileId] has for itself. Null when the server refuses it, which holds up no other profile. */
    private suspend fun pullOwn(profileId: Int, userId: String, isFirst: Boolean): OwnLiveTv? {
        val settings = try {
            pull(profileId)
        } catch (error: RestException) {
            if (AuthRepository.signOutIfSessionInvalid(error, "Live TV sync")) throw error
            log.w { "The playlists of profile $profileId wait for the next sync: ${error.statusCode}" }
            return null
        }
        // What beta.13 agreed on here tells nothing any more once its lists were joined.
        val agreed = LiveTvAgreement.stored.of(profileId).takeIf { isFirst && it.userId == userId }
        return OwnLiveTv(settings, agreed?.marks.orEmpty())
    }

    private fun Map<Int, OwnLiveTv?>.filterNotNullValues(): Map<Int, OwnLiveTv> =
        mapNotNull { (profileId, own) -> own?.let { profileId to it } }.toMap()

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
