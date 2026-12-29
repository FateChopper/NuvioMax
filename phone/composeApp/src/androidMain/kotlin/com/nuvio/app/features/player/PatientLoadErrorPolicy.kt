package com.nuvio.app.features.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * Gives a line that was lost in the middle of a video the time to come back. The player's own policy gives up after three
 * more tries, a few seconds after what was loaded is used up. What the server refuses, and a video that never [began],
 * still fail as fast as before, because then another stream is the better way.
 *
 * The TV app has this file too. Its tests are in the phone app.
 */
@OptIn(UnstableApi::class)
internal class PatientLoadErrorPolicy(private val began: () -> Boolean) : DefaultLoadErrorHandlingPolicy() {
    @Volatile
    private var refused = false

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val error = loadErrorInfo.exception
        refused = error !is HttpDataSource.HttpDataSourceException ||
            error is HttpDataSource.InvalidResponseCodeException && error.responseCode < 500
        return super.getRetryDelayMsFor(loadErrorInfo)
    }

    override fun getMinimumLoadableRetryCount(dataType: Int): Int {
        val usual = super.getMinimumLoadableRetryCount(dataType)
        return if (refused || !began()) usual else maxOf(usual, PATIENT)
    }

    private companion object {
        /** The pauses between them grow to five seconds, so this is most of a minute. */
        const val PATIENT = 14
    }
}
