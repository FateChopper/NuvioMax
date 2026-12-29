package com.nuvio.app.core.ui

import android.os.Process
import com.nuvio.app.core.storage.flushBackgroundSaves
import com.nuvio.app.features.library.LibraryStorage
import com.nuvio.app.features.watched.WatchedStorage
import com.nuvio.app.features.watchprogress.WatchProgressStorage
import kotlin.system.exitProcess

actual fun platformExitApp() {
    // Nothing goes on after this, so what is being saved has to reach the disk first.
    flushBackgroundSaves()
    WatchProgressStorage.finish()
    WatchedStorage.finish()
    LibraryStorage.finish()
    Process.killProcess(Process.myPid())
    exitProcess(0)
}
