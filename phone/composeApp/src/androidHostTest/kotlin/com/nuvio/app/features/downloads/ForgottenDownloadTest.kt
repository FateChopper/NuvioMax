package com.nuvio.app.features.downloads

import android.app.Application
import android.os.Looper
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** Up to Android 13 WorkManager carries downloads, and it can lose its list. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class ForgottenDownloadTest {
    private val context = RuntimeEnvironment.getApplication()

    @Before
    fun workManager() {
        DownloadsStorage.initialize(context)
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
    }

    @Test
    fun `a download that WorkManager still has goes on`() {
        val scheduler = AndroidDownloadScheduler(context)
        val item = item()
        scheduler.enqueue(item) // It waits for a connection, which the test never gives.

        assertEquals(DownloadStatus.Downloading, scheduler.restore(item).status)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(DownloadStatus.Downloading, scheduler.store.get(item.fileName)?.item?.status)
    }

    @Test
    fun `a download that WorkManager has forgotten waits for the person`() {
        val scheduler = AndroidDownloadScheduler(context)
        val item = item()
        scheduler.enqueue(item)
        WorkManager.getInstance(context).run {
            cancelAllWork().result.get()
            pruneWork().result.get()
        }

        scheduler.restore(item)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(DownloadStatus.Paused, scheduler.store.get(item.fileName)?.item?.status)
    }

    private fun item() = UUID.randomUUID().toString().let { downloadItem(id = it).copy(fileName = "$it.mkv", status = DownloadStatus.Downloading) }
}
