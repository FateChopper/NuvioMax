package com.nuvio.app.features.media

import com.nuvio.app.foldable.FoldProfileStorage

/** The sign-ins and history the sites keep on this phone. All profiles share one browser, so it is emptied between them. */
internal object SiteData {
    private const val OwnerKey = "fold_media_sites"

    /**
     * To be done before [profileId] opens a site: it must not find the accounts of another profile there. False when what was
     * there could not be cleared, and then no site may be opened.
     */
    suspend fun claim(profileId: Int): Boolean {
        val owner = profileId.toString()
        if (FoldProfileStorage.load(OwnerKey) == owner) return true
        if (!clearSites()) return false
        FoldProfileStorage.save(OwnerKey, owner)
        return true
    }

    /** A new profile can get the number of a deleted one. */
    fun forgetProfile(profileIndex: Int) {
        if (FoldProfileStorage.load(OwnerKey) == profileIndex.toString()) clearLocalState()
    }

    /** At sign-out. Nothing waits for it, but the next [claim] empties the browser once more. */
    fun clearLocalState() {
        FoldProfileStorage.save(OwnerKey, null)
        startClearingSites()
    }
}

/** Forgets cookies, storage and cache of all sites. True once the cookies are gone. */
internal expect suspend fun clearSites(): Boolean

/** [clearSites] from any thread, without waiting. */
internal expect fun startClearingSites()
