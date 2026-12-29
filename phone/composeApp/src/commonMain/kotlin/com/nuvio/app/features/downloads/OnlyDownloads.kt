package com.nuvio.app.features.downloads

import kotlin.concurrent.Volatile

/**
 * On while the downloads were opened without knowing whose device this is, see [com.nuvio.app.AppGate].
 * What isn't downloaded can't be played then, as nobody was asked for a PIN.
 */
internal object OnlyDownloads {
    @Volatile
    var active: Boolean = false
}
