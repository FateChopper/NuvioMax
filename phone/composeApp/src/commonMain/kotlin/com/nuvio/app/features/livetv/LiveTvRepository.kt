package com.nuvio.app.features.livetv

import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.features.profiles.MAX_PROFILES
import com.nuvio.app.features.watchprogress.WatchProgressClock
import com.nuvio.app.foldable.FoldProfileStorage
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** The active profile's playlists, favourites and guide. `LiveTvSync` keeps the logins and links in the account. */
internal object LiveTvRepository {
    private const val BaseKey = "fold_live_tv"
    private const val MaxRecent = 20
    private const val PlaylistMaxAgeMs = 24L * 60 * 60 * 1000
    private const val GuideMaxAgeMs = 12L * 60 * 60 * 1000

    /** How long a guide in memory is used before the hours it covers are read again. */
    private const val GuideReloadMs = 3L * 60 * 60 * 1000

    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutableState = MutableStateFlow(LiveTvUiState())
    val state: StateFlow<LiveTvUiState> = mutableState.asStateFlow()

    private var loadJob: Job? = null
    private val refreshes = SupervisorJob()
    private var guideJob: Job? = null
    private var guideLoadedAtMs = 0L
    private val saving = SynchronizedObject()

    /** Another one after each sign-out, so that what one account started never ends up in the next one's list. */
    var session = 0
        private set
    private var isWiping = false

    /** For the jobs above and what belongs to them: Home asks for channels off the main thread. */
    private val loading = SynchronizedObject()
    private var alsoGuided: List<LiveTvChannel> = emptyList()

    /** Switches to [profileId]'s playlists. Reads only their names; [open] reads the channels. */
    fun activate(profileId: Int, session: Int = this.session) = synchronized(loading) {
        if (isWiping || session != this.session || mutableState.value.profileId == profileId) return@synchronized
        stopLoading()
        mutableState.value = LiveTvUiState(profileId = profileId, library = stored(profileId))
    }

    /** Live TV is on screen: reads the channels and guide, and updates what is old. */
    fun open() = synchronized(loading) {
        val now = WatchProgressClock.nowEpochMs()
        if (loadJob?.isActive == true) return@synchronized
        val profileId = mutableState.value.profileId ?: return@synchronized
        loadJob = scope.launch {
            mutableState.value.playlists.forEach { playlist ->
                if (playlist.id in mutableState.value.channelsByPlaylist) return@forEach
                attempt(profileId, playlist, download = false)
            }
            if (now - guideLoadedAtMs > GuideReloadMs) loadGuide()
            mutableState.value.playlists
                .filter { it.isOnline && now - it.updatedAtMs > PlaylistMaxAgeMs }
                .forEach { if (mutableState.value.profileId == profileId) attempt(profileId, it, download = true) }
        }
    }

    /** Adds the playlist at [url]. Null when it worked; a failed one leaves nothing behind. */
    suspend fun add(url: String, name: String, guideUrl: String): LiveTvProblem? {
        val link = webLink(url) ?: return LiveTvProblem.NotAPlaylist
        val playlist = LiveTvPlaylist(
            id = newLiveTvPlaylistId(),
            name = name.trim().ifEmpty { hostOf(link) },
            url = link,
            guideUrl = webLink(guideUrl),
        )
        return addNew(playlist, download = true)
    }

    /** Adds the channels of the provider that [login] signs in at. Null when it worked. */
    suspend fun addLogin(login: LiveTvLogin, name: String): LiveTvProblem? = addNew(
        LiveTvPlaylist(id = newLiveTvPlaylistId(), name = name.trim().ifEmpty { hostOf(login.server) }, login = login),
        download = true,
    )

    /**
     * [channel] with a link that plays now. Most have one already; a Stalker portal makes one for each viewing.
     * Throws [LiveTvException] when the portal gives none.
     */
    suspend fun ready(channel: LiveTvChannel): LiveTvChannel {
        if (!channel.needsLink) return channel
        val state = mutableState.value
        val login = state.playlists.firstOrNull { playlist ->
            playlist.login != null && state.channelsByPlaylist[playlist.id].orEmpty().any { it.id == channel.id }
        }?.login ?: throw LiveTvException(LiveTvProblem.FileMissing)
        val portal = LiveTvPortal(login, LiveTvFiles::text)
        val link = withContext(Dispatchers.Default) {
            try {
                portal.streamLink(channel.streamUrl)
            } catch (_: LiveTvException) {
                // A session ends after a while, so the second try signs in again.
                LiveTvPortal.forgetSession()
                portal.streamLink(channel.streamUrl)
            }
        }
        return channel.copy(streamUrl = link, streamType = streamTypeOf(link))
    }

    /** Adds the playlist file already copied under [id]. */
    suspend fun addFile(id: String, fileName: String): LiveTvProblem? =
        addNew(LiveTvPlaylist(id = id, name = fileName.substringBeforeLast('.').ifBlank { "M3U" }), download = false)

    /** Downloads a playlist again. Its channels stay as they are when that fails. */
    fun refresh(id: String) {
        val current = mutableState.value
        val profileId = current.profileId ?: return
        val playlist = current.playlists.firstOrNull { it.id == id && it.isOnline } ?: return
        scope.launch(refreshes) {
            if (attempt(profileId, playlist, download = true)) loadGuide()
        }
    }

    fun edit(id: String, name: String, guideUrl: String) {
        val before = mutableState.value.playlists.firstOrNull { it.id == id } ?: return
        val after = before.copy(name = name.trim().ifEmpty { before.name }, guideUrl = webLink(guideUrl))
        if (after == before) return
        changeLibrary { library -> library.copy(playlists = library.playlists.map { if (it.id == id) after else it }) }
        if (after.guideUrl != before.guideUrl) loadGuide()
    }

    fun remove(id: String) {
        val gone = mutableState.value.channelsByPlaylist[id].orEmpty().mapTo(HashSet()) { it.id }
        mutableState.update {
            it.copy(channelsByPlaylist = it.channelsByPlaylist - id, problems = it.problems - id, busy = it.busy - id, filter = LiveTvFilter.All)
        }
        changeLibrary { library ->
            library.copy(
                playlists = library.playlists.filterNot { it.id == id },
                favourites = library.favourites.filterNot { it in gone },
                reminders = library.reminders.filterNot { it.channelId in gone },
                wall = library.wall.filterNot { it in gone },
                recent = library.recent.filterNot { it in gone },
            )
        }
        LiveTvFiles.delete(id)
    }

    /**
     * Takes over [after], which a sync made of the playlists [before]. False when those changed meanwhile. What is new
     * is read at once only when Live TV was opened, and no channel is ever played for it. False too when the account
     * that the sync began with in [session] has signed out.
     */
    fun applySync(profileId: Int, before: List<LiveTvPlaylist>, after: List<LiveTvPlaylist>, session: Int = this.session): Boolean {
        val isTaken = synchronized(saving) {
            val current = mutableState.value
            if (session != this.session || current.profileId != profileId || current.playlists != before) return@synchronized false
            if (before == after) return true
            val kept = after.mapTo(HashSet()) { it.id }
            before.filterNot { it.id in kept }.forEach { remove(it.id) }
            changeLibrary { it.copy(playlists = after) }
            true
        }
        if (!isTaken) return false
        if (loadJob != null) open()
        return true
    }

    fun toggleFavourite(channelId: String) = changeLibrary { library ->
        library.copy(favourites = if (channelId in library.favourites) library.favourites - channelId else library.favourites + channelId)
    }

    fun toggleReminder(reminder: LiveTvReminder) {
        val now = WatchProgressClock.nowEpochMs()
        changeLibrary { it.copy(reminders = it.reminders.toggled(reminder, now)) }
        val isSet = mutableState.value.library.reminders.any { it.key == reminder.key }
        if (isSet) LiveTvReminderAlarms.set(reminder) else LiveTvReminderAlarms.cancel(reminder)
    }

    /** [channelId] starts to play. Moves it to the front of the channels watched last. */
    fun watched(channelId: String) = changeLibrary { it.copy(recent = (listOf(channelId) + (it.recent - channelId)).take(MaxRecent)) }

    /** Looks up channels with these [names] in the guides too. They are the add-ons', which bring no guide. */
    fun alsoGuide(names: List<String>) = synchronized(loading) {
        if (names == alsoGuided.map { it.name }) return@synchronized
        alsoGuided = names.map { LiveTvChannel(id = "", name = it, streamUrl = "") }
        if (guideLoadedAtMs > 0L) loadGuide()
    }

    fun setWall(channelIds: List<String>) = changeLibrary { it.copy(wall = channelIds) }

    /** Every profile's reminders as stored, for the alarms, which can go off without the app running. */
    fun storedReminders(): List<LiveTvReminder> = (1..MAX_PROFILES).flatMap { stored(it).reminders }

    /** The channel called [id] once its playlist is read. Null when none has it. */
    suspend fun awaitChannel(id: String): LiveTvChannel? {
        open()
        // Reading goes on with the guide and with playlists that are old, which nobody should wait for here.
        loadJob?.let { reading ->
            coroutineScope {
                val found = launch { state.first { channel(id) != null } }
                val done = launch {
                    reading.join()
                    found.cancel()
                }
                found.join()
                done.cancel()
            }
        }
        return channel(id)
    }

    fun show(filter: LiveTvFilter) = mutableState.update { it.copy(filter = filter) }

    fun channel(id: String?): LiveTvChannel? = mutableState.value.channels.firstOrNull { it.id == id }

    /** A deleted profile's playlists go, so a new profile in its slot starts with none. */
    fun forgetProfile(profileIndex: Int) {
        val playlists = stored(profileIndex).playlists
        FoldProfileStorage.save(ProfileScopedKey.of(BaseKey, profileIndex), null)
        AddedChannelStore.forgetProfile(profileIndex)
        playlists.forEach { LiveTvFiles.delete(it.id) } // after the save, which a download that ends now looks at
        if (mutableState.value.profileId == profileIndex) clearLocalState()
    }

    /**
     * Sign-out: memory goes before [wipeStorage] removes what is stored, and nothing is read or saved until that is
     * done. Otherwise a download that ends in between would save the list again, with its logins, for the next account.
     */
    fun wipe(wipeStorage: () -> Unit) {
        synchronized(loading) {
            isWiping = true
            clearLocalState()
        }
        try {
            wipeStorage()
        } finally {
            synchronized(loading) { isWiping = false }
        }
    }

    /** Forgets what is in memory, once a change that is being saved has ended. */
    fun clearLocalState() = synchronized(loading) {
        stopLoading()
        synchronized(saving) {
            session++
            mutableState.value = LiveTvUiState()
        }
    }

    private suspend fun addNew(playlist: LiveTvPlaylist, download: Boolean): LiveTvProblem? {
        val profileId = mutableState.value.profileId
        val session = session
        val outcome = CompletableDeferred<LiveTvProblem?>()
        val added = playlist.copy(updatedAtMs = WatchProgressClock.nowEpochMs())
        fun show(channels: List<LiveTvChannel>, busy: Boolean) {
            if (mutableState.value.profileId != profileId) return
            if (!outcome.isCompleted) changeLibrary(session) { it.copy(playlists = it.playlists + added) }
            showChannels(profileId, added.id, channels, busy)
            outcome.complete(null)
        }
        // On its own, because the rest of a long playlist arrives after the user has gone on to its first channels.
        val job = scope.launch(refreshes) {
            try {
                show(channelsOf(playlist, download) { show(it, busy = true) }, busy = false)
                loadGuide()
            } catch (error: LiveTvException) {
                mutableState.update { state ->
                    if (state.playlists.none { it.id == added.id }) state
                    else state.copy(problems = state.problems + (added.id to error.problem), busy = state.busy - added.id)
                }
                deleteUnlessListed(profileId, added.id)
                outcome.complete(error.problem)
            } finally {
                deleteUnlessListed(profileId, added.id)
            }
        }
        // The profile may have changed before there was anything to show.
        job.invokeOnCompletion { outcome.complete(null) }
        return try {
            outcome.await()
        } catch (error: CancellationException) {
            if (!outcome.isCompleted) job.cancel()
            throw error
        }
    }

    private fun showChannels(profileId: Int?, id: String, channels: List<LiveTvChannel>, busy: Boolean) = mutableState.update { state ->
        if (state.profileId != profileId || state.playlists.none { it.id == id }) return@update state
        state.copy(
            channelsByPlaylist = state.channelsByPlaylist + (id to channels),
            problems = state.problems - id,
            busy = if (busy) state.busy + id else state.busy - id,
        ).let { updated ->
            // The groups are also worked out here to spare the main thread.
            val groups = updated.groups
            val shownGroup = (updated.filter as? LiveTvFilter.Group)?.name
            if (shownGroup == null || shownGroup in groups) updated else updated.copy(filter = LiveTvFilter.All)
        }
    }

    /** A playlist removed while it was arriving leaves no copy. */
    private fun deleteUnlessListed(profileId: Int?, id: String) {
        if (profileId == null || stored(profileId).playlists.none { it.id == id }) LiveTvFiles.delete(id)
    }

    /** Reads [profileId]'s [playlist] into the state, or records why that failed. */
    private suspend fun attempt(profileId: Int, playlist: LiveTvPlaylist, download: Boolean): Boolean {
        fun update(change: (LiveTvUiState) -> LiveTvUiState) = mutableState.update { state ->
            if (state.profileId == profileId && state.playlists.any { it.id == playlist.id }) change(state) else state
        }
        update { it.copy(busy = it.busy + playlist.id) }
        return try {
            val channels = channelsOf(playlist, download)
            showChannels(profileId, playlist.id, channels, busy = false)
            if (download && mutableState.value.profileId == profileId) {
                val now = WatchProgressClock.nowEpochMs()
                changeLibrary { library ->
                    library.copy(playlists = library.playlists.map { if (it.id == playlist.id) it.copy(updatedAtMs = now) else it })
                }
            }
            true
        } catch (error: LiveTvException) {
            update { it.copy(problems = it.problems + (playlist.id to error.problem)) }
            false
        } finally {
            update { it.copy(busy = it.busy - playlist.id) }
            // Cancelling may come too late to stop the file of a playlist that is gone from being put back.
            if (playlist.isOnline) deleteUnlessListed(profileId, playlist.id)
        }
    }

    /** The channels of [playlist], from its copy unless [download] is set or the copy is gone. */
    private suspend fun channelsOf(
        playlist: LiveTvPlaylist,
        download: Boolean,
        onChannels: (List<LiveTvChannel>) -> Unit = {},
    ): List<LiveTvChannel> {
        val parsed = if (download && playlist.login != null) {
            LiveTvPortal.forgetSession()
            LiveTvFiles.keep(playlist.id, LiveTvPortal(playlist.login, LiveTvFiles::text).playlist(), onChannels)
        } else if (download && playlist.url != null) {
            LiveTvFiles.download(playlist.id, playlist.url, onChannels)
        } else try {
            LiveTvFiles.read(playlist.id)
        } catch (error: LiveTvException) {
            if (!playlist.isOnline) throw error
            return channelsOf(playlist, download = true, onChannels)
        }
        headerGuides.update { it + (playlist.id to parsed.guideUrls) }
        val channels = if (parsed.isStream && playlist.url != null) listOf(liveTvStreamChannel(playlist, playlist.url)) else parsed.channels
        return channels.ifEmpty { throw LiveTvException(LiveTvProblem.NotAPlaylist) }
    }

    /** Guide links found in the playlists' headers, by playlist id. */
    private val headerGuides = MutableStateFlow<Map<String, List<String>>>(emptyMap())

    private fun loadGuide() = synchronized(loading) {
        guideJob?.cancel()
        val now = WatchProgressClock.nowEpochMs()
        val others = alsoGuided
        guideLoadedAtMs = now
        guideJob = scope.launch {
            val asked = mutableState.value
            val wanted = asked.playlists.flatMap { playlist ->
                val channels = asked.channelsByPlaylist[playlist.id] ?: return@flatMap emptyList()
                guideUrlsOf(playlist).map { it to channels + others }
            }
            fun show(guides: List<LiveTvGuide>) = mutableState.update {
                if (it.profileId == asked.profileId) it.copy(guide = guides.fold(LiveTvGuide(), LiveTvGuide::plus)) else it
            }
            // Going through a guide file takes seconds, so what was found in it last time comes first.
            val saved = wanted.map { (url, channels) -> LiveTvFiles.savedGuide(url, channels) }
            if (saved.any { it != null }) show(saved.mapNotNull { it?.guide })
            if (wanted.isNotEmpty() && saved.all { it != null && now - it.readAtMs in 0..GuideReloadMs }) {
                val readAtMs = saved.minOf { it?.readAtMs ?: now }
                synchronized(loading) { if (isActive) guideLoadedAtMs = readAtMs }
                return@launch
            }
            show(
                wanted.mapIndexedNotNull { index, (url, channels) ->
                    try {
                        LiveTvFiles.guide(url, channels, now, GuideMaxAgeMs)
                    } catch (_: LiveTvException) {
                        saved[index]?.guide // channels play without a guide
                    }
                },
            )
        }
    }

    private fun guideUrlsOf(playlist: LiveTvPlaylist): List<String> =
        playlist.guideUrl?.let(::listOf)
            ?: headerGuides.value[playlist.id]?.takeIf { it.isNotEmpty() }
            ?: listOfNotNull(playlist.url?.let(::guideUrlBeside))

    private fun stopLoading() = synchronized(loading) {
        loadJob?.cancel()
        loadJob = null
        refreshes.cancelChildren()
        guideJob?.cancel()
        guideLoadedAtMs = 0L
        alsoGuided = emptyList()
    }

    /** One at a time, so that an older state is never saved over a newer one. */
    private fun changeLibrary(session: Int = this.session, change: (LiveTvLibrary) -> LiveTvLibrary) = synchronized(saving) {
        if (session != this.session) return@synchronized
        val before = mutableState.getAndUpdate { it.copy(library = change(it.library)) }
        val profileId = before.profileId ?: return@synchronized
        val library = mutableState.value.takeIf { it.profileId == profileId }?.library ?: return@synchronized
        FoldProfileStorage.save(
            ProfileScopedKey.of(BaseKey, profileId),
            if (library == LiveTvLibrary()) null else json.encodeToString(LiveTvLibrary.serializer(), library),
        )
    }

    private fun stored(profileId: Int): LiveTvLibrary =
        FoldProfileStorage.load(ProfileScopedKey.of(BaseKey, profileId))
            ?.let { runCatching { json.decodeFromString(LiveTvLibrary.serializer(), it) }.getOrNull() }
            ?: LiveTvLibrary()
}
