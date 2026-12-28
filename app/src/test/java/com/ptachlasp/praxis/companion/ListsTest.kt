package com.ptachlasp.praxis.companion

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.pm.ProviderInfo
import android.provider.DocumentsContract
import android.view.View
import android.widget.TextView
import com.ptachlasp.praxis.companion.core.InboxFiles
import com.ptachlasp.praxis.companion.core.Moments
import org.graalvm.polyglot.Engine
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.nio.file.Files
import java.time.LocalDate

/**
 * 0.3.0: lists run by the app over a vault in a temporary folder, with the real assets/lists.js. A
 * JavaScript engine for the computer stands in for Android's, which only exists on a phone; what
 * the queries find is checked against the plugin in web/test-lists.cjs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ListsTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var vault: File
    private lateinit var folder: ScreensTest.Folder
    private var widget = 0
    private val today = LocalDate.now()

    private object Computer : ListEngine {
        var runs = 0
        val calls = mutableListOf<String>()
        private val shared = Engine.newBuilder("js").option("engine.WarnInterpreterOnly", "false").build()
        override fun <T> use(context: Context, work: (call: (String, String) -> String) -> T): T {
            runs++
            return org.graalvm.polyglot.Context.newBuilder("js").engine(shared).build().use { js ->
                js.eval("js", context.assets.open("lists.js").use { it.readBytes().toString(Charsets.UTF_8) })
                work { f, input -> calls += f; js.eval("js", "PraxisLists.$f(${JSONObject.quote(input)})").asString() }
            }
        }
    }

    private class Broken(val problem: Exception) : ListEngine {
        override fun <T> use(context: Context, work: (call: (String, String) -> String) -> T): T = throw problem
    }

    private fun note(path: String, text: String) = File(vault, path).run { parentFile!!.mkdirs(); writeText(text) }

    @Before fun aVault() {
        vault = File(Files.createTempDirectory("praxis").toFile(), "My vault").apply { mkdirs() }
        folder = ScreensTest.Folder().apply { root = vault }
        folder.attachInfo(app, ProviderInfo().apply { authority = "test.vault" })
        ShadowContentResolver.registerProviderInternal("test.vault", folder)
        val tree = DocumentsContract.buildTreeDocumentUri("test.vault", "My vault")
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        app.grantUriPermission(app.packageName, DocumentsContract.buildDocumentUriUsingTree(tree, "My vault"), flags)
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app)
        Store(app).vaultUri = tree
        note("Projects/Kitchen.md", "---\ntags: project\nshort: kit\ntitle: Kitchen refit\ncolour: blue\n---\n- [ ] Order the worktop $today 10:30\n- [ ] Someday\n")
        note("Daily/A.md", "- [ ] Buy stamps $today\n- [x] Post it $today\n```\n- [ ] Not a task $today\n```\n")
        note("Archive/Old.md", "- [ ] Archived $today\n")
        note("Words.md", "Nothing here.")
        note(".trash/Gone.md", "- [ ] Binned $today\n")
        note(".obsidian/plugins/praxis/data.json", """{ "excludeFolders": ["Archive"] }""")
        widget = shadowOf(AppWidgetManager.getInstance(app)).createWidget(ListWidget::class.java, R.layout.widget_list)
        query("not done\nhappens today")
        Computer.runs = 0
        Computer.calls.clear()
        folder.opened.clear()
        Lists.engine = Computer
    }

    @After fun putBack() { Lists.engine = SandboxEngine }

    private fun query(q: String) {
        Store(app).widgets = JSONObject().put("$widget", JSONObject().put("id", "w-1").put("title", "Today").put("query", q))
    }

    private fun rows(): List<JSONObject> {
        val groups = ListWidget.result(app, widget)?.optJSONArray("groups") ?: return emptyList()
        return (0 until groups.length()).flatMap { g -> groups.getJSONObject(g).getJSONArray("rows").let { r -> (0 until r.length()).map { r.getJSONObject(it) } } }
    }
    private fun titles() = rows().map { it.getString("title") }.sorted()

    /** What the widget itself lists, ticked rows left out. */
    private fun shown(): List<String> {
        val f = Robolectric.setupService(ListWidgetService::class.java).onGetViewFactory(Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget))
        f.onDataSetChanged()
        return (0 until f.count).map { f.getViewAt(it).apply(app, null).findViewById<TextView>(R.id.rowTitle).text.toString() }.sorted()
    }
    private fun line() = shadowOf(AppWidgetManager.getInstance(app)).getViewFor(widget).findViewById<TextView>(R.id.subtitle).text.toString()

    @Test fun runsWithNoPraxisAnywhere() {
        // Nothing from Praxis: no reminders note, no results.
        assertNull(ListWidget.result(app, widget))
        assertTrue(Lists.run(app))
        assertEquals(listOf("Buy stamps", "Order the worktop"), titles())
        val r = rows().first { it.getString("title") == "Order the worktop" }
        assertEquals(listOf("kit", "blue", "10:30", "Projects/Kitchen.md"), listOf("project", "colour", "time", "path").map { r.getString(it) })
        assertTrue(line(), Regex("Run \\d\\d:\\d\\d · not done, happens today").matches(line()))
        assertFalse(ListWidget.anyPending(app))
        val (text, ok) = Lists.status(Store(app), false)
        assertTrue(text, ok && text.endsWith("from 4 notes."))
    }

    @Test fun onlyChangedNotesAreReadAgain() {
        Lists.run(app)
        assertTrue(folder.opened.containsAll(listOf("Kitchen.md", "A.md", "Words.md")))
        assertFalse(folder.opened.toString(), "Gone.md" in folder.opened)
        // Nothing changed: the engine isn't even started.
        folder.opened.clear()
        assertTrue(Lists.run(app))
        assertEquals(1, Computer.runs)
        assertFalse(folder.opened.any { it.endsWith(".md") })
        // One note changed, one gone, one new.
        note("Daily/A.md", "- [ ] Buy envelopes $today\n")
        note("Daily/B.md", "- [ ] New note $today\n")
        File(vault, "Projects/Kitchen.md").delete()
        Lists.run(app)
        assertEquals(listOf("A.md", "B.md"), folder.opened.filter { it.endsWith(".md") }.sorted())
        assertEquals(listOf("Buy envelopes", "New note"), titles())
    }

    @Test fun aChangedQuery() {
        Lists.run(app)
        query("not done\nno date")
        assertTrue("the old results aren't shown for a new query", ListWidget.anyPending(app) && rows().isEmpty())
        ListWidget.refreshAll(app)
        assertEquals("Reading your notes…", line())
        folder.opened.clear()
        Lists.run(app)
        assertFalse(folder.opened.any { it.endsWith(".md") })
        query("when pigs fly")
        Lists.run(app)
        assertTrue(line(), line().startsWith("Query problem: when pigs fly"))
    }

    @Test fun aNewDay() {
        note("Daily/A.md", "- [ ] Tomorrow's ${today.plusDays(1)}\n")
        val noon = Moments.toMillis("$today 12:00")!!
        Lists.run(app, noon)
        assertEquals(listOf("Order the worktop"), titles())
        // After midnight, with nothing changed in the vault: today's list, and no note read again.
        folder.opened.clear()
        Lists.run(app, noon + 24 * 3_600_000L)
        assertEquals(listOf("Tomorrow's"), titles())
        assertEquals("${today.plusDays(1)}", ListWidget.result(app, widget)!!.getString("asOf"))
        assertFalse(folder.opened.any { it.endsWith(".md") })
    }

    @Test fun quickTaskShowsAtOnceAndTicks() {
        Lists.run(app)
        val a = Robolectric.buildActivity(QuickAddActivity::class.java).create().get()
        val json = JSONObject().put("line", "- [ ] Call the plumber $today +kit\n    1. [ ] find the number $today").put("added", today.toString()).put("title", "Call the plumber").put("reminders", JSONArray())
        assertEquals("", a.Bridge().add(json.toString()))
        Lists.run(app)
        assertEquals(listOf("Buy stamps", "Call the plumber", "Order the worktop", "find the number"), titles())
        // Its step, then the task itself, ticked in the inbox file: no "done" file to go astray.
        tick("find the number")
        assertEquals(listOf("Buy stamps", "Call the plumber", "Order the worktop"), shown())
        val file = File(vault, "Praxis/inbox").listFiles()!!.single()
        assertTrue(file.readText(), "    1. [x] find the number $today ✓$today" in file.readText() && "- [ ] Call the plumber" in file.readText())
        tick("Call the plumber")
        assertEquals(listOf("Buy stamps", "Order the worktop"), shown())
        assertTrue("- [x] Call the plumber" in File(vault, "Praxis/inbox").listFiles()!!.single().readText())
    }

    private fun tick(title: String) {
        val row = rows().first { it.getString("title") == title }
        ListWidget().onReceive(app, Intent(ListWidget.TICK).putExtra(ListWidget.EXTRA_ROW, row.toString()))
        repeat(200) { if (ListWidget.rowKey(row) !in Store(app).tickedSaved && ListWidget.rowKey(row) in Store(app).tickedRows) Thread.sleep(10) }
    }

    @Test fun aTickedRowStaysGoneUntilPraxisHasDoneIt() {
        Lists.run(app)
        val before = File(vault, "Daily/A.md").readText()
        tick("Buy stamps")
        assertEquals(listOf("Order the worktop"), shown())
        Lists.run(app)
        assertTrue("the inbox says it now", Store(app).tickedRows.isEmpty() && Store(app).tickedSaved.isEmpty())
        assertEquals(listOf("Order the worktop"), shown())
        assertEquals("the note is never touched", before, File(vault, "Daily/A.md").readText())
        // Praxis applies it (here: a repeating task, whose next time is also today's list) and clears the inbox.
        File(vault, "Praxis/inbox").listFiles()!!.single().delete()
        Lists.run(app)
        assertEquals(listOf("Buy stamps", "Order the worktop"), shown())
    }

    @Test fun aTickThatCannotBeSavedShowsAgain() {
        Lists.run(app)
        folder.locked = true
        tick("Buy stamps")
        assertEquals(listOf("Buy stamps", "Order the worktop"), shown())
    }

    @Test fun noSettingsOnThePhone() {
        File(vault, ".obsidian").deleteRecursively()
        Lists.run(app)
        assertTrue("Archived" in titles())
        assertTrue("Praxis's settings aren't on this phone" in Lists.status(Store(app), false).first)
    }

    private fun resultsInTheNote(q: String) {
        Store(app).extras = JSONObject().put("widgets", JSONObject().put("w-1", JSONObject().put("query", q).put("asOf", today.toString()).put("matched", 1)
            .put("groups", JSONArray().put(JSONObject().put("rows", JSONArray().put(JSONObject().put("title", "From Praxis").put("path", "A.md").put("line", 0))))))).toString()
    }

    @Test fun aPhoneThatCannotRunThemUsesTheNote() {
        Lists.engine = Broken(ListEngine.Unsupported())
        assertFalse(Lists.run(app))
        assertTrue(line(), "Android System WebView" in line() && "open Obsidian" in line())
        resultsInTheNote("not done\nhappens today")
        assertFalse(Lists.run(app))
        assertEquals(listOf("From Praxis"), titles())
        assertEquals("not done, happens today", line())
        assertFalse(Lists.status(Store(app), false).second)
        // It works again: this phone's own, even though nothing in the vault changed.
        Lists.engine = Computer
        assertTrue(Lists.run(app))
        assertEquals(listOf("Buy stamps", "Order the worktop"), titles())
    }

    @Test fun lostFolderAccessKeepsTheLastResults() {
        Lists.run(app)
        folder.locked = true
        assertFalse(Lists.run(app))
        assertEquals(listOf("Buy stamps", "Order the worktop"), titles())
        assertTrue(Lists.status(Store(app), false).first.startsWith("The vault folder can't be read."))
        folder.locked = false
        assertTrue(Lists.run(app))
        assertEquals("", Store(app).listProblem)
    }

    @Test fun aFirstReadStoppedHalfwayCarriesOn() {
        for (i in 1..120) note("Many/N$i.md", "- [ ] Task $i\n")
        Lists.engine = object : ListEngine {
            override fun <T> use(context: Context, work: (call: (String, String) -> String) -> T): T =
                Computer.use(context) { call -> var n = 0; work { f, i -> if (++n == 2) throw java.util.concurrent.TimeoutException() else call(f, i) } }
        }
        assertFalse(Lists.run(app))
        // The file cut off in the middle of a line, as when Android stops the app.
        File(app.filesDir, "notes-index.jsonl").run { writeText(readText().dropLast(30)) }
        folder.opened.clear()
        Lists.engine = Computer
        assertTrue(Lists.run(app))
        assertTrue("${folder.opened.size}", folder.opened.count { it.endsWith(".md") } in 60..90)
        assertEquals(124, Store(app).listNotes)
    }

    @Test fun refreshButton() {
        Lists.run(app)
        ListWidget().onReceive(app, Intent(ListWidget.REFRESH).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget))
        val v = shadowOf(AppWidgetManager.getInstance(app)).getViewFor(widget).findViewById<View>(R.id.refresh)
        assertEquals(View.VISIBLE, v.visibility)
        assertTrue(v.hasOnClickListeners())
        val work = androidx.work.WorkManager.getInstance(app).getWorkInfosForUniqueWork("praxis-lists").get()
        assertTrue(work.toString(), work.isNotEmpty())
    }

    @Test fun tickPendingLines() {
        val t = InboxFiles.task("pxa-1", "2026-12-28", "- [ ] A ^pxa-1\n\n    1. [ ] b\n    note: c")
        assertTrue(InboxFiles.tickPendingLine(t, "2026-12-28", 0)!!.contains("- [x] A ✓2026-12-28 ^pxa-1\n"))
        assertTrue(InboxFiles.tickPendingLine(t, "2026-12-28", 1)!!.contains("    1. [x] b ✓2026-12-28\n"))
        assertNull(InboxFiles.tickPendingLine(t, "2026-12-28", 2))
        assertNull(InboxFiles.tickPendingLine(t, "2026-12-28", 9))
    }
}
