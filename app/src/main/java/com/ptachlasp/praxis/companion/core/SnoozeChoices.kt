package com.ptachlasp.praxis.companion.core

import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * The choices in a reminder's Snooze sheet (0.2.0), the same as in Praxis (the plugin's
 * task/snoozeChoices.ts). Pure: works from a clock and the time for date-only tasks.
 */
object SnoozeChoices {
    /** `until` is "YYYY-MM-DD HH:MM". */
    data class Choice(val label: String, val until: String)

    private val FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val EVENING: LocalTime = LocalTime.of(18, 0)

    /**
     * 10 minutes, 30 minutes, 1 hour, 3 hours, This evening (before 17:00), Tomorrow and Monday, the
     * last two at `defaultTime`. A choice that lands on the same moment as one before it is left out.
     */
    fun of(now: LocalDateTime, defaultTime: String): List<Choice> {
        val time = runCatching { LocalTime.parse(defaultTime) }.getOrDefault(LocalTime.of(9, 0))
        val minute = now.truncatedTo(ChronoUnit.MINUTES)
        val today = now.toLocalDate()
        val out = mutableListOf(
            "10 minutes" to minute.plusMinutes(10),
            "30 minutes" to minute.plusMinutes(30),
            "1 hour" to minute.plusHours(1),
            "3 hours" to minute.plusHours(3),
        )
        if (now.hour < 17) out += "This evening" to today.atTime(EVENING)
        out += "Tomorrow" to today.plusDays(1).atTime(time)
        // The coming Monday; on a Monday, the one after.
        out += "Monday" to today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)).atTime(time)
        return out.distinctBy { it.second }.map { (label, at) -> Choice(label, at.format(FORMAT)) }
    }
}
