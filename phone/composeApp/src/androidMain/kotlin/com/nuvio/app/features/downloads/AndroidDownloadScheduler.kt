package com.nuvio.app.features.downloads

import android.app.ActivityManager
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.net.Network
import android.os.Build
import android.os.PersistableBundle
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool

internal class AndroidDownloadScheduler(
    val context: Context,
    /** Starts a job, or says that Android refused it. Null is the phone's own. */
    private val schedule: ((JobInfo) -> Boolean)? = null,
) {
    /** The running downloads that fit, by generation. */
    private val foundRoom: MutableSet<String> = ConcurrentHashMap.newKeySet()
    val store = AndroidDownloadStore(File(context.filesDir, "download-transfers"))
    val directory = File(context.filesDir, "downloads")
    private val locks = ConcurrentHashMap<String, Mutex>()
    // Android starts no new download job for an app nobody is looking at. One that comes up then, such as
    // the next episode of a season, is carried on by a job that is already running.
    private val waiting = MutableStateFlow<List<AndroidDownloadTransfer>>(emptyList())
    private val carried = ConcurrentHashMap.newKeySet<String>()
    /** The running jobs, with the download each is on. */
    private val hosting = ConcurrentHashMap<Int, String>()
    /** Jobs Android stopped for now, for example without a connection, and starts again. */
    private val returning = ConcurrentHashMap.newKeySet<Int>()
    private val running = ConcurrentHashMap<String, Job>()
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun enqueue(item: DownloadItem): AndroidDownloadTransfer {
        val previous = store.get(item.fileName)
        val transfer = store.begin(item)
        val existing = previous?.generation == transfer.generation
        if (existing && Build.VERSION.SDK_INT >= 34) return transfer
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                val scheduled = runCatching {
                    val job = buildJob(transfer)
                    schedule?.invoke(job) ?: (jobScheduler().schedule(job) == JobScheduler.RESULT_SUCCESS)
                }.getOrDefault(false)
                if (!scheduled) {
                    check(hosting.isNotEmpty() || returning.isNotEmpty()) { "Android could not start the download. Open the app and try again." }
                    carried += transfer.generation
                    waiting.update { it + transfer }
                }
            } else {
                val work = OneTimeWorkRequestBuilder<DownloadsTransferWorker>()
                    .setInputData(workDataOf(FILE_NAME to item.fileName, GENERATION to transfer.generation))
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build()
                val operation = WorkManager.getInstance(context).enqueueUniqueWork(
                    workName(transfer), if (existing) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE, work,
                )
                operation.result.addListener({
                    try {
                        operation.result.get()
                    } catch (error: Exception) {
                        fail(transfer, error)
                        notifyCurrent(item.fileName)
                    }
                }, ContextCompat.getMainExecutor(context))
            }
        } catch (error: Exception) {
            fail(transfer, error)
        }
        return store.get(item.fileName) ?: transfer
    }

    /** Android 14 starts a download job only for an app on the screen; a running job can carry on more. */
    fun canStart(): Boolean {
        if (Build.VERSION.SDK_INT < 34 || hosting.isNotEmpty()) return true
        val process = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        return process.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    fun jobOpened(jobId: Int, transfer: AndroidDownloadTransfer) {
        hosting[jobId] = transfer.generation
        returning -= jobId
    }

    /** [returns] when Android starts the job again later. */
    fun jobClosed(jobId: Int, returns: Boolean = false) {
        if (returns) returning += jobId else returning -= jobId
        hosting -= jobId
        // Nothing is left to carry these on, so they wait for the person instead of standing still.
        if (hosting.isEmpty() && returning.isEmpty()) waiting.getAndUpdate { emptyList() }.forEach { pause(it.item.fileName) }
    }

    /** A job stopped while it carried on [transfer]: the next one that runs takes it. */
    fun giveBack(transfer: AndroidDownloadTransfer) = waiting.update { listOf(transfer) + it }

    /** The next download that waits for a job, without waiting for one. */
    fun takeWaiting(): AndroidDownloadTransfer? {
        while (true) {
            val next = waiting.value.firstOrNull() ?: return null
            var taken = false
            waiting.update { transfers ->
                taken = next in transfers
                transfers - next
            }
            if (taken && isActive(next)) return next
        }
    }

    /** [execute] for the job [jobId], which goes on when this one download is paused or removed. */
    suspend fun carry(
        jobId: Int,
        transfer: AndroidDownloadTransfer,
        network: Network?,
        onProgress: (AndroidDownloadTransfer) -> Unit,
    ): Boolean = supervisorScope {
        hosting[jobId] = transfer.generation
        val work = async { execute(transfer, network, onProgress) }
        running[transfer.generation] = work
        try {
            work.await()
        } catch (cancelled: CancellationException) {
            currentCoroutineContext().ensureActive()
            false
        } finally {
            running.remove(transfer.generation, work)
        }
    }

    /** The next download for a job that finished its own, while the queue still has something to look for. */
    suspend fun nextForJob(): AndroidDownloadTransfer? {
        while (true) {
            takeWaiting()?.let { return it }
            val more = withTimeoutOrNull(NEXT_WAIT_MS) {
                combine(waiting, DownloadQueue.state) { transfers, queue -> transfers.isNotEmpty() to queue.hasWork }
                    .first { (here, more) -> here || !more }.first
            }
            if (more != true) return null
        }
    }

    @RequiresApi(34)
    internal fun buildJob(transfer: AndroidDownloadTransfer): JobInfo =
        JobInfo.Builder(transfer.jobId, ComponentName(context, DownloadsTransferJobService::class.java))
            .setUserInitiated(true)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            .setEstimatedNetworkBytes(transfer.item.totalBytes ?: JobInfo.NETWORK_BYTES_UNKNOWN.toLong(), 0L)
            .setBackoffCriteria(30_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
            .setExtras(PersistableBundle().apply {
                putString(FILE_NAME, transfer.item.fileName)
                putString(GENERATION, transfer.generation)
            })
            .build()

    @RequiresApi(34)
    private fun jobScheduler(): JobScheduler =
        context.getSystemService(JobScheduler::class.java).forNamespace(JOB_NAMESPACE)

    fun restore(item: DownloadItem): DownloadItem {
        var transfer = store.get(item.fileName)?.takeIf { it.item.id == item.id }
            ?: return if (item.status == DownloadStatus.Downloading) {
                item.copy(status = DownloadStatus.Paused, errorMessage = null)
            } else item
        if (transfer.item.status != DownloadStatus.Downloading) return transfer.item
        if (Build.VERSION.SDK_INT < 34) pauseIfForgotten(transfer)
        else if (transfer.generation !in carried && jobScheduler().getPendingJob(transfer.jobId) == null) {
            pause(item.fileName)
            transfer = store.get(item.fileName) ?: transfer
        }
        return transfer.item
    }

    /** WorkManager begins with an empty list when its own was damaged, on a full phone for example. Its answer comes later. */
    private fun pauseIfForgotten(transfer: AndroidDownloadTransfer) {
        val known = runCatching { WorkManager.getInstance(context).getWorkInfosForUniqueWork(workName(transfer)) }.getOrNull() ?: return
        known.addListener({
            val forgotten = runCatching { known.get().all { it.state.isFinished } }.getOrDefault(false)
            if (forgotten && isActive(transfer)) pause(transfer.item.fileName)
        }, ContextCompat.getMainExecutor(context))
    }

    fun pause(fileName: String) {
        val transfer = store.get(fileName) ?: return
        if (transfer.item.status != DownloadStatus.Downloading) return
        val paused = store.update(fileName, transfer.generation) {
            it.copy(item = it.item.copy(status = DownloadStatus.Paused, errorMessage = null))
        }
        cancelScheduled(transfer)
        paused?.let { DownloadsLiveStatusPlatform.notifyTransfer(it.item) }
    }

    fun remove(fileName: String) {
        val transfer = store.get(fileName)
        store.remove(fileName)
        transfer?.let(::cancelScheduled)
        transfer?.let { DownloadsLiveStatusPlatform.removeNotification(it.item.id) }
        cleanupScope.launch {
            lock(fileName).withLock {
                if (store.get(fileName) == null) {
                    File(directory, "$fileName.part").delete()
                    DownloadSubtitleStorage(File(directory, fileName).toURI().toString()).remove()
                }
            }
        }
    }

    private fun cancelScheduled(transfer: AndroidDownloadTransfer) {
        if (Build.VERSION.SDK_INT >= 34) {
            waiting.update { transfers -> transfers.filterNot { it.generation == transfer.generation } }
            carried -= transfer.generation
            running[transfer.generation]?.cancel()
            // A job that runs ends by itself once it has nothing left, and may be on another download.
            if (!hosting.containsKey(transfer.jobId) && transfer.jobId !in returning) jobScheduler().cancel(transfer.jobId)
        } else WorkManager.getInstance(context).cancelUniqueWork(workName(transfer))
    }

    suspend fun execute(
        started: AndroidDownloadTransfer,
        network: Network? = null,
        onProgress: (AndroidDownloadTransfer) -> Unit,
    ): Boolean = lock(started.item.fileName).withLock {
        val fileName = started.item.fileName
        if (!isActive(started)) return@withLock false
        // An earlier try may have counted itself and noted what the server sent.
        val transfer = store.get(fileName) ?: return@withLock false
        val destination = File(directory, fileName)
        val client = if (network != null) {
            downloadHttpClient.newBuilder()
                .socketFactory(network.socketFactory)
                .dns { network.getAllByName(it).toList() }
                .connectionPool(ConnectionPool())
                .build()
        } else downloadHttpClient
        try {
            DownloadSubtitles.prepare(transfer.item, destination.toURI().toString())
            currentCoroutineContext().ensureActive()
            if (!isActive(transfer)) return@withLock false
            var lastProgressAt = 0L
            val onHeaders = { total: Long?, validator: String? ->
                foundRoom += transfer.generation
                updateActive(transfer) { it.copy(validator = validator, item = it.item.copy(totalBytes = total)) }
                Unit
            }
            val onTransferProgress = { bytes: Long, total: Long? ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastProgressAt >= 1_000L || bytes == total) {
                    lastProgressAt = now
                    updateActive(transfer) {
                        it.copy(item = it.item.copy(downloadedBytes = bytes, totalBytes = total))
                    }?.let(onProgress)
                }
            }
            val torrentSource = transfer.item.torrentSource
            val partial = when {
                destination.isFile -> destination
                torrentSource != null -> transferTorrentDownload(
                    context = context,
                    item = transfer.item,
                    source = torrentSource,
                    directory = directory,
                    promised = { promisedToOthers(transfer) },
                    onHeaders = onHeaders,
                    onProgress = onTransferProgress,
                )
                else -> transferAndroidDownload(
                    item = transfer.item,
                    directory = directory,
                    validator = transfer.validator,
                    client = client,
                    promised = { promisedToOthers(transfer) },
                    onHeaders = onHeaders,
                    onProgress = onTransferProgress,
                )
            }
            currentCoroutineContext().ensureActive()
            updateActive(transfer) { current ->
                if (partial != destination && !partial.renameTo(destination)) {
                    throw IOException("Could not finalize the downloaded file")
                }
                val bytes = destination.length()
                current.copy(item = current.item.copy(
                    status = DownloadStatus.Completed,
                    localFileUri = destination.toURI().toString(),
                    downloadedBytes = bytes,
                    totalBytes = bytes,
                    errorMessage = null,
                ))
            }
            false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            if (!isActive(transfer)) return@withLock false
            val retry = shouldRetryAndroidDownload(error, transfer.retryCount)
            if (retry) updateActive(transfer) { it.copy(retryCount = it.retryCount + 1) }
            else fail(transfer, error)
            retry
        } finally {
            foundRoom -= transfer.generation
            if (network != null) withContext(NonCancellable + Dispatchers.IO) { client.connectionPool.evictAll() }
        }
    }

    /** What the other downloads that found their room still have to write. */
    private fun promisedToOthers(transfer: AndroidDownloadTransfer): Long = store.transfers.value.values
        .filter { it.generation in foundRoom && it.generation != transfer.generation }
        .sumOf { ((it.item.totalBytes ?: 0L) - it.item.downloadedBytes).coerceAtLeast(0L) }

    fun isActive(transfer: AndroidDownloadTransfer): Boolean = store.get(transfer.item.fileName)?.let {
        it.generation == transfer.generation && it.item.status == DownloadStatus.Downloading
    } == true

    fun fail(transfer: AndroidDownloadTransfer, error: Exception) {
        updateActive(transfer) {
            it.copy(item = it.item.copy(status = DownloadStatus.Failed, errorMessage = when {
                error is TooLargeException -> TooLarge
                error.meansNoRoom() -> NoRoom
                else -> error.message ?: "Download failed"
            }))
        }
    }

    fun notifyCurrent(fileName: String) {
        store.get(fileName)?.let { DownloadsLiveStatusPlatform.notifyTransfer(it.item) }
    }

    private fun updateActive(
        transfer: AndroidDownloadTransfer,
        update: (AndroidDownloadTransfer) -> AndroidDownloadTransfer,
    ): AndroidDownloadTransfer? = store.update(transfer.item.fileName, transfer.generation) {
        if (it.item.status == DownloadStatus.Downloading) {
            update(it).let { changed -> changed.copy(item = changed.item.copy(updatedAtEpochMs = System.currentTimeMillis())) }
        } else it
    }

    private fun lock(fileName: String): Mutex = locks.getOrPut(fileName) { Mutex() }
    private fun workName(transfer: AndroidDownloadTransfer) = "nuvio-download-${transfer.jobId}"

    companion object {
        const val FILE_NAME = "download_file_name"
        const val GENERATION = "download_generation"
        const val JOB_NAMESPACE = "nuvio-downloads"
        private const val NEXT_WAIT_MS = 90_000L
    }
}

internal fun shouldRetryAndroidDownload(error: Exception, retries: Int): Boolean =
    retries < 4 && !error.meansNoRoom() && when (error) {
        is DownloadHttpException -> error.statusCode == 408 || error.statusCode == 429 || error.statusCode in 500..599
        is IOException -> true
        else -> false
    }
