package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.app.features.streams.PlaybackThroughputSampler
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicLong

// Learns how fast the connection is from what a player reads anyway, so nothing extra is downloaded.
// Ported from Nuvio Reshaped (GPL-3.0).

private const val TICK_MS = 250L

internal class NetworkActivity(val bytesPerSecond: Long, val isFetching: Boolean)

/** Counts what every source this factory creates receives over the network. Local files do not count. */
@androidx.annotation.OptIn(UnstableApi::class)
internal fun DataSource.Factory.countingNetworkBytes(counter: AtomicLong): DataSource.Factory {
    val listener = object : TransferListener {
        override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
            if (isNetwork) counter.addAndGet(bytesTransferred.toLong())
        }
    }
    return DataSource.Factory { createDataSource().apply { addTransferListener(listener) } }
}

/** Live streams arrive at their own bitrate and say nothing about the connection, so they are left out. */
@Composable
internal fun MeasureConnectionSpeed(player: ExoPlayer, sourceUrl: String, live: Boolean, bytes: AtomicLong) {
    LaunchedEffect(player, sourceUrl, live) {
        if (live) return@LaunchedEffect
        sample(sourceUrl) { sampler ->
            val received = bytes.getAndSet(0L)
            LoadingSpeed.onBytes(received, TICK_MS)
            sampler.onBytesTick(
                bytes = received,
                isFetching = player.isLoading && player.duration != C.TIME_UNSET && !player.isCurrentMediaItemLive,
            )
        }
    }
}

/** For mpv, which reports a rate. [read] runs on [view] and returns null once it is released. */
@Composable
internal fun <V : Any> MeasureConnectionSpeed(view: V?, sourceUrl: String, read: suspend V.() -> NetworkActivity?) {
    LaunchedEffect(view, sourceUrl) {
        val player = view ?: return@LaunchedEffect
        sample(sourceUrl) { sampler -> 
            player.read()?.let {
                LoadingSpeed.onBytes(it.bytesPerSecond * TICK_MS / 1_000L, TICK_MS)
                sampler.onRateTick(it.bytesPerSecond, it.isFetching)
            }
        }
    }
}

private suspend fun sample(sourceUrl: String, tick: suspend (PlaybackThroughputSampler) -> Unit) {
    val sampler = PlaybackThroughputSampler(sourceUrl)
    LoadingSpeed.reset()
    try {
        while (!sampler.isFinished) {
            tick(sampler)
            delay(TICK_MS)
        }
    } finally {
        sampler.finish()
    }
}
