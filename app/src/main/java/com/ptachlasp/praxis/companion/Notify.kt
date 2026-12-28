package com.ptachlasp.praxis.companion

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.ptachlasp.praxis.companion.core.Extras
import com.ptachlasp.praxis.companion.core.Moments
import com.ptachlasp.praxis.companion.core.Reminder

/** The reminder notification: title, when the task starts, and Done, 10 min, Snooze… (0.2.0); a tap opens Obsidian. */
object Notify {
    const val CHANNEL = "reminders"

    fun channel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) != null) return
        val ch = NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Reminders for your Praxis tasks"
            enableVibration(true)
        }
        nm.createNotificationChannel(ch)
    }

    fun allowed(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun idOf(r: Reminder) = r.id.hashCode()

    fun text(context: Context, r: Reminder): String {
        val clock12 = Extras(Store(context).extras).clock12
        val now = System.currentTimeMillis()
        val parts = mutableListOf<String>()
        parts += r.start?.let { "Starts " + Moments.describe(it, now, clock12) } ?: Moments.describe(r.time, now, clock12)
        r.project?.let { parts += it }
        return parts.joinToString(" · ")
    }

    fun show(context: Context, r: Reminder) {
        if (!allowed(context)) return
        channel(context)
        val id = idOf(r)
        fun action(kind: String, code: Int) = PendingIntent.getBroadcast(
            context, code,
            Intent(context, ActionReceiver::class.java).setAction(kind).setData(Uri.parse("praxis-action:" + Uri.encode(r.id)))
                .putExtra(Alarms.EXTRA, r.toJson().toString()),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(
            context, id, openIntent(context, r),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val snooze = PendingIntent.getActivity(
            context, id, SnoozeActivity.intent(context, r),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setColor(context.getColor(R.color.accent))
            .setContentTitle(r.title)
            .setContentText(text(context, r))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(0, "Done", action(ActionReceiver.DONE, 1))
            .addAction(0, "10 min", action(ActionReceiver.SNOOZE_10, 2))
            .addAction(0, "Snooze…", snooze)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, n)
        } catch (e: SecurityException) {
            // permission taken away meanwhile
        }
    }

    fun cancel(context: Context, r: Reminder) = NotificationManagerCompat.from(context).cancel(idOf(r))

    /** Opens the task's note in Obsidian, or the vault if the task is still in the inbox. */
    fun openIntent(context: Context, r: Reminder): Intent {
        val vault = Vault.of(context)?.name ?: ""
        val file = r.path.removeSuffix(".md")
        val uri = if (file.isNotEmpty()) "obsidian://open?vault=${Uri.encode(vault)}&file=${Uri.encode(file)}" else "obsidian://open?vault=${Uri.encode(vault)}"
        return Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
