package com.nuvio.app.features.downloads

import android.app.job.JobInfo
import org.robolectric.RuntimeEnvironment
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34, 36])
class AndroidDownloadLifecycleTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun scheduledDownloadsArePersistedUserInitiatedTransfers() {
        val context = RuntimeEnvironment.getApplication()
        val scheduler = AndroidDownloadScheduler(context)
        val transfer = AndroidDownloadStore(temporary.newFolder()).begin(downloadItem())

        val job = scheduler.buildJob(transfer)

        assertTrue(job.isUserInitiated)
        assertTrue(job.isPersisted)
        assertNotNull(job.requiredNetwork)
        assertEquals(JobInfo.NETWORK_BYTES_UNKNOWN.toLong(), job.estimatedNetworkDownloadBytes)
        assertEquals(transfer.generation, job.extras.getString(AndroidDownloadScheduler.GENERATION))
        assertEquals(transfer.item.fileName, job.extras.getString(AndroidDownloadScheduler.FILE_NAME))
        assertEquals(DownloadsTransferJobService::class.java.name, job.service.className)
        assertEquals(2, job.extras.size())
    }

    @Test
    fun transferStateAndCredentialsSurviveProcessRecreation() {
        val directory = temporary.newFolder()
        val store = AndroidDownloadStore(directory)
        val transfer = store.begin(downloadItem())
        store.update(transfer.item.fileName, transfer.generation) {
            it.copy(validator = "\"v1\"", item = it.item.copy(downloadedBytes = 12L, totalBytes = 100L))
        }

        val restored = assertNotNull(AndroidDownloadStore(directory).get(transfer.item.fileName))

        assertEquals(DownloadStatus.Downloading, restored.item.status)
        assertEquals(12L, restored.item.downloadedBytes)
        assertEquals(transfer.item.sourceHeaders, restored.item.sourceHeaders)
        assertEquals("\"v1\"", restored.validator)
        assertEquals(transfer.generation, restored.generation)
        assertEquals(transfer.jobId, restored.jobId)
    }

    @Test
    fun pauseIsStillObservableWhenTheCheckpointDirectoryBecomesUnwritable() {
        val directory = temporary.newFolder()
        val store = AndroidDownloadStore(directory)
        val transfer = store.begin(downloadItem())
        assertTrue(directory.deleteRecursively())
        assertTrue(directory.createNewFile())
        store.update(transfer.item.fileName, transfer.generation) {
            it.copy(item = it.item.copy(status = DownloadStatus.Paused))
        }
        assertEquals(DownloadStatus.Paused, store.get(transfer.item.fileName)?.item?.status)
    }

    @Test
    fun aRunningJobCarriesOnADownloadAndroidWouldNotStart(): Unit = runBlocking {
        val scheduler = AndroidDownloadScheduler(RuntimeEnvironment.getApplication(), schedule = { false })
        val alone = scheduler.enqueue(downloadItem("https://example.test/1").copy(id = "1", fileName = "one.mkv"))
        assertEquals(DownloadStatus.Failed, alone.item.status)

        scheduler.jobOpened(900, alone)
        val carried = scheduler.enqueue(downloadItem("https://example.test/2").copy(id = "2", fileName = "two.mkv"))
        val left = scheduler.enqueue(downloadItem("https://example.test/3").copy(id = "3", fileName = "three.mkv"))
        assertEquals(DownloadStatus.Downloading, scheduler.restore(carried.item).status)
        assertEquals(carried.generation, scheduler.nextForJob()?.generation)

        // Stopped for want of a connection: the job comes back, so nothing is paused.
        scheduler.giveBack(carried)
        scheduler.jobClosed(900, returns = true)
        assertEquals(DownloadStatus.Downloading, scheduler.store.get(left.item.fileName)?.item?.status)
        assertEquals(carried.generation, scheduler.takeWaiting()?.generation)

        scheduler.jobClosed(900)
        assertEquals(DownloadStatus.Paused, scheduler.store.get(left.item.fileName)?.item?.status)
        assertEquals(null, scheduler.nextForJob())
    }

    @Test
    fun pausingACarriedDownloadStopsItAndNotTheJob(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("x".repeat(100_000)).throttleBody(100, 1, java.util.concurrent.TimeUnit.SECONDS))
            val scheduler = AndroidDownloadScheduler(RuntimeEnvironment.getApplication(), schedule = { true })
            val transfer = scheduler.enqueue(downloadItem(server.url("/slow").toString()).copy(id = "slow", fileName = "slow.mkv"))
            val run = async(Dispatchers.IO) { scheduler.carry(901, transfer, null) { } }
            server.takeRequest()
            scheduler.pause("slow.mkv")
            assertFalse(withTimeout(20_000) { run.await() })
            assertEquals(DownloadStatus.Paused, scheduler.store.get("slow.mkv")?.item?.status)
        }
    }

    @Test
    fun repeatedFailuresOfACarriedDownloadEnd(): Unit = runBlocking {
        MockWebServer().use { server ->
            repeat(6) { server.enqueue(MockResponse().setResponseCode(503)) }
            val scheduler = AndroidDownloadScheduler(RuntimeEnvironment.getApplication(), schedule = { true })
            val transfer = scheduler.enqueue(downloadItem(server.url("/down").toString()).copy(id = "down", fileName = "down.mkv"))
            var tries = 1
            while (scheduler.carry(902, transfer, null) { }) tries++
            assertEquals(5, tries)
            assertEquals(DownloadStatus.Failed, scheduler.store.get("down.mkv")?.item?.status)
        }
    }

    @Test
    fun missingSystemJobIsPausedInsteadOfSilentlyRescheduling() {
        val scheduler = AndroidDownloadScheduler(RuntimeEnvironment.getApplication())
        val transfer = scheduler.store.begin(downloadItem().copy(fileName = "stopped.mkv"))

        assertEquals(DownloadStatus.Paused, scheduler.restore(transfer.item).status)
    }

    @Test
    fun staleWorkerCannotOverwriteAResumedTransfer() {
        val store = AndroidDownloadStore(temporary.newFolder())
        val first = store.begin(downloadItem())
        store.update(first.item.fileName, first.generation) { it.copy(item = it.item.copy(status = DownloadStatus.Paused)) }
        val resumed = store.begin(first.item)

        store.update(first.item.fileName, first.generation) { it.copy(item = it.item.copy(status = DownloadStatus.Failed)) }

        assertNotEquals(first.generation, resumed.generation)
        assertEquals(resumed, store.get(first.item.fileName))
    }

    @Test
    fun backgroundExecutionDoesNotNeedRepositoryOrActivityCallbacks(): Unit = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("complete video"))
            val scheduler = AndroidDownloadScheduler(context)
            val item = downloadItem(server.url("/video").toString(), "background").copy(fileName = "background.mkv")
            val transfer = scheduler.store.begin(item)

            assertFalse(scheduler.execute(transfer) { })

            val recreated = AndroidDownloadScheduler(context)
            val restored = recreated.restore(item)
            assertEquals(DownloadStatus.Completed, restored.status)
            assertEquals("complete video", File(recreated.directory, item.fileName).readText())
            assertEquals(14L, restored.downloadedBytes)
            assertNotNull(restored.localFileUri)
        }
    }

    @Test
    fun pausedTransferIsNotRestartedBySystemRedelivery(): Unit = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val scheduler = AndroidDownloadScheduler(context)
        val transfer = scheduler.store.begin(downloadItem().copy(fileName = "paused.mkv"))
        scheduler.store.update(transfer.item.fileName, transfer.generation) {
            it.copy(item = it.item.copy(status = DownloadStatus.Paused))
        }

        assertFalse(scheduler.execute(transfer) { error("Paused download must not transfer data") })
        assertEquals(DownloadStatus.Paused, scheduler.restore(transfer.item).status)
    }

    @Test
    fun completedRenameIsRecoveredAfterProcessDeathBeforeStateCommit(): Unit = runBlocking {
        val scheduler = AndroidDownloadScheduler(RuntimeEnvironment.getApplication())
        val transfer = scheduler.store.begin(downloadItem().copy(fileName = "finalized.mkv"))
        scheduler.directory.mkdirs()
        File(scheduler.directory, transfer.item.fileName).writeText("final data")

        assertFalse(scheduler.execute(transfer) { })

        assertEquals(DownloadStatus.Completed, scheduler.store.get(transfer.item.fileName)?.item?.status)
        assertEquals(10L, scheduler.store.get(transfer.item.fileName)?.item?.downloadedBytes)
    }
}
