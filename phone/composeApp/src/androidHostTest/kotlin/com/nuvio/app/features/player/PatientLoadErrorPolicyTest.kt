package com.nuvio.app.features.player

import android.app.Application
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.HttpDataSourceException
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PatientLoadErrorPolicyTest {
    private val spec = DataSpec(Uri.parse("http://films/1"))
    private val lost = HttpDataSourceException(IOException(), spec, 2000, HttpDataSourceException.TYPE_READ)

    private fun answer(code: Int) = InvalidResponseCodeException(code, null, null, emptyMap(), spec, ByteArray(0))

    private fun tries(began: Boolean, error: IOException): Int {
        val policy = PatientLoadErrorPolicy { began }
        policy.getRetryDelayMsFor(LoadErrorInfo(LoadEventInfo(1, spec, 0), MediaLoadData(C.DATA_TYPE_MEDIA), error, 1))
        return policy.getMinimumLoadableRetryCount(C.DATA_TYPE_MEDIA)
    }

    @Test
    fun waitsForALineThatWasLostInTheMiddleOfAVideo() {
        assertEquals(listOf(14, 14), listOf(lost, answer(503)).map { tries(began = true, it) })
    }

    @Test
    fun failsAsFastAsBeforeOtherwise() {
        assertEquals(listOf(3, 3, 3), listOf(tries(began = false, lost), tries(began = true, answer(404)), tries(began = true, IOException())))
    }
}
