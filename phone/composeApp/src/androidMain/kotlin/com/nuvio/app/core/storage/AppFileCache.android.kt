package com.nuvio.app.core.storage

import android.content.Context
import java.io.File

internal actual object AppFileCache {
    private const val DirectoryName = "nuvio_file_cache"

    @Volatile
    private var root: File? = null

    fun initialize(context: Context) {
        root = context.cacheDir.resolve(DirectoryName)
    }

    actual fun read(path: String): String? =
        root?.resolve(path)?.takeIf(File::isFile)?.let { file -> runCatching { file.readText() }.getOrNull() }

    /** Writes beside the old file and swaps it in, so a stop half way never leaves a broken file. */
    actual fun write(path: String, payload: String) {
        val target = root?.resolve(path) ?: return
        val directory = target.parentFile ?: return
        runCatching {
            directory.mkdirs()
            val temporary = directory.resolve(".${target.name}.tmp")
            temporary.writeText(payload)
            if (!temporary.renameTo(target)) temporary.delete()
        }
    }

    actual fun delete(path: String) {
        root?.resolve(path)?.deleteRecursively()
    }

    fun wipe() {
        root?.deleteRecursively()
    }
}
