package dev.motty.push

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.motty.R
import dev.motty.data.Host

/**
 * Agent notifications: one per host and tmux session, opening `motty://connect?host=&tmux=`.
 * A wake first shows a placeholder per host, which the fetched events then replace.
 */
object AgentNotifier {
    const val CHANNEL_ID = "agent-events"
    private const val NOTIFICATION_ID = 100

    fun createChannel(context: Context) {
        NotificationManagerCompat.from(context).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName("Agent notifications")
                .setDescription("A coding agent finished or needs your input")
                .build(),
        )
    }

    /** The deep link MainActivity opens: the host, and the tmux session if there is one. */
    fun deepLink(hostId: String, tmuxSession: String?): Uri = Uri.Builder()
        .scheme("motty")
        .authority("connect")
        .appendQueryParameter("host", hostId)
        .apply { if (!tmuxSession.isNullOrEmpty()) appendQueryParameter("tmux", tmuxSession) }
        .build()

    fun placeholderTag(host: Host) = host.id

    fun sessionTag(host: Host, tmuxSession: String) = "${host.id}/$tmuxSession"

    /**
     * Shown on a wake until the events are fetched; [detail] says why there is nothing more
     * specific. Only a [final] placeholder alerts, so a fetched event does not ring twice.
     */
    fun showPlaceholder(context: Context, host: Host, detail: String, final: Boolean) {
        notify(
            context,
            placeholderTag(host),
            builder(context, deepLink(host.id, null), placeholderTag(host))
                .setContentTitle("Agent update on ${host.label}")
                .setContentText(detail)
                .setSilent(!final),
        )
    }

    fun cancelPlaceholder(context: Context, host: Host) {
        NotificationManagerCompat.from(context).cancel(placeholderTag(host), NOTIFICATION_ID)
    }

    /** Shows the newest event of each tmux session and drops the placeholder. */
    fun showEvents(context: Context, host: Host, events: List<AgentEvent>) {
        events.groupBy { it.tmuxSession }.forEach { (session, sessionEvents) ->
            val event = sessionEvents.last()
            val tag = if (session.isEmpty()) placeholderTag(host) else sessionTag(host, session)
            val where = listOf(event.project, session.takeIf { it.isNotEmpty() }?.let { "tmux $it" })
                .filter { !it.isNullOrEmpty() }
                .joinToString(" · ")
            notify(
                context,
                tag,
                builder(context, deepLink(host.id, session), tag)
                    .setContentTitle(title(event))
                    .setContentText(event.message.ifEmpty { where })
                    .setSubText(listOf(host.label, where).filter { it.isNotEmpty() }.joinToString(" · "))
                    .setStyle(NotificationCompat.BigTextStyle().bigText(event.message.ifEmpty { where })),
            )
        }
        if (events.none { it.tmuxSession.isEmpty() }) cancelPlaceholder(context, host)
    }

    fun title(event: AgentEvent): String {
        val agent = when (event.agent) {
            "claude" -> "Claude Code"
            "codex" -> "Codex"
            "opencode" -> "OpenCode"
            "motty-host" -> "motty-host"
            else -> event.agent
        }
        return when (event.category) {
            "task_complete" -> "$agent finished"
            "approval_required" -> "$agent needs approval"
            "input_required" -> "$agent needs your input"
            "test" -> "Test from motty-host"
            else -> "$agent: ${event.category}"
        }
    }

    private fun builder(context: Context, link: Uri, tag: String): NotificationCompat.Builder {
        val intent = Intent(Intent.ACTION_VIEW, link).setPackage(context.packageName)
        val pending = PendingIntent.getActivity(
            context,
            tag.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_agent)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pending)
            .setAutoCancel(true)
    }

    private fun notify(context: Context, tag: String, builder: NotificationCompat.Builder) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        createChannel(context)
        NotificationManagerCompat.from(context).notify(tag, NOTIFICATION_ID, builder.build())
    }
}
