package com.nuvio.app.core.storage

import androidx.compose.runtime.Composable

/**
 * Asks where to save a text file. [text] is asked for once the place is chosen, off the main thread, so nothing
 * is lost when the screen is rebuilt meanwhile. Null where the platform has no such picker.
 */
@Composable
internal expect fun rememberTextFileSaver(text: () -> String, onResult: (saved: Boolean) -> Unit): ((fileName: String) -> Unit)?

/** Asks for a text file of at most [maxBytes]. [onText] gets null when it can't be read. */
@Composable
internal expect fun rememberTextFileOpener(maxBytes: Int, onText: (String?) -> Unit): (() -> Unit)?
