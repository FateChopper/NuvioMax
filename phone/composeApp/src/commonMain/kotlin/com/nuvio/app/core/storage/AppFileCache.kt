package com.nuvio.app.core.storage

/** Small text files the system may clear at any time. Signing out clears them all. */
internal expect object AppFileCache {
    fun read(path: String): String?
    fun write(path: String, payload: String)
    fun delete(path: String)
}
