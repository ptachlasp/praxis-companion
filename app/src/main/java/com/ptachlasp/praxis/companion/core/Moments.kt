package com.ptachlasp.praxis.companion.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Praxis's moments: "YYYY-MM-DD HH:MM" in local time. */
object Moments {
    private val FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun toMillis(moment: String, zone: ZoneId = ZoneId.systemDefault()): Long? = try {
        LocalDateTime.parse(moment.trim(), FORMAT).atZone(zone).toInstant().toEpochMilli()
    } catch (e: Exception) {
        null
    }

    fun of(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(millis), zone).format(FORMAT)

    fun today(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(millis), zone).toLocalDate().toString()

    /** "17:00", "Tomorrow 09:00", "Thu 26 Nov", "Thu 26 Nov 09:00" — for notification text. */
    fun describe(start: String, nowMillis: Long, clock12: Boolean = false, zone: ZoneId = ZoneId.systemDefault()): String {
        val today = LocalDate.parse(today(nowMillis, zone))
        val date = runCatching { LocalDate.parse(start.take(10)) }.getOrNull() ?: return start
        val time = if (start.length >= 16) showTime(start.substring(11, 16), clock12) else ""
        val day = when (date) {
            today -> ""
            today.plusDays(1) -> "Tomorrow"
            else -> date.format(DateTimeFormatter.ofPattern(if (date.year == today.year) "EEE d MMM" else "EEE d MMM yyyy", java.util.Locale.UK))
        }
        return listOf(day, time).filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { "Today" }
    }

    fun showTime(hhmm: String, clock12: Boolean): String {
        if (!clock12) return hhmm
        val (h, m) = hhmm.split(":").map { it.toInt() }
        val suffix = if (h < 12) "am" else "pm"
        val h12 = if (h % 12 == 0) 12 else h % 12
        return if (m == 0) "$h12 $suffix" else "$h12:${"%02d".format(m)} $suffix"
    }
}
