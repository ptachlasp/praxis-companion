package com.ptachlasp.praxis.companion.core

/**
 * Which alarms to set and which reminders to show now. Pure: the app passes the reminders (from the
 * note and from tasks added in the app), the clock and what it has kept: what has gone off, what
 * was ticked off here, what is snoozed.
 */
object Planner {
    /** Reminders missed while the phone was off are shown if no older than this. */
    const val CATCH_UP_MS = 12 * 60 * 60 * 1000L
    /** Only this many alarms are set at once (the nearest first). */
    const val MAX_ALARMS = 400

    data class Plan(
        /** id → (reminder, alarm time). */
        val alarms: Map<String, Pair<Reminder, Long>>,
        val showNow: List<Reminder>,
    )

    /** Note reminders and app reminders together: an app one also in the note (same title and time) goes. */
    fun merge(note: List<Reminder>, local: List<Reminder>): List<Reminder> {
        val inNote = note.map { it.title.trim() to it.time }.toSet()
        return note + local.filter { (it.title.trim() to it.time) !in inNote }
    }

    fun plan(
        all: List<Reminder>,
        now: Long,
        fired: Map<String, Long>,
        done: Set<String>,
        snoozed: Map<String, Long>,
    ): Plan {
        val alarms = mutableListOf<Pair<Reminder, Long>>()
        val showNow = mutableListOf<Reminder>()
        for (r in all) {
            if (r.id in done) continue
            val snooze = snoozed[r.id]
            val at = snooze ?: Moments.toMillis(r.time) ?: continue
            when {
                at > now -> alarms += r to at
                snooze != null -> showNow += r // a snooze that ran out while the phone was off
                r.id !in fired && now - at <= CATCH_UP_MS -> showNow += r
            }
        }
        val nearest = alarms.sortedBy { it.second }.take(MAX_ALARMS)
        return Plan(nearest.associate { it.first.id to it }, showNow.sortedBy { Moments.toMillis(it.time) })
    }

    /** Drops old entries from what has gone off (kept three days), and done ids no longer listed. */
    fun prune(fired: Map<String, Long>, done: Set<String>, all: List<Reminder>, now: Long): Pair<Map<String, Long>, Set<String>> {
        val keepFrom = now - 3 * 24 * 60 * 60 * 1000L
        val ids = all.map { it.id }.toSet()
        return fired.filterValues { it >= keepFrom } to done.filter { it in ids }.toSet()
    }
}
