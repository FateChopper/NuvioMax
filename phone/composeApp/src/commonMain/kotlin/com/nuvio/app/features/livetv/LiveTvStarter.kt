package com.nuvio.app.features.livetv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.nuvio.app.core.ui.NuvioToastController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString

/** Starts a channel, at once or as soon as its provider gives a link. Only the last one picked starts. */
internal class LiveTvStarter(private val scope: CoroutineScope) {
    private var asking: Job? = null

    operator fun invoke(channel: LiveTvChannel, start: (LiveTvChannel) -> Unit) {
        asking?.cancel()
        if (!channel.needsLink) return start(channel)
        asking = scope.launch {
            val ready = try {
                LiveTvRepository.ready(channel)
            } catch (error: LiveTvException) {
                NuvioToastController.show(getString(error.problem.message()))
                return@launch
            }
            start(ready)
        }
    }
}

@Composable
internal fun rememberLiveTvStarter(): LiveTvStarter {
    val scope = rememberCoroutineScope()
    return remember(scope) { LiveTvStarter(scope) }
}
