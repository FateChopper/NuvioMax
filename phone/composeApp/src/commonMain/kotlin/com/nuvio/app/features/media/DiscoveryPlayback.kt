package com.nuvio.app.features.media

import com.nuvio.app.features.debrid.TorBoxMusicCache
import com.nuvio.app.features.debrid.TorBoxMusicResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The only path from Discover to TorBox. Never hand off URLs from arbitrary addons. */
internal object DiscoveryPlayback {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val active = MutableStateFlow<DiscoveryTransfers?>(null)
    val transfers = active.asStateFlow()
    private var account: Any? = null

    fun play(track: AudioTrack, manual: Boolean = false) {
        if (!DiscoveryCatalog.canCache(track)) return
        kotlinx.atomicfu.locks.synchronized(mediaLock) {
            if (MediaRepository.profile == null || (!manual && !MediaRepository.library.value.cacheDiscover)) return
            if (!TorBoxMusicCache.connected()) return
            val owner = TorBoxMusicCache.owner
            if (owner !== account) {
                active.value?.clear()
                account = owner
                active.value = DiscoveryTransfers(
                    scope, current = { owner === TorBoxMusicCache.owner },
                    submit = { song ->
                        // Re-check the recording, license and download host even for a saved playlist.
                        val file = MediaCatalog.discovery.cacheUrl(song)
                        if (file == null) TorBoxMusicResult.Unavailable
                        else TorBoxMusicCache.resolve(song.url, file, owner)
                    },
                    probe = { url -> TorBoxMusicCache.probe(url, owner) },
                )
            }
            active.value?.start(track)
        }
    }

    fun retryDirect(url: String): Boolean {
        if (active.value?.retryDirect(url) != true) return false
        TorBoxMusicCache.invalidate(url)
        return true
    }

    fun clear() {
        active.value?.clear()
        active.value = null
        account = null
    }
}
