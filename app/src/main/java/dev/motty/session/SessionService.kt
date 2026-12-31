package dev.motty.session

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.compose.runtime.snapshotFlow
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.motty.MainActivity
import dev.motty.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps the process, and with it the live session in [SessionController], running while the app
 * is in the background. Type `specialUse`: an interactive remote shell fits none of the specific
 * types, and `dataSync` would be stopped after 6 hours a day on Android 15+.
 */
class SessionService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var updates: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val controller = SessionController.get(this)
        if (intent?.action == ACTION_DISCONNECT) {
            controller.disconnect()
            stopSelf()
            return START_NOT_STICKY
        }
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName("Live sessions")
                .setDescription("Shown while a terminal session stays connected in the background")
                .build(),
        )
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(controller), FOREGROUND_TYPE)
            running = true
        } catch (_: IllegalStateException) {
            // Not allowed from the background (Android 12+); the session lives while the app is open.
            stopSelf()
            return START_NOT_STICKY
        }
        if (updates == null) {
            updates = scope.launch {
                snapshotFlow { Triple(controller.host, controller.target, controller.state) }
                    .collect { update(notification(controller)) }
            }
        }
        return START_NOT_STICKY
    }

    private fun update(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification)
    }

    private fun notification(controller: SessionController): Notification {
        val host = controller.host
        val target = host?.let { "${it.username}@${it.hostname}" + (controller.target?.let { " · ${it.multiplexer} ${it.name}" } ?: "") }
        val title = when (controller.state) {
            LinkState.CONNECTED -> "Connected"
            LinkState.CONNECTING -> "Connecting"
            LinkState.RECONNECTING -> "Reconnecting"
            LinkState.OFFLINE -> "Offline"
        }
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val disconnect = PendingIntent.getService(
            this, 1,
            Intent(this, SessionService::class.java).setAction(ACTION_DISCONNECT),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_session)
            .setContentTitle(title)
            .setContentText(target)
            .setContentIntent(open)
            .addAction(0, "Disconnect", disconnect)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "live-sessions"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_DISCONNECT = "dev.motty.session.DISCONNECT"
        private val FOREGROUND_TYPE =
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0

        @Volatile
        private var running = false

        /** Starts the service unless it runs; works only while the app is in the foreground. */
        fun start(context: Context) {
            if (running) return
            try {
                ContextCompat.startForegroundService(context, Intent(context, SessionService::class.java))
            } catch (_: IllegalStateException) {
                // Started from the background; the next start from the foreground brings it up.
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, SessionService::class.java))
        }
    }
}
