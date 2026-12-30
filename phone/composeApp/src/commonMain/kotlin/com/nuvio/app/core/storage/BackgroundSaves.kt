package com.nuvio.app.core.storage

import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import kotlin.concurrent.Volatile
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Saves what belongs to a profile without holding up the caller: turning a long list into text takes several frames.
 * One job at a time works for a profile; of the saves that come meanwhile only the newest is written.
 */
internal class BackgroundSaves<T : Any>(
    private val scope: CoroutineScope,
    private val encode: (T) -> String,
    private val write: (profileId: Int, text: String) -> Unit,
) {
    private class Save<T>(val number: Long, val value: T)

    private val lock = SynchronizedObject()
    private val waiting = mutableMapOf<Int, Save<T>>()
    private val working = mutableSetOf<Int>()
    private val written = mutableMapOf<Int, Long>()
    private var last = 0L
    private var forgotten = 0L

    /** Goes up when a wipe begins and when it ends: a save that waited for it at the lock belongs to the old account. */
    @Volatile private var wipes = 0

    /** What isn't written yet, which is newer than what is stored. */
    fun waiting(profileId: Int): T? = synchronized(lock) { waiting[profileId]?.value }

    fun save(profileId: Int, value: T) {
        val before = wipes
        val starts = synchronized(lock) {
            if (before != wipes) return // the storage was emptied while this one waited for the lock
            waiting[profileId] = Save(++last, value)
            working.add(profileId)
        }
        if (starts) scope.launch {
            while (true) store(profileId, next(profileId) ?: break)
        }
    }

    private fun next(profileId: Int): Save<T>? = synchronized(lock) {
        waiting[profileId].also { if (it == null) working.remove(profileId) }
    }

    /** Writes what still waits before it returns, for an app that may be ended at any moment from now on. */
    fun flush() = synchronized(lock) { waiting.toMap() }.forEach { (profileId, save) -> store(profileId, save) }

    /** Drops what waits and runs [wipe], during which nothing is written, so that nothing reaches the next account. */
    fun forget(wipe: () -> Unit = {}) = synchronized(lock) {
        wipes++
        try {
            wipe()
        } finally {
            wipes++
            waiting.clear()
            forgotten = last
        }
    }

    private fun store(profileId: Int, save: Save<T>) {
        val text = encode(save.value)
        synchronized(lock) {
            if (save.number > forgotten && save.number > (written[profileId] ?: 0L)) {
                write(profileId, text)
                written[profileId] = save.number
            }
            if (waiting[profileId] === save) waiting.remove(profileId)
        }
    }
}

/** Writes what is still being saved in the background. To be called when the app leaves the screen or ends. */
internal fun flushBackgroundSaves() {
    WatchProgressRepository.flushSaves()
    WatchedRepository.flushSaves()
    LibraryRepository.flushSaves()
}
