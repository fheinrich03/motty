package dev.motty.push

import android.content.Context
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.motty.R
import dev.motty.features.chat.ChatWakes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Runs [PushWake] for one host as expedited work, so the SSH fetch finishes even when the wake
 * signal arrives while motty is in the background.
 */
class WakeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val hostId = inputData.getString(KEY_HOST) ?: return Result.failure()
        if (!inputData.getBoolean(KEY_REPAIR, false)) ChatWakes.signal(hostId)
        withContext(Dispatchers.IO) {
            val wake = PushWake.create(applicationContext)
            if (inputData.getBoolean(KEY_REPAIR, false)) wake.repair(hostId) else wake.handle(hostId)
        }
        return Result.success()
    }

    // Before Android 12 expedited work runs as a foreground service and needs a notification.
    override suspend fun getForegroundInfo(): ForegroundInfo {
        NotificationManagerCompat.from(applicationContext).createNotificationChannel(
            NotificationChannelCompat.Builder(SYNC_CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_MIN)
                .setName("Checking agents")
                .build(),
        )
        val notification = NotificationCompat.Builder(applicationContext, SYNC_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_agent)
            .setContentTitle("Checking agent updates")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
        return ForegroundInfo(SYNC_NOTIFICATION_ID, notification)
    }

    companion object {
        private const val KEY_HOST = "host"
        private const val KEY_REPAIR = "repair"
        private const val SYNC_CHANNEL_ID = "agent-sync"
        private const val SYNC_NOTIFICATION_ID = 101

        fun workName(hostId: String, repair: Boolean) = (if (repair) "repair-" else "wake-") + hostId

        /** Fetches the host's new events, or with [repair] sends it the host's new endpoint. */
        fun enqueue(context: Context, hostId: String, repair: Boolean = false) {
            val request = OneTimeWorkRequestBuilder<WakeWorker>()
                .setInputData(workDataOf(KEY_HOST to hostId, KEY_REPAIR to repair))
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            // A wake during a fetch starts it over; the new fetch reads everything after the last
            // shown event, so nothing is lost.
            WorkManager.getInstance(context).enqueueUniqueWork(workName(hostId, repair), ExistingWorkPolicy.REPLACE, request)
        }
    }
}
