package com.ptachlasp.praxis.companion

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * The vault's notes, for running lists on the phone (0.3.0). Lists every note with its date and size,
 * a folder at a time (asking about each file on its own, as DocumentFile does, takes minutes in a big
 * vault), and keeps what Praxis needs from each in the app's own storage, so only notes that changed
 * are read again. Never writes to the vault.
 */
class VaultIndex(private val context: Context, private val tree: Uri) {
    /** A file in the vault. `modified` or `size` is -1 when Android doesn't say. */
    data class Entry(val path: String, val id: String, val folder: Boolean, val modified: Long, val size: Long)

    private val rootId: String = DocumentsContract.getTreeDocumentId(tree)

    /** What's in one folder. Throws if it can't be read: half a vault would give wrong lists. */
    private fun children(id: String, at: String): List<Entry> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
        val cols = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_SIZE)
        val cursor = context.contentResolver.query(uri, cols, null, null, null) ?: throw IOException("Can't read ${at.ifEmpty { "the vault" }}")
        return cursor.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: continue
                    fun number(i: Int) = if (c.isNull(i)) -1L else c.getLong(i)
                    add(Entry(if (at.isEmpty()) name else "$at/$name", c.getString(0), c.getString(2) == Document.MIME_TYPE_DIR, number(3), number(4)))
                }
            }
        }
    }

    private lateinit var top: List<Entry>

    /** Every note, leaving out hidden folders (Obsidian's settings and bin among them), as Obsidian does. */
    fun notes(): List<Entry> {
        top = children(rootId, "")
        val out = ArrayList<Entry>()
        val todo = ArrayDeque(listOf(top))
        while (todo.isNotEmpty()) {
            for (e in todo.removeFirst()) {
                val name = e.path.substringAfterLast('/')
                if (name.startsWith(".")) continue
                if (e.folder) todo.addLast(children(e.id, e.path))
                else if (name.endsWith(".md", ignoreCase = true)) out += e
            }
        }
        return out.sortedBy { it.path }
    }

    fun read(e: Entry): String? = try {
        context.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, e.id))?.use { it.readBytes().toString(Charsets.UTF_8) }
    } catch (x: Exception) {
        null
    }

    /**
     * A file in Obsidian's settings folder (".obsidian", or another name if it was changed), or null if
     * it isn't on this phone or Android keeps it hidden. Call after `notes`.
     */
    fun config(path: String): String? {
        val folders = top.filter { it.folder && it.path.startsWith(".") && it.path != ".trash" }.sortedBy { it.path != ".obsidian" }
        return folders.firstNotNullOfOrNull { start ->
            runCatching {
                var at = start
                for (part in path.split('/')) at = children(at.id, at.path).firstOrNull { it.path.substringAfterLast('/') == part } ?: return@runCatching null
                read(at)
            }.getOrNull()
        }
    }

    /** What's kept about each note between runs: one line each, the last one for a path wins. */
    class Cache(context: Context, tree: Uri) {
        private data class Kept(val modified: Long, val size: Long, val digest: String)

        private val file = File(context.filesDir, "notes-index.jsonl")
        // The app's version too: a newer one may keep something else.
        private val header = JSONArray().put(context.packageManager.getPackageInfo(context.packageName, 0).longVersion()).put(tree.toString()).toString()
        private val kept = HashMap<String, Kept>()
        private var lines = 0

        init {
            runCatching {
                file.useLines { all ->
                    val it = all.iterator()
                    if (it.hasNext() && it.next() == header) {
                        for (line in it) {
                            lines++
                            // A line cut short by a run that was stopped: that note is read again.
                            val a = runCatching { JSONArray(line) }.getOrNull() ?: continue
                            if (a.length() == 4) kept[a.getString(0)] = Kept(a.getLong(1), a.getLong(2), a.getString(3))
                        }
                    }
                }
            }
            if (lines == 0) file.writeText(header + "\n")
        }

        fun get(e: Entry): String? = kept[e.path]?.takeIf { e.modified > 0 && it.modified == e.modified && it.size == e.size }?.digest

        /** Kept at once, so a first read that's stopped halfway carries on from there. */
        fun put(new: List<Pair<Entry, String>>) {
            for ((e, d) in new) kept[e.path] = Kept(e.modified, e.size, d)
            lines += new.size
            // A line break first: the last line may have been cut short.
            file.appendText("\n" + new.joinToString("\n") { (e, d) -> line(e.path, kept.getValue(e.path).copy(digest = d)) } + "\n")
        }

        /** Rewrites the file once it's mostly old lines. */
        fun tidy(notes: List<Entry>) {
            val live = notes.mapTo(HashSet()) { it.path }
            if (lines <= live.size + live.size / 2 + 200) return
            kept.keys.retainAll(live)
            val next = File(file.path + ".new")
            next.bufferedWriter().use { w ->
                w.appendLine(header)
                for ((p, k) in kept) w.appendLine(line(p, k))
            }
            if (next.renameTo(file)) lines = kept.size
        }

        private fun line(path: String, k: Kept) = "[${JSONObject.quote(path)},${k.modified},${k.size},${JSONObject.quote(k.digest)}]"
    }
}

@Suppress("DEPRECATION")
private fun android.content.pm.PackageInfo.longVersion(): Long = if (android.os.Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong()
