package com.ptachlasp.praxis.companion

import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.ptachlasp.praxis.companion.core.Contrast
import com.ptachlasp.praxis.companion.core.Moments
import com.ptachlasp.praxis.companion.core.Reminder
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.nio.file.Files
import java.time.LocalDate

/**
 * 0.2.0: the app's real screens, run and drawn without a phone (Robolectric), against a vault in a
 * temporary folder. Pictures go to app/build/screens/. Not covered: the Quick add page itself (see
 * web/test-quickadd.cjs), and how Android delivers alarms and draws notifications.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w390dp-h780dp-xhdpi")
class ScreensTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var vault: File
    private val today = LocalDate.now()

    /** The vault folder as Android's folder access gives it, as far as DocumentFile asks. */
    class Folder : ContentProvider() {
        lateinit var root: File
        /** Files opened to read, for checking that only changed notes are (0.3.0). */
        val opened = java.util.Collections.synchronizedList(mutableListOf<String>())
        var locked = false
        private fun file(uri: Uri) = File(root.parentFile, DocumentsContract.getDocumentId(uri))
        private fun id(f: File) = f.relativeTo(root.parentFile!!).path
        override fun onCreate() = true
        override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor {
            if (locked) throw SecurityException("No access")
            val cols = p ?: arrayOf(Document.COLUMN_DOCUMENT_ID)
            val files = if (uri.lastPathSegment == "children") file(uri).listFiles().orEmpty().toList() else listOf(file(uri)).filter { it.exists() }
            return MatrixCursor(cols).apply {
                for (f in files) addRow(cols.map {
                    when (it) {
                        Document.COLUMN_DOCUMENT_ID -> id(f)
                        Document.COLUMN_DISPLAY_NAME -> f.name
                        Document.COLUMN_MIME_TYPE -> if (f.isDirectory) Document.MIME_TYPE_DIR else "text/plain"
                        Document.COLUMN_FLAGS -> Document.FLAG_SUPPORTS_WRITE or Document.FLAG_DIR_SUPPORTS_CREATE or Document.FLAG_SUPPORTS_DELETE
                        Document.COLUMN_LAST_MODIFIED -> f.lastModified()
                        Document.COLUMN_SIZE -> f.length()
                        else -> null
                    }
                })
            }
        }
        override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
            @Suppress("DEPRECATION") val uri = extras!!.getParcelable<Uri>("uri")!!
            if (method != "android:createDocument") throw UnsupportedOperationException(method)
            val f = File(file(uri), extras.getString(Document.COLUMN_DISPLAY_NAME)!!)
            if (extras.getString(Document.COLUMN_MIME_TYPE) == Document.MIME_TYPE_DIR) f.mkdirs() else f.createNewFile()
            return Bundle().apply { putParcelable("uri", DocumentsContract.buildDocumentUriUsingTree(uri, id(f))) }
        }
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor = ParcelFileDescriptor.open(file(uri).also { if (mode == "r") opened += it.name }, ParcelFileDescriptor.parseMode(mode))
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, v: ContentValues?): Uri? = null
        override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
    }

    private fun reminder(day: Long, time: String, title: String, project: String?) =
        """{ "id": "$title|$day", "when": "${today.plusDays(day)} $time", "title": "$title", ${project?.let { "\"project\": \"$it\"," } ?: ""} "path": "Work.md", "line": 3, "start": "${today.plusDays(day)} 23:59" }"""

    private fun row(title: String, more: String) = """{ "title": "$title", "path": "Work.md", "line": 1, $more }"""

    @Before fun aVault() {
        vault = File(Files.createTempDirectory("praxis").toFile(), "My vault").apply { mkdirs() }
        val authority = "test.vault"
        val folder = Folder().apply { root = vault }
        folder.attachInfo(app, ProviderInfo().apply { this.authority = authority })
        ShadowContentResolver.registerProviderInternal(authority, folder)
        val tree = DocumentsContract.buildTreeDocumentUri(authority, "My vault")
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        app.grantUriPermission(app.packageName, DocumentsContract.buildDocumentUriUsingTree(tree, "My vault"), flags)
        shadowOf(RuntimeEnvironment.getApplication()).checkActivities(false)
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
        // On a phone, androidx's start-up provider does this.
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app)
        Store(app).vaultUri = tree
        note(clock12 = false)
    }

    private fun note(clock12: Boolean) {
        File(vault, "Praxis").mkdirs()
        File(vault, "Praxis/reminders.md").writeText(
            """
            |---
            |praxis: reminders
            |---
            |```json
            |{ "version": 1,
            |  "reminders": [
            |    ${reminder(0, "23:57", "Meet the joiner on site", "Kitchen refit")},
            |    ${reminder(0, "23:58", "Phone the marquee hire firm about the deposit and the date", "Summer fair")},
            |    ${reminder(0, "23:59", "Buy stamps", null)},
            |    ${reminder(1, "09:00", "Draft the homepage copy", "Website relaunch")},
            |    ${reminder(6, "08:00", "Sign off the worktop quote", "Kitchen refit")},
            |    ${reminder(9, "15:30", "Find a second speaker", "Museum talk")}
            |  ],
            |  "projects": [
            |    { "short": "Kitchen", "shorts": ["Kitchen"], "title": "Kitchen refit", "colour": "blue" },
            |    { "short": "Fair", "shorts": ["Fair"], "title": "Summer fair", "colour": "yellow" },
            |    { "short": "Web", "shorts": ["Web"], "title": "Website relaunch", "colour": "green" },
            |    { "short": "Talk", "shorts": ["Talk"], "title": "Museum talk", "colour": "purple" }
            |  ],
            |  "settings": { "weekStart": 1, "clock12": $clock12, "monthFirst": false, "remindTime": "08:00", "linkDates": false },
            |  "widgets": { "w-1": { "title": "Today", "query": "not done\nhappening today", "asOf": "$today", "matched": 5, "groups": [ { "heading": "This week", "rows": [
            |    ${row("Draft the homepage copy", "\"date\": \"$today\", \"time\": \"10:30\", \"project\": \"Web\", \"colour\": \"green\", \"priority\": 2")},
            |    ${row("Phone the marquee hire firm about the deposit and the date", "\"date\": \"$today\", \"project\": \"Fair\", \"colour\": \"yellow\"")},
            |    ${row("Find a second speaker", "\"project\": \"Talk\", \"colour\": \"purple\", \"priority\": 1")},
            |    ${row("Sign off the worktop quote", "\"deadline\": \"${today.minusDays(2)}\", \"overdue\": true, \"project\": \"Kitchen\", \"colour\": \"blue\", \"priority\": 3")},
            |    ${row("Buy stamps", "\"path2\": \"\"")}
            |  ] } ] } } }
            |```
            """.trimMargin(),
        )
    }

    private fun shoot(v: View, name: String) {
        val w = (390 * v.resources.displayMetrics.density).toInt()
        val h = (780 * v.resources.displayMetrics.density).toInt()
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        val out = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun texts(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun find(v: View, text: String): View? = when {
        v is TextView && v.text.toString() == text -> v
        v is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it), text) }
        else -> null
    }

    private fun home(): Activity {
        Sync.run(app)
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        // onResume reads the note on another thread; let it finish and draw.
        repeat(20) { Thread.sleep(25); shadowOf(android.os.Looper.getMainLooper()).idle() }
        return a
    }

    private fun scheme() = if (app.resources.configuration.uiMode and 0x30 == 0x20) "dark" else "light"

    private fun drawHome() {
        val a = home()
        val t = texts(a.window.decorView)
        assertTrue(t.toString(), t.any { it.startsWith("✓ All set · read at ") })
        assertTrue(t.toString(), t.containsAll(listOf("Today", "Tomorrow", "Later", "23:57", "Kitchen refit", "Website relaunch")))
        shoot(a.window.decorView, "home-${scheme()}")
    }

    @Test fun homeLight() = drawHome()

    @Test @Config(qualifiers = "+night") fun homeDark() = drawHome()

    @Test fun homeTwelveHours() {
        note(clock12 = true)
        val a = home()
        val t = texts(a.window.decorView)
        assertTrue(t.toString(), "11:57 pm" in t && "9 am" in t)
        assertFalse(t.toString(), t.any { Regex("\\d{2}:\\d{2}$").containsMatchIn(it) && !it.contains("m") })
        shoot(a.window.decorView, "home-12h")
    }

    @Test fun homeBeforeSetUp() {
        Store(app).vaultUri = null
        val a = home()
        assertTrue("Needs setting up" in texts(a.window.decorView))
        shoot(a.window.decorView, "home-setup")
    }

    private fun drawSnooze() {
        Sync.run(app)
        val r = Store(app).noteReminders.first()
        val c = Robolectric.buildActivity(SnoozeActivity::class.java, SnoozeActivity.intent(app, r)).setup()
        val root = c.get().window.decorView
        val t = texts(root)
        assertTrue(t.toString(), t.containsAll(listOf("Snooze", "10 minutes", "3 hours", "Tomorrow", "Pick a day and time…")))
        shoot(root, "snooze-${scheme()}")
        // Picking one sets the alarm, keeps the snooze, and closes.
        (find(root, "Tomorrow")!!.parent as View).performClick()
        assertTrue(c.get().isFinishing)
        assertEquals("${today.plusDays(1)} 08:00", Moments.of(Store(app).snoozed[r.id]!!))
        val alarms = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.map { Moments.of(it.triggerAtMs) }
        assertTrue(alarms.toString(), "${today.plusDays(1)} 08:00" in alarms)
    }

    @Test fun snoozeLight() = drawSnooze()

    @Test @Config(qualifiers = "+night") fun snoozeDark() = drawSnooze()

    @Test fun notification() {
        val r = Reminder("x", Moments.of(System.currentTimeMillis()), "Site review call", project = "Website relaunch", path = "Work.md")
        Notify.show(app, r)
        val nm = app.getSystemService(NotificationManager::class.java)
        val n = shadowOf(nm).allNotifications.single()
        assertEquals(listOf("Done", "10 min", "Snooze…"), n.actions.map { it.title.toString() })
        // Snooze… opens the sheet and leaves the notification until a choice is made.
        n.actions[2].actionIntent.send()
        val next = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertEquals(SnoozeActivity::class.java.name, next.component!!.className)
        assertEquals("Site review call", reminderOf(next)!!.title)
        assertEquals(1, shadowOf(nm).allNotifications.size)
        // 10 min and Done from the notification itself.
        ActionReceiver().onReceive(app, Intent(ActionReceiver.SNOOZE_10).putExtra(Alarms.EXTRA, r.toJson().toString()))
        assertTrue(Store(app).snoozed.containsKey("x"))
        assertEquals(0, shadowOf(nm).allNotifications.size)
    }

    private fun drawWidget() {
        Sync.run(app)
        val mgr = shadowOf(AppWidgetManager.getInstance(app))
        val id = mgr.createWidget(ListWidget::class.java, R.layout.widget_list)
        Store(app).widgets = JSONObject().put("$id", JSONObject().put("id", "w-1").put("title", "Today").put("query", "not done\nhappening today"))
        // As if this phone had run it just now (ListsTest runs it for real).
        Store(app).apply { lists = JSONObject(extras).getJSONObject("widgets"); listsAt = System.currentTimeMillis() }
        ListWidget.update(app, AppWidgetManager.getInstance(app), id)
        val factory = Robolectric.setupService(ListWidgetService::class.java)
            .onGetViewFactory(Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        factory.onDataSetChanged()
        assertEquals(6, factory.count)
        val rows = LinearLayout(app).apply { orientation = LinearLayout.VERTICAL }
        for (i in 0 until factory.count) rows.addView(factory.getViewAt(i).apply(app, rows))
        val t = texts(rows)
        assertTrue(t.toString(), t.containsAll(listOf("This week", "Website relaunch", "Kitchen refit", "10:30")))
        // The widget itself, with the rows where the home screen would list them.
        val frame = mgr.getViewFor(id) as ViewGroup
        (frame.parent as? ViewGroup)?.removeView(frame)
        frame.findViewById<View>(R.id.empty).visibility = View.GONE
        (frame.findViewById<View>(R.id.list).parent as ViewGroup).addView(rows)
        val wall = FrameLayout(app).apply {
            setBackgroundColor(if (scheme() == "dark") 0xFF3B4A57.toInt() else 0xFF9DB4C4.toInt())
            val d = resources.displayMetrics.density
            addView(frame, FrameLayout.LayoutParams(-1, (440 * d).toInt()).apply { setMargins((16 * d).toInt(), (60 * d).toInt(), (16 * d).toInt(), 0) })
        }
        shoot(wall, "widget-${scheme()}")
        // Every title and project name is readable on its row as drawn.
        for (i in 1 until rows.childCount) {
            val row = rows.getChildAt(i)
            val bmp = Bitmap.createBitmap(row.width, row.height, Bitmap.Config.ARGB_8888)
            Canvas(bmp).apply { drawColor(app.getColor(R.color.wBg)); row.draw(this) }
            val behind = bmp.getPixel(row.width / 2, (6 * app.resources.displayMetrics.density).toInt())
            for (v in listOf(R.id.rowTitle, R.id.rowProject)) {
                val text = row.findViewById<TextView>(v)
                val ratio = Contrast.ratio(text.currentTextColor, behind)
                assertTrue("${text.text}: $ratio", ratio >= 4.4)
            }
        }
    }

    @Test fun widgetLight() = drawWidget()

    @Test @Config(qualifiers = "+night") fun widgetDark() = drawWidget()

    /** Android 8 to 11: Praxis's own colours, given one at a time. */
    @Test @Config(sdk = [30]) fun widgetOlderAndroid() = drawWidget()

    @Test fun listSettings() {
        val a = Robolectric.buildActivity(ListWidgetConfigActivity::class.java, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 7)).setup().get()
        shoot(a.window.decorView, "list-settings")
    }

    /** What Quick Task hands over is saved in the inbox, and its reminder set with its project. */
    @Test fun quickAddSaves() {
        Sync.run(app)
        val a = Robolectric.buildActivity(QuickAddActivity::class.java).create().get()
        val at = "${today.plusDays(2)} 08:00"
        val line = "- [ ] Quiz night\n    note: two parts\n    1. [ ] draft\n    2. [ ] review 2d after"
        val json = JSONObject().put("line", line).put("added", today.toString()).put("title", "Quiz night").put("project", "Museum talk")
            .put("start", today.plusDays(2).toString()).put("reminders", org.json.JSONArray().put(JSONObject().put("when", at)))
        assertEquals("", a.Bridge().add(json.toString()))
        val saved = File(vault, "Praxis/inbox").listFiles()!!.single()
        assertTrue(saved.readText(), saved.readText().endsWith("---\n$line\n"))
        val r = Store(app).local.single()
        assertEquals(listOf(at, "Museum talk", today.plusDays(2).toString()), listOf(r.time, r.project, r.start))
        saved.copyTo(File("build/screens/inbox-task.md").apply { parentFile!!.mkdirs() }, overwrite = true)
    }

    /** The Praxis folder moved in Praxis: the app reads the note there, and leaves its tasks there (0.2.1). */
    @Test fun movedPraxisFolder() {
        File(vault, "Tools").mkdirs()
        assertTrue(File(vault, "Praxis").renameTo(File(vault, "Tools/Praxis")))
        Sync.run(app)
        val store = Store(app)
        assertTrue(store.status, !store.readOk && store.status.startsWith("No reminders note yet in Praxis."))
        store.folder = "Tools/Praxis"
        Sync.run(app)
        assertTrue(store.status, store.readOk)
        val a = Robolectric.buildActivity(QuickAddActivity::class.java).create().get()
        val json = JSONObject().put("line", "- [ ] Buy stamps").put("added", today.toString()).put("title", "Buy stamps").put("reminders", org.json.JSONArray())
        assertEquals("", a.Bridge().add(json.toString()))
        assertEquals(1, File(vault, "Tools/Praxis/inbox").listFiles()!!.size)
        assertTrue("nothing goes back to the old place", !File(vault, "Praxis").exists())
        val main = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        shoot(main.window.decorView, "home-moved")
    }
}
