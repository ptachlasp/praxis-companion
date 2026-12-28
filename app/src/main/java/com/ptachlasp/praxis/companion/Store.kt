package com.ptachlasp.praxis.companion

import android.content.Context
import android.net.Uri
import com.ptachlasp.praxis.companion.core.InboxFiles
import com.ptachlasp.praxis.companion.core.Reminder
import org.json.JSONObject

/** What the app keeps on the phone. */
class Store(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("praxis", Context.MODE_PRIVATE)

    var vaultUri: Uri?
        get() = prefs.getString("vault", null)?.let(Uri::parse)
        set(v) = prefs.edit().putString("vault", v?.toString()).apply()

    /** The Praxis folder's place in the vault, as set in Praxis (0.2.1). */
    var folder: String
        get() = prefs.getString("folder", null) ?: InboxFiles.DEFAULT_FOLDER
        set(v) = prefs.edit().putString("folder", v).apply()

    /** The last reminders read from the note, and its projects and settings (JSON). */
    var noteReminders: List<Reminder>
        get() = Reminder.listFromJson(prefs.getString("noteReminders", null))
        set(v) = prefs.edit().putString("noteReminders", Reminder.listToJson(v)).apply()

    var extras: String
        get() = prefs.getString("extras", null) ?: "{}"
        set(v) = prefs.edit().putString("extras", v).apply()

    /** Reminders of tasks added in the app, until the note lists them. */
    var local: List<Reminder>
        get() = Reminder.listFromJson(prefs.getString("local", null))
        set(v) = prefs.edit().putString("local", Reminder.listToJson(v)).apply()

    var fired: Map<String, Long>
        get() = longMap("fired")
        set(v) = putLongMap("fired", v)

    var snoozed: Map<String, Long>
        get() = longMap("snoozed")
        set(v) = putLongMap("snoozed", v)

    var done: Set<String>
        get() = prefs.getStringSet("done", emptySet())!!.toSet()
        set(v) = prefs.edit().putStringSet("done", v).apply()

    /** Ids with an alarm set, so stale ones can be cancelled. */
    var scheduled: Set<String>
        get() = prefs.getStringSet("scheduled", emptySet())!!.toSet()
        set(v) = prefs.edit().putStringSet("scheduled", v).apply()

    /** Whether the last read of the note worked (for the "All set" line). */
    var readOk: Boolean
        get() = prefs.getBoolean("readOk", false)
        set(v) = prefs.edit().putBoolean("readOk", v).apply()

    /** Home-screen lists: app widget id → { id, title, query } (JSON). */
    var widgets: JSONObject
        get() = runCatching { JSONObject(prefs.getString("widgets", null) ?: "{}") }.getOrDefault(JSONObject())
        set(v) = prefs.edit().putString("widgets", v.toString()).apply()

    /** Rows ticked on a list widget, hidden until the note no longer lists them. */
    var tickedRows: Set<String>
        get() = prefs.getStringSet("tickedRows", emptySet())!!.toSet()
        set(v) = prefs.edit().putStringSet("tickedRows", v).apply()

    /** Those of them already written to the inbox, where a list run on this phone finds them (0.3.0). */
    var tickedSaved: Set<String>
        get() = prefs.getStringSet("tickedSaved", emptySet())!!.toSet()
        set(v) = prefs.edit().putStringSet("tickedSaved", v).apply()

    fun tick(key: String) = synchronized(TICKS) { tickedRows = tickedRows + key }
    fun tickSaved(key: String) = synchronized(TICKS) { tickedSaved = tickedSaved + key }

    /** No longer hidden here: a list run has taken them into account, or they couldn't be saved. */
    fun tickDone(keys: Set<String>) = synchronized(TICKS) {
        tickedRows = tickedRows - keys
        tickedSaved = tickedSaved - keys
    }

    /** What the lists found when last run on this phone (0.3.0): list id → results, as in the note. */
    var lists: JSONObject
        get() = runCatching { JSONObject(prefs.getString("lists", null) ?: "{}") }.getOrDefault(JSONObject())
        set(v) = prefs.edit().putString("lists", v.toString()).apply()

    /** When that was (0 = never), and why the last try failed ("" = it didn't). */
    var listsAt: Long
        get() = prefs.getLong("listsAt", 0)
        set(v) = prefs.edit().putLong("listsAt", v).apply()
    var listProblem: String
        get() = prefs.getString("listProblem", null) ?: ""
        set(v) = prefs.edit().putString("listProblem", v).apply()

    /** What the results came from: the same again means the same results. */
    var listStamp: String
        get() = prefs.getString("listStamp", null) ?: ""
        set(v) = prefs.edit().putString("listStamp", v).apply()
    var listSettingsFound: Boolean
        get() = prefs.getBoolean("listSettingsFound", true)
        set(v) = prefs.edit().putBoolean("listSettingsFound", v).apply()
    var listNotes: Int
        get() = prefs.getInt("listNotes", 0)
        set(v) = prefs.edit().putInt("listNotes", v).apply()
    var listUnread: Int
        get() = prefs.getInt("listUnread", 0)
        set(v) = prefs.edit().putInt("listUnread", v).apply()

    var status: String
        get() = prefs.getString("status", null) ?: "Not read yet."
        set(v) = prefs.edit().putString("status", v).apply()

    private companion object {
        val TICKS = Any()
    }

    private fun longMap(key: String): Map<String, Long> = try {
        val o = JSONObject(prefs.getString(key, null) ?: "{}")
        o.keys().asSequence().associateWith { o.getLong(it) }
    } catch (e: Exception) {
        emptyMap()
    }

    private fun putLongMap(key: String, m: Map<String, Long>) {
        prefs.edit().putString(key, JSONObject(m as Map<*, *>).toString()).apply()
    }
}
