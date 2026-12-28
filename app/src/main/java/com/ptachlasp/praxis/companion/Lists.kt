package com.ptachlasp.praxis.companion

import android.content.Context
import android.util.Log
import com.ptachlasp.praxis.companion.core.InboxFiles
import com.ptachlasp.praxis.companion.core.Moments
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale

/**
 * Runs the home-screen lists on this phone (0.3.0), over the notes that have synced to it. Before, only
 * Praxis in an open Obsidian could, and a changed query waited for one. If the phone can't, the lists go
 * on showing what Praxis put in the reminders note. Not for the main thread.
 */
object Lists {
    private val lock = Any()

    /** Swapped in tests, which have no Android WebView. */
    var engine: ListEngine = SandboxEngine

    /** Notes handed over at a time: enough to be quick, little enough for an older phone's memory. */
    private const val BATCH_NOTES = 50
    private const val BATCH_CHARS = 300_000

    /** Runs every list, and draws the widgets again. True if they now show this phone's own results. */
    fun run(context: Context, now: Long = System.currentTimeMillis()): Boolean = synchronized(lock) {
        val store = Store(context)
        val lists = configs(store)
        if (lists.length() == 0) return true
        // Ticks already written to the inbox: this run sees them there, so needn't be told again.
        val ticked = store.tickedSaved
        val problem = try {
            work(context, store, lists, now)
            store.tickDone(ticked)
            ""
        } catch (e: ListEngine.Unsupported) {
            "This phone can't run lists itself until Android System WebView is updated in the Play Store."
        } catch (e: NoVault) {
            "The vault folder can't be read. Choose it again in the app."
        } catch (e: Exception) {
            if (e is InterruptedException) Thread.currentThread().interrupt()
            Log.w("Praxis", "Lists didn't run", e)
            "The last try to run the lists on this phone didn't work."
        }
        store.listProblem = problem
        ListWidget.refreshAll(context)
        problem.isEmpty()
    }

    private class NoVault(cause: Exception? = null) : Exception(cause)

    private fun configs(store: Store): JSONArray {
        val all = store.widgets
        val out = JSONArray()
        for (k in all.keys().asSequence().sorted()) all.optJSONObject(k)?.takeIf { it.optString("id").isNotEmpty() }?.let {
            out.put(JSONObject().put("id", it.optString("id")).put("title", it.optString("title")).put("query", it.optString("query")))
        }
        return out
    }

    private fun work(context: Context, store: Store, lists: JSONArray, now: Long) {
        val uri = store.vaultUri ?: throw NoVault()
        val folder = store.folder
        val index = VaultIndex(context, uri)
        val files = try {
            index.notes()
        } catch (e: Exception) {
            throw NoVault(e)
        }
        val inbox = files.filter { it.path.startsWith("${InboxFiles.inbox(folder)}/") }
        val notes = files.filter { it !in inbox && !it.path.startsWith("${InboxFiles.widgets(folder)}/") && it.path != "$folder/reminders.md" }

        // Everything but the notes themselves that the results depend on.
        val rest = JSONObject()
            .put("today", Moments.today(now))
            .put("language", Locale.getDefault().toLanguageTag())
            .put("folder", folder)
            .put("lists", lists)
            .put("praxis", index.config("plugins/praxis/data.json"))
            .put("templates", index.config("templates.json"))
            .put("templater", index.config("plugins/templater-obsidian/data.json"))
            .put("noteSettings", runCatching { JSONObject(store.extras).optJSONObject("settings") }.getOrNull())
        val cache = VaultIndex.Cache(context, uri)

        // Nothing changed since the last run: its results still stand, and the engine can stay off.
        val known = files.all { it.modified > 0 }
        val stamp = stamp(context, rest, files)
        if (known && store.listProblem.isEmpty() && stamp == store.listStamp) {
            store.listsAt = now
            return
        }

        val digests = HashMap<String, String>(notes.size * 2)
        var unread = 0
        val (result, inboxOk) = engine.use(context) { call ->
            val batch = ArrayList<Pair<VaultIndex.Entry, String>>()
            var chars = 0
            fun flush() {
                if (batch.isEmpty()) return
                val input = JSONArray()
                for ((e, text) in batch) input.put(JSONObject().put("path", e.path).put("text", text))
                val got = JSONArray(call("digest", input.toString()))
                val good = batch.mapIndexedNotNull { i, (e, _) -> got.getString(i).takeIf { it != "!" }?.let { e to it } }
                unread += batch.size - good.size
                for ((e, d) in good) digests[e.path] = d
                cache.put(good)
                batch.clear()
                chars = 0
            }
            for (e in notes) {
                val have = cache.get(e)
                if (have != null) {
                    digests[e.path] = have
                    continue
                }
                val text = index.read(e)
                if (text == null) {
                    unread++
                    continue
                }
                batch += e to text
                chars += text.length
                if (batch.size >= BATCH_NOTES || chars >= BATCH_CHARS) flush()
            }
            flush()

            val waiting = JSONArray()
            var ok = true
            for (e in inbox) {
                val text = index.read(e)
                if (text == null) ok = false else waiting.put(JSONObject().put("name", e.path.substringAfterLast('/')).put("text", text))
            }
            rest.put("paths", JSONArray(files.map { it.path })).put("inbox", waiting)
            // The digests are JSON already: joined on as they are, not read and written again.
            val input = StringBuilder(rest.toString()).apply {
                setLength(length - 1)
                append(",\"notes\":[")
                var first = true
                for (e in notes) {
                    val d = digests[e.path]
                    if (d.isNullOrEmpty()) continue
                    if (!first) append(',')
                    first = false
                    append('[').append(JSONObject.quote(e.path)).append(',').append(d).append(']')
                }
                append("]}")
            }
            JSONObject(call("run", input.toString())) to ok
        }
        cache.tidy(notes)
        store.lists = result.getJSONObject("results")
        store.listsAt = now
        store.listSettingsFound = result.optBoolean("settingsFound")
        store.listNotes = notes.size - unread
        store.listUnread = unread
        // Something couldn't be read: look at everything again next time.
        store.listStamp = if (unread == 0 && inboxOk) stamp else ""
    }

    private fun stamp(context: Context, rest: JSONObject, files: List<VaultIndex.Entry>): String {
        val sha = MessageDigest.getInstance("SHA-256")
        sha.update(rest.toString().toByteArray())
        sha.update(context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString().toByteArray())
        for (e in files) sha.update("\n${e.path}|${e.modified}|${e.size}".toByteArray())
        return sha.digest().joinToString("") { "%02x".format(it) }
    }

    /** How the lists are doing, for the app's settings card; and whether that's well. */
    fun status(store: Store, clock12: Boolean): Pair<String, Boolean> {
        val problem = store.listProblem
        if (problem.isNotEmpty()) return "$problem Until then they show what Praxis last worked out." to false
        if (store.listsAt == 0L) return "Not run yet." to true
        val at = Moments.describe(Moments.of(store.listsAt), System.currentTimeMillis(), clock12)
        val notes = store.listNotes
        val parts = mutableListOf("Run on this phone: $at, from ${"%,d".format(Locale.UK, notes)} note${if (notes == 1) "" else "s"}.")
        if (!store.listSettingsFound) parts += "Praxis's settings aren't on this phone, so lists use its usual ones."
        if (store.listUnread > 0) parts += if (store.listUnread == 1) "One note couldn't be read." else "${store.listUnread} notes couldn't be read."
        return parts.joinToString(" ") to true
    }
}
