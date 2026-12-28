package com.ptachlasp.praxis.companion

import android.content.Context
import com.ptachlasp.praxis.companion.core.InboxFiles
import com.ptachlasp.praxis.companion.core.Moments
import com.ptachlasp.praxis.companion.core.Planner
import com.ptachlasp.praxis.companion.core.Reminder
import com.ptachlasp.praxis.companion.core.RemindersNote

/** Reads the reminders note and sets the alarms. Safe to call from anywhere (not the main thread). */
object Sync {
    private val lock = Any()

    fun run(context: Context): String = synchronized(lock) {
        val store = Store(context)
        val now = System.currentTimeMillis()
        val vault = Vault.of(context)
        if (vault == null) {
            store.status = "Choose your vault folder."
        } else {
            val text = InboxFiles.readNote(store.folder) { vault.read(it) }
            val data = text?.let { RemindersNote.read(it) }
            when {
                text == null -> store.status = "No reminders note yet in ${store.folder}. If you moved the Praxis folder, change it here too. Otherwise, on the computer, switch on Settings → Praxis → Tasks and dates → \"Reminders note for the phone app\", and let it sync."
                data == null -> store.status = "The reminders note couldn't be read. Update Praxis to 0.8.7 or later."
                else -> {
                    store.noteReminders = data.reminders
                    store.extras = data.extras
                    store.status = "Read at ${Moments.of(now).substring(11)}"
                    store.readOk = true
                }
            }
        }
        if (vault == null || store.status.startsWith("No reminders") || store.status.startsWith("The reminders")) store.readOk = false
        apply(context, now)
        ListWidget.refreshAll(context)
        store.status
    }

    /** Sets alarms from what's kept (no vault needed: used after a restart too). */
    fun apply(context: Context, now: Long = System.currentTimeMillis()) {
        val store = Store(context)
        val dayAgo = now - 24 * 60 * 60 * 1000L
        val local = store.local.filter { (Moments.toMillis(it.time) ?: 0) > dayAgo }
        store.local = local
        val all = Planner.merge(store.noteReminders, local)
        val (fired, done) = Planner.prune(store.fired, store.done, all, now)
        val snoozed = store.snoozed.filterKeys { k -> all.any { it.id == k } }
        val plan = Planner.plan(all, now, fired, done, snoozed)
        for (id in store.scheduled - plan.alarms.keys) Alarms.cancel(context, id)
        for ((r, at) in plan.alarms.values) Alarms.set(context, r, at)
        store.scheduled = plan.alarms.keys
        val firedNow = fired.toMutableMap()
        val snoozeLeft = snoozed.toMutableMap()
        for (r in plan.showNow) {
            Notify.show(context, r)
            firedNow[r.id] = now
            snoozeLeft.remove(r.id)
        }
        store.fired = firedNow
        store.done = done
        store.snoozed = snoozeLeft
    }

    /** The next few reminders, for the app's screen. */
    fun upcoming(context: Context, n: Int = 6): List<Reminder> {
        val store = Store(context)
        val now = System.currentTimeMillis()
        return Planner.merge(store.noteReminders, store.local)
            .filter { it.id !in store.done && (store.snoozed[it.id] ?: Moments.toMillis(it.time) ?: 0) > now }
            .sortedBy { store.snoozed[it.id] ?: Moments.toMillis(it.time) }
            .take(n)
    }
}
