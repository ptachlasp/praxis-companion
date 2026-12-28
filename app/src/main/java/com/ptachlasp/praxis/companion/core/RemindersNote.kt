package com.ptachlasp.praxis.companion.core

import org.json.JSONArray
import org.json.JSONObject

/** One reminder, from Praxis's reminders note or added in the app. */
data class Reminder(
    val id: String,
    /** "YYYY-MM-DD HH:MM", local time. */
    val time: String,
    val title: String,
    val project: String? = null,
    /** The note the task is in ("" for a task still in the inbox). */
    val path: String = "",
    val line: Int = -1,
    val occurrence: String? = null,
    /** When the task starts or is due: "YYYY-MM-DD" or "YYYY-MM-DD HH:MM". */
    val start: String? = null,
    /** For a task added in the app: its block id, and the inbox file it waits in. */
    val block: String? = null,
    val inboxFile: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("when", time); put("title", title)
        project?.let { put("project", it) }
        put("path", path); put("line", line)
        occurrence?.let { put("occurrence", it) }
        start?.let { put("start", it) }
        block?.let { put("block", it) }
        inboxFile?.let { put("inboxFile", it) }
    }

    companion object {
        fun fromJson(o: JSONObject): Reminder? {
            val id = o.optString("id"); val time = o.optString("when"); val title = o.optString("title")
            if (id.isEmpty() || Moments.toMillis(time) == null || title.isEmpty()) return null
            fun opt(k: String) = if (o.has(k) && !o.isNull(k)) o.optString(k).ifEmpty { null } else null
            return Reminder(id, time, title, opt("project"), o.optString("path", ""), o.optInt("line", -1), opt("occurrence"), opt("start"), opt("block"), opt("inboxFile"))
        }

        fun listToJson(list: List<Reminder>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

        fun listFromJson(text: String?): List<Reminder> {
            if (text.isNullOrBlank()) return emptyList()
            return try {
                val a = JSONArray(text)
                (0 until a.length()).mapNotNull { fromJson(a.getJSONObject(it)) }
            } catch (e: Exception) {
                emptyList()
            }
        }
    }
}

/** What the reminders note holds. `extras` is its projects and settings, as JSON, for Quick Task. */
data class NoteData(val reminders: List<Reminder>, val extras: String)

/** Reads the note Praxis keeps for the app (`Praxis reminders.md`): a ```json block. */
object RemindersNote {
    const val VERSION = 1

    fun read(text: String): NoteData? {
        val m = Regex("```json\\s*\\n([\\s\\S]*?)\\n```").find(text) ?: return null
        return try {
            val o = JSONObject(m.groupValues[1])
            if (o.optInt("version", -1) != VERSION) return null
            val arr = o.optJSONArray("reminders") ?: JSONArray()
            val list = (0 until arr.length()).mapNotNull { Reminder.fromJson(arr.getJSONObject(it)) }
            val extras = JSONObject()
            o.optJSONArray("projects")?.let { extras.put("projects", it) }
            o.optJSONObject("settings")?.let { extras.put("settings", it) }
            o.optJSONObject("widgets")?.let { extras.put("widgets", it) }
            NoteData(list, extras.toString())
        } catch (e: Exception) {
            null
        }
    }
}
