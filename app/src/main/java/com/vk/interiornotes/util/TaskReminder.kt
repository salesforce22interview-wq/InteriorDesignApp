package com.vk.interiornotes.util

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.vk.interiornotes.MainActivity
import com.vk.interiornotes.R
import com.vk.interiornotes.data.ProjectTask
import kotlinx.coroutines.launch

/** Schedules and cancels local notifications for project task deadlines. */
object TaskReminder {
    private const val CHANNEL_ID = "inteqo_task_reminders"
    private const val EXTRA_PROJECT = "project_name"
    private const val EXTRA_TASK = "task_title"
    private const val EXTRA_ID = "notif_id"

    fun sync(context: Context, projectName: String, tasks: List<ProjectTask>) {
        val now = System.currentTimeMillis()
        for (t in tasks) {
            val due = t.dueAt
            if (t.done || due == null || due <= now) cancel(context, t.id)
            else schedule(context, projectName, t)
        }
    }

    fun schedule(context: Context, projectName: String, task: ProjectTask) {
        val due = task.dueAt ?: return
        if (task.done || due <= System.currentTimeMillis()) {
            cancel(context, task.id)
            return
        }
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = pendingIntent(context, projectName, task.id, task.title)
        runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, pi) }
    }

    fun cancel(context: Context, taskId: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = pendingIntent(context, "", taskId, "")
        runCatching { am.cancel(pi) }
    }

    private fun pendingIntent(context: Context, projectName: String, taskId: String, taskTitle: String): PendingIntent {
        val code = taskId.hashCode()
        val intent = Intent(context, TaskReminderReceiver::class.java).apply {
            putExtra(EXTRA_PROJECT, projectName)
            putExtra(EXTRA_TASK, taskTitle)
            putExtra(EXTRA_ID, code)
        }
        return PendingIntent.getBroadcast(
            context,
            code,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    internal fun showNotification(context: Context, intent: Intent) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "Project reminders", NotificationManager.IMPORTANCE_DEFAULT)
            nm.createNotificationChannel(ch)
        }
        val project = intent.getStringExtra(EXTRA_PROJECT).orEmpty().ifBlank { "Inteqo" }
        val task = intent.getStringExtra(EXTRA_TASK).orEmpty().ifBlank { "Project reminder" }
        val id = intent.getIntExtra(EXTRA_ID, task.hashCode())
        val open = PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(project)
            .setContentText(task)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { nm.notify(id, notif) }
    }
}

/** Android drops scheduled alarms on reboot (and on app update), so every pending task reminder is re-armed. */
class RescheduleRemindersReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? com.vk.interiornotes.InteriorApp ?: return
        val pending = goAsync()
        app.container.appScope.launch {
            try {
                for (p in app.container.repository.listAllProjects()) {
                    val tasks = com.vk.interiornotes.data.ProjectExecution.tasks(p.tasks)
                    if (tasks.isNotEmpty()) TaskReminder.sync(context, p.name, tasks)
                }
            } finally {
                pending.finish()
            }
        }
    }
}

class TaskReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        TaskReminder.showNotification(context, intent)
    }
}
