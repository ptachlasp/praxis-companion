package com.ptachlasp.praxis.companion.core

import org.json.JSONObject
import java.security.SecureRandom

/**
 * Files the app leaves in the Praxis folder's `inbox/` for Praxis to apply (see the plugin's task/phoneInbox.ts).
 * The app never edits notes itself.
 */
object InboxFiles {
    /** The Praxis folder, unless its name or place was changed in Praxis (0.9) and here (0.2.1). */
    const val DEFAULT_FOLDER = "Praxis"
    private const val OLD_NOTE = "Praxis reminders.md"

    fun inbox(folder: String) = "$folder/inbox"
    fun widgets(folder: String) = "$folder/widgets"

    /** A folder as typed, tidied: no slashes at the ends. Null if it can't be one (hidden, or a character Obsidian refuses). */
    fun cleanFolder(typed: String): String? {
        val parts = typed.split('/').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return DEFAULT_FOLDER
        if (parts.any { it.startsWith(".") } || typed.any { it in "\\:*?\"<>|#^[]" || it.isISOControl() }) return null
        return parts.joinToString("/")
    }

    /** The reminders note in the Praxis folder, or the 0.8.6 one until the new note appears. */
    fun readNote(folder: String, read: (String) -> String?): String? = read("$folder/reminders.md") ?: read(OLD_NOTE)
    private val random = SecureRandom()

    /** "pxa-" + 10 base-36 characters: a block id Praxis reads. */
    fun newId(prefix: String): String {
        val chars = "0123456789abcdefghijklmnopqrstuvwxyz"
        return prefix + "-" + (1..10).map { chars[random.nextInt(chars.length)] }.joinToString("")
    }

    private fun q(s: String): String = JSONObject.quote(s)

    fun task(id: String, added: String, line: String): String =
        "---\npraxis: inbox\ntype: task\nid: $id\nadded: $added\n---\n${line.trimEnd()}\n"

    /** A home-screen list's query, for Praxis to run (see the plugin's query/phoneWidgets.ts). */
    fun widget(id: String, title: String, query: String): String =
        "---\npraxis: widget\nid: $id\ntitle: ${q(title)}\n---\n```praxis\n${query.trim()}\n```\n"

    fun done(id: String, r: Reminder): String = buildString {
        append("---\npraxis: inbox\ntype: done\nid: ").append(id).append('\n')
        if (r.block != null) append("block: ").append(r.block).append('\n')
        if (r.path.isNotEmpty()) append("path: ").append(q(r.path)).append('\n')
        append("title: ").append(q(r.title)).append('\n')
        if (r.line >= 0) append("line: ").append(r.line).append('\n')
        if (r.occurrence != null) append("occurrence: ").append(r.occurrence).append('\n')
        append("---\n")
    }

    /**
     * One line of a task file still waiting in the inbox, ticked off (0.3.0): 0 is the task, the rest
     * its steps, counted without blank lines as the list does. Null if it isn't an open task.
     */
    fun tickPendingLine(text: String, today: String, line: Int): String? {
        val lines = text.split("\n").toMutableList()
        val end = lines.withIndex().firstOrNull { (i, l) -> i > 0 && l.trimEnd() == "---" }?.index ?: return null
        val at = lines.indices.filter { it > end && lines[it].isNotBlank() }.getOrNull(line) ?: return null
        val m = Regex("^(\\s*(?:[-*+]|\\d+[.)]) )\\[ \\](.*)$").find(lines[at].trimEnd()) ?: return null
        val block = Regex("\\s\\^[A-Za-z0-9-]+$").find(m.groupValues[2])?.value.orEmpty()
        lines[at] = "${m.groupValues[1]}[x]${m.groupValues[2].removeSuffix(block)} ✓$today$block"
        return lines.joinToString("\n")
    }

    /** A task file still waiting in the inbox, ticked off: `- [ ]` → `- [x]` with today's date. */
    fun tickPending(text: String, today: String): String? {
        val m = Regex("(?m)^(\\s*[-*+] )\\[ \\](.*)$").find(text) ?: return null
        val line = m.groupValues[2].trimEnd()
        val block = Regex("\\s\\^[A-Za-z0-9-]+$").find(line)
        val body = if (block != null) line.substring(0, block.range.first) else line
        val ticked = "${m.groupValues[1]}[x]$body ✓$today${block?.value ?: ""}"
        return text.replaceRange(m.range, ticked)
    }
}
