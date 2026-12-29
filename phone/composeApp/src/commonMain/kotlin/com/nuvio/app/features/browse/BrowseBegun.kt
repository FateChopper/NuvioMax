package com.nuvio.app.features.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.search.titleKey
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.watchprogress.toContinueWatchingItem

/** Where each title that was begun goes on. It changes with every saved position, so ask in the card: then only the card is drawn again. */
@Stable
internal class BegunTitles(private val byTitle: State<Map<String, ContinueWatchingItem>>) {
    operator fun get(item: MetaPreview): ContinueWatchingItem? = byTitle.value[item.titleKey()]
}

@Composable
internal fun rememberBegunTitles(): BegunTitles {
    val progress = remember {
        WatchProgressRepository.ensureLoaded()
        WatchProgressRepository.uiState
    }.collectAsStateWithLifecycle()
    return remember(progress) {
        BegunTitles(derivedStateOf { progress.value.continueWatchingEntries.associate { titleKey(it.parentMetaType, it.parentMetaId) to it.toContinueWatchingItem() } })
    }
}
