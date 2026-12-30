package com.nuvio.app.core.poster

internal expect object CustomPosterUrlStorage {
    fun loadPattern(): String?
    /** Null for someone who never chose: they get the app's own. Empty is kept, as "none". */
    fun savePattern(pattern: String?)
    fun loadEnabledScreens(): Set<String>?
    fun saveEnabledScreens(keys: Set<String>?)
}
