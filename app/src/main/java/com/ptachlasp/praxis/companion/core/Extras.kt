package com.ptachlasp.praxis.companion.core

import org.json.JSONObject

/** The projects and settings Praxis puts in the reminders note, as the app's screens use them (0.2.0). */
class Extras(json: String) {
    private val root = runCatching { JSONObject(json) }.getOrDefault(JSONObject())
    private val settings = root.optJSONObject("settings")

    val clock12: Boolean = settings?.optBoolean("clock12") == true

    /** The time for date-only tasks. */
    val remindTime: String = settings?.optString("remindTime").orEmpty().takeIf { Regex("\\d{2}:\\d{2}").matches(it) } ?: "09:00"

    private data class Project(val shorts: List<String>, val title: String, val colour: String?)

    private val projects: List<Project> = root.optJSONArray("projects")?.let { a ->
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { p ->
            val more = p.optJSONArray("shorts")
            Project(
                listOf(p.optString("short")) + (0 until (more?.length() ?: 0)).map { more!!.optString(it) },
                p.optString("title"),
                p.optString("colour").ifEmpty { null },
            )
        }
    }.orEmpty()

    /** A project's full name from its short name, or the name as given. */
    fun projectName(short: String): String =
        projects.firstOrNull { p -> p.shorts.any { it.equals(short, ignoreCase = true) } }?.title?.ifEmpty { null } ?: short

    /** The colour of a project named as Praxis shows it, as written in its note. */
    fun colourOf(title: String?): String? = projects.firstOrNull { it.title == title }?.colour
}
