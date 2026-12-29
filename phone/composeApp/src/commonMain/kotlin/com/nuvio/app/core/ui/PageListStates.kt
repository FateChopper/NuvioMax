package com.nuvio.app.core.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * The state of a page's list, which may go from one list to another when a theme or a fold rebuilds the page.
 *
 * Give it no cache window or prefetch strategy: those keep the rows they made ready in the state, and handing back the
 * rows of a list that is gone closes the app. Without one, each list makes its own rows ready and takes them with it.
 */
@Composable
internal fun rememberShelfState(firstItem: Int = 0): LazyListState = rememberLazyListState(firstItem)

/** The same for a page of posters. */
@Composable
internal fun rememberPosterGridState(firstItem: Int = 0, firstItemOffset: Int = 0): LazyGridState =
    rememberLazyGridState(firstItem, firstItemOffset)

/**
 * Which page is in front in a pager that a theme or a fold may put elsewhere on the page.
 *
 * A pager's state keeps the pages it made ready, so it must not go from one pager to another. This remembers the page,
 * and each pager takes a state of its own from [here].
 */
internal class MovingPages(initialPage: Int, count: () -> Int) {
    internal var count by mutableStateOf(count)
    private var current by mutableStateOf<PagerState?>(null)
    private var settled by mutableIntStateOf(initialPage)

    val pageCount get() = count()
    val currentPage get() = current?.currentPage ?: settled
    val settledPage get() = current?.settledPage ?: settled
    val targetPage get() = current?.targetPage ?: settled
    val currentPageOffsetFraction get() = current?.currentPageOffsetFraction ?: 0f

    /** The state for the pager that calls this. It starts at the page the one before it was at. */
    @Composable
    fun here(): PagerState {
        val pager = remember(this) { PagerState(currentPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0))) { pageCount } }
        SideEffect { current = pager }
        DisposableEffect(pager) {
            onDispose {
                if (current === pager) {
                    settled = pager.currentPage
                    current = null
                }
            }
        }
        return pager
    }

    suspend fun scrollToPage(page: Int) = current?.scrollToPage(page) ?: run { settled = page }

    suspend fun animateScrollToPage(page: Int) = current?.animateScrollToPage(page) ?: run { settled = page }
}

@Composable
internal fun rememberMovingPages(initialPage: Int = 0, pageCount: () -> Int): MovingPages =
    rememberSaveable(saver = Saver(save = { it.currentPage }, restore = { MovingPages(it, pageCount) })) { MovingPages(initialPage, pageCount) }
        .also { it.count = pageCount }
