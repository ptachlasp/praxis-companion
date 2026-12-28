package com.ptachlasp.praxis.companion

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ptachlasp.praxis.companion.core.InboxFiles
import com.ptachlasp.praxis.companion.core.Moments
import com.ptachlasp.praxis.companion.core.Reminder
import kotlin.concurrent.thread

/** An alarm went off: show the reminder, unless it was ticked off here meanwhile. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val r = reminderOf(intent) ?: return
        val store = Store(context)
        if (r.id in store.done) return
        Notify.show(context, r)
        store.fired = store.fired + (r.id to System.currentTimeMillis())
        store.snoozed = store.snoozed - r.id
        store.scheduled = store.scheduled - r.id
    }
}

/** Done and 10 min on a notification (Snooze… opens SnoozeActivity since 0.2.0; 1 hour is kept for notifications shown before the update). */
class ActionReceiver : BroadcastReceiver() {
    companion object {
        const val DONE = "com.ptachlasp.praxis.companion.DONE"
        const val SNOOZE_10 = "com.ptachlasp.praxis.companion.SNOOZE_10"
        const val SNOOZE_60 = "com.ptachlasp.praxis.companion.SNOOZE_60"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val r = reminderOf(intent) ?: return
        val store = Store(context)
        when (intent.action) {
            SNOOZE_10, SNOOZE_60 -> {
                val at = System.currentTimeMillis() + (if (intent.action == SNOOZE_10) 10 else 60) * 60_000L
                Snooze.until(context, r, at)
            }
            DONE -> {
                Notify.cancel(context, r)
                store.done = store.done + r.id
                store.snoozed = store.snoozed - r.id
                Alarms.cancel(context, r.id)
                val pending = goAsync()
                thread {
                    try {
                        markDone(context, r)
                        ListsWorker.now(context)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    /** Ticks the task off: in its inbox file if it's still waiting there, else through a "done" file for Praxis. */
    private fun markDone(context: Context, r: Reminder) {
        val vault = Vault.of(context) ?: return
        val today = Moments.today(System.currentTimeMillis())
        r.inboxFile?.let { name ->
            val file = vault.find("${InboxFiles.inbox(Store(context).folder)}/$name")
            val text = file?.let { vault.read(it) }
            val ticked = text?.let { InboxFiles.tickPending(it, today) }
            if (file != null && ticked != null && vault.write(file, ticked)) return
        }
        val id = InboxFiles.newId("pxd")
        vault.create(InboxFiles.inbox(Store(context).folder), "done-$id.md", InboxFiles.done(id, r))
    }
}

/** After a restart, an app update or a clock change: set the alarms again. */
class BootReceiver : BroadcastReceiver() {
    private val actions = setOf(
        Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED,
        Intent.ACTION_TIMEZONE_CHANGED, "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
    )

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in actions) return
        val pending = goAsync()
        thread {
            try {
                Sync.run(context)
                ListsWorker.now(context)
            } finally {
                pending.finish()
            }
        }
    }
}
