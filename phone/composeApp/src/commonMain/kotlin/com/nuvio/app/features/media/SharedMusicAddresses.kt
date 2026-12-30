package com.nuvio.app.features.media

import com.nuvio.app.foldable.FoldProfileStorage

/** Share suggestions, never installed manifests. No path, token, settings, credentials or LAN endpoint. */
internal object SharedMusicAddresses {
    private const val Key = "music_public_origins_v1"
    private val publicOrigin = Regex("""https://(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}""", RegexOption.IGNORE_CASE)

    fun address(addon: MusicAddon): String? {
        if (addon.query.isNotEmpty() || addon.settings.isNotEmpty() || !publicOrigin.matches(addon.base)) return null
        val base = addon.base.lowercase()
        if (listOf(".local", ".lan", ".internal", ".localhost", ".home", ".arpa").any { base.endsWith(it) }) return null
        return base
    }

    private fun read(): List<String> = FoldProfileStorage.load(Key).orEmpty().lines().filter(publicOrigin::matches)

    fun suggestions(installed: List<MusicAddon>): List<String> =
        read().filterNot { base -> installed.any { it.base.equals(base, ignoreCase = true) } }

    fun add(addons: List<MusicAddon>) {
        val safe = addons.mapNotNull(::address)
        if (safe.isEmpty()) return
        val before = read()
        val after = (safe + before).distinct().take(32)
        if (before != after) FoldProfileStorage.save(Key, after.joinToString("\n"))
    }

    fun remove(addon: MusicAddon) {
        val base = address(addon) ?: return
        FoldProfileStorage.save(Key, (read() - base).joinToString("\n"))
    }
}
