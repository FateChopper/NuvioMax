package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

/**
 * How often the screen asks the player where it is: four times a second while someone can see it move, and once
 * a second while it is paused or plays with the screen off, which lets the processor sleep in between.
 */
internal class SnapshotPace(private val isVisible: () -> Boolean) {
    private val hurries = Channel<Unit>(Channel.CONFLATED)

    /** Waits until it is time to look again. */
    suspend fun pause(moves: Boolean) {
        withTimeoutOrNull(if (moves && isVisible()) QUICK_MS else SLOW_MS) { hurries.receive() }
    }

    /** Ends the wait, because something changed. */
    fun hurry() {
        hurries.trySend(Unit)
    }

    companion object {
        const val QUICK_MS = 250L
        const val SLOW_MS = 1_000L
    }
}

@Composable
internal fun rememberSnapshotPace(): SnapshotPace {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val pace = remember(lifecycle) { SnapshotPace { lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) } }
    DisposableEffect(lifecycle, pace) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START || event == Lifecycle.Event.ON_STOP) pace.hurry()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return pace
}
