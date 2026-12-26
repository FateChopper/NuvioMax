package com.nuvio.app.core.storage

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal actual fun rememberTextFileSaver(text: () -> String, onResult: (saved: Boolean) -> Unit): ((fileName: String) -> Unit)? {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val latestText = rememberUpdatedState(text)
    val latestResult = rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    // "wt" also shortens a longer file that is being replaced.
                    checkNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(latestText.value().encodeToByteArray()) }
                }.isSuccess
            }
            latestResult.value(saved)
        }
    }
    return { launcher.launch(it) }
}

@Composable
internal actual fun rememberTextFileOpener(maxBytes: Int, onText: (String?) -> Unit): (() -> Unit)? {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val latest = rememberUpdatedState(onText)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    checkNotNull(resolver.openInputStream(uri)).use { input ->
                        val bytes = ByteArray(maxBytes + 1)
                        var size = 0
                        while (size < bytes.size) {
                            val count = input.read(bytes, size, bytes.size - size)
                            if (count < 0) break
                            size += count
                        }
                        require(size <= maxBytes)
                        bytes.decodeToString(0, size)
                    }
                }.getOrNull()
            }
            latest.value(text)
        }
    }
    // Some file apps report .json as plain text or as an unknown type, so every file is offered.
    return { launcher.launch(arrayOf("*/*")) }
}
