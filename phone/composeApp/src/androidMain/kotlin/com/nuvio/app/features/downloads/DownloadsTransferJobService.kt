package com.nuvio.app.features.downloads

import android.app.job.JobParameters
import android.app.job.JobService
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@RequiresApi(34)
class DownloadsTransferJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val runs = mutableMapOf<Int, Run>()

    /** One job, and the download it is on: its own first, then the ones that came up while it ran. */
    private class Run(var transfer: AndroidDownloadTransfer) {
        var job: Job? = null
    }

    override fun onStartJob(params: JobParameters): Boolean {
        val scheduler = DownloadsPlatformDownloader.scheduler(this)
        val fileName = params.extras.getString(AndroidDownloadScheduler.FILE_NAME) ?: return false
        val generation = params.extras.getString(AndroidDownloadScheduler.GENERATION) ?: return false
        DownloadsLiveStatusPlatform.initialize(this)
        // A job that comes back may have finished its own download, and been on another one.
        val transfer = scheduler.store.get(fileName)?.takeIf { it.generation == generation && scheduler.isActive(it) }
            ?: scheduler.takeWaiting()
        if (transfer == null) {
            scheduler.jobClosed(params.jobId)
            return false
        }
        runs.remove(params.jobId)?.job?.cancel()
        val run = Run(transfer)
        runs[params.jobId] = run
        scheduler.jobOpened(params.jobId, transfer)
        start(params, run)
        return true
    }

    override fun onNetworkChanged(params: JobParameters) {
        val run = runs[params.jobId] ?: return
        if (run.job?.isActive == true) start(params, run)
    }

    private fun start(params: JobParameters, run: Run) {
        val scheduler = DownloadsPlatformDownloader.scheduler(this)
        run.job?.cancel()
        show(params, run.transfer)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            var retry = false
            while (true) {
                val transfer = run.transfer
                if (scheduler.isActive(transfer)) {
                    retry = scheduler.carry(params.jobId, transfer, params.network) { updated ->
                        updated.item.totalBytes?.let { updateEstimatedNetworkBytes(params, it, 0L) }
                        updateTransferredNetworkBytes(params, updated.item.downloadedBytes, 0L)
                        DownloadsLiveStatusPlatform.notifyTransfer(updated.item)
                    }
                    // Android tries this job again, but knows nothing of a download it carried on.
                    if (retry && transfer.jobId == params.jobId) break
                    if (retry) {
                        delay(RETRY_WAIT_MS)
                        continue
                    }
                }
                scheduler.notifyCurrent(transfer.item.fileName)
                val next = scheduler.nextForJob() ?: break
                // The job's notification moves to the next download, so the finished one can say so.
                show(params, next)
                scheduler.notifyCurrent(transfer.item.fileName)
                run.transfer = next
            }
            if (run.job === currentCoroutineContext()[Job]) {
                jobFinished(params, retry)
                close(params.jobId, returns = retry)
                scheduler.notifyCurrent(run.transfer.item.fileName)
            }
        }
        run.job = job
        job.start()
    }

    private fun show(params: JobParameters, transfer: AndroidDownloadTransfer) {
        setNotification(params, DownloadsLiveStatusPlatform.notificationId(transfer.item.id),
            DownloadsLiveStatusPlatform.buildNotification(this, transfer.item), JOB_END_NOTIFICATION_POLICY_REMOVE)
    }

    private fun close(jobId: Int, returns: Boolean = false) {
        val run = runs.remove(jobId) ?: return
        run.job?.cancel()
        DownloadsPlatformDownloader.scheduler(this).jobClosed(jobId, returns)
    }

    override fun onStopJob(params: JobParameters): Boolean {
        val scheduler = DownloadsPlatformDownloader.scheduler(this)
        val transfer = runs[params.jobId]?.transfer
        val returns = transfer != null && params.stopReason != JobParameters.STOP_REASON_USER && scheduler.isActive(transfer)
        // A download this job carried on has no job of its own: whichever runs next takes it.
        if (transfer != null && returns && transfer.jobId != params.jobId) scheduler.giveBack(transfer)
        close(params.jobId, returns)
        if (transfer != null && !returns) scheduler.pause(transfer.item.fileName)
        return returns
    }

    override fun onDestroy() {
        runs.keys.toList().forEach { close(it) }
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val RETRY_WAIT_MS = 10_000L
    }
}
