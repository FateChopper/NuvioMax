package com.nuvio.app.features.streams

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The stream list as it is shown, and the choices behind it. */
@Stable
internal class SmartStreamsState(
    val settings: SmartStreamSettings,
    /** Null until it has been read. */
    val device: SmartDeviceProfile?,
    private val searchText: MutableState<String>,
    result: State<SmartStreamsResult?>,
) {
    /** Null until the first streams have been read. */
    val result: SmartStreamsResult? by result
    var query: String by searchText
}

/** The title whose streams [StreamList] shows. */
internal val LocalStreamTitleFacts = compositionLocalOf { StreamTitleFacts() }

private const val LoadingDebounceMs = 150L

@Composable
internal fun rememberSmartStreams(uiState: StreamsUiState, debridEnabled: Boolean): SmartStreamsState {
    val settings = SmartStreamSettingsRepository.value.collect()
    val pinned = PinnedStreamSources.value.collect()
    val title = LocalStreamTitleFacts.current
    val searchText = rememberSaveable { mutableStateOf("") }
    // Read again when the device folds, since the cover and the inner screen differ.
    val windowSize = LocalWindowInfo.current.containerSize
    val device by produceState<SmartDeviceProfile?>(null, windowSize) {
        value = withContext(SmartStreamRanking.dispatcher) { currentSmartDeviceProfile() }
    }
    DisposableEffect(Unit) {
        onDispose { SmartStreamSettingsRepository.onStreamsScreenClosed() }
    }
    val result = remember { mutableStateOf<SmartStreamsResult?>(null) }
    LaunchedEffect(uiState, settings, pinned, title, device, debridEnabled, searchText.value) {
        val profile = device ?: return@LaunchedEffect
        if (uiState.isAnyLoading && result.value != null) delay(LoadingDebounceMs)
        result.value = withContext(SmartStreamRanking.dispatcher) {
            SmartStreamRanking.compute(uiState, settings, searchText.value, pinned, title, profile, debridEnabled)
        }
    }
    return remember(settings, device) { SmartStreamsState(settings, device, searchText, result) }
}

internal fun updateSmartFilters(transform: (SmartStreamFilters) -> SmartStreamFilters) {
    SmartStreamSettingsRepository.update { it.copy(filters = transform(it.filters)) }
}
