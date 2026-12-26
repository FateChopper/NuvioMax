package com.nuvio.app.core.storage

import androidx.compose.runtime.Composable

/** Not offered on iOS yet: the backup rows are hidden. */
@Composable
internal actual fun rememberTextFileSaver(text: () -> String, onResult: (saved: Boolean) -> Unit): ((fileName: String) -> Unit)? = null

@Composable
internal actual fun rememberTextFileOpener(maxBytes: Int, onText: (String?) -> Unit): (() -> Unit)? = null
