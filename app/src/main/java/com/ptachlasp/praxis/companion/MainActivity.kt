package com.ptachlasp.praxis.companion

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.ptachlasp.praxis.companion.core.Extras
import com.ptachlasp.praxis.companion.core.InboxFiles
import com.ptachlasp.praxis.companion.core.Moments
import com.ptachlasp.praxis.companion.core.Reminder
import java.time.LocalDate
import kotlin.concurrent.thread

/**
 * The app's screen: a short status line ("All set"), what's coming up, and New task. 0.2.0: Praxis's
 * soft layers, with Today, Tomorrow and Later panels and each reminder in its project's colour.
 * Set-up shows only when something needs doing, or from the settings button. Pull down to read
 * the note again.
 */
class MainActivity : Activity() {
    private val pickFolder = 1
    private lateinit var body: LinearLayout
    private lateinit var refresh: SwipeRefreshLayout
    private var showSetup = false
    private val ui by lazy { Ui(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Notify.channel(this)
        SyncWorker.schedule(this)
        val root = FrameLayout(this)
        refresh = SwipeRefreshLayout(this).apply {
            setColorSchemeColors(getColor(R.color.accent))
            setOnRefreshListener { read() }
        }
        val scroll = ScrollView(this).apply { clipToPadding = false }
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(14), ui.dp(4), ui.dp(14), ui.dp(96))
        }
        scroll.addView(body)
        refresh.addView(scroll)
        root.addView(refresh)
        val fab = TextView(this).apply {
            text = "+  New task"
            textSize = 16f
            typeface = ui.medium
            setTextColor(getColor(R.color.onAccent))
            gravity = Gravity.CENTER
            setPadding(ui.dp(20), 0, ui.dp(22), 0)
            background = ui.pressable(getColor(R.color.accent), 16)
            elevation = ui.dp(4).toFloat()
            contentDescription = "New task"
            setOnClickListener { startActivity(Intent(this@MainActivity, QuickAddActivity::class.java)) }
        }
        root.addView(fab, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.dp(56), Gravity.BOTTOM or Gravity.END).apply {
            setMargins(0, 0, ui.dp(20), ui.dp(20))
        })
        Insets.pad(root)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        draw()
        read()
    }

    private fun read() {
        refresh.isRefreshing = true
        thread {
            Sync.run(this)
            runOnUiThread {
                refresh.isRefreshing = false
                draw()
            }
            // The lists after that: the first time, a big vault takes a while.
            Lists.run(this)
            if (showSetup) runOnUiThread { draw() }
        }
    }

    private fun draw() {
        body.removeAllViews()
        val store = Store(this)
        val vault = Vault.of(this)
        val notify = Notify.allowed(this)
        val exact = Alarms.canExact(this)
        val extras = Extras(store.extras)
        val allSet = vault != null && notify && exact && store.readOk

        // The mark, how things stand, and the settings button.
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(ui.dp(6), 0, 0, 0) }
        bar.addView(ImageView(this).apply {
            setImageResource(R.drawable.lockup)
            contentDescription = "Praxis"
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.dp(23)))
        bar.addView(TextView(this).apply {
            // "Read at 09:12" when all is well; set-up says the rest.
            text = if (allSet) "✓ All set · ${readAt(store.status, extras.clock12)}" else "Needs setting up"
            textSize = 13f
            gravity = Gravity.END
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(getColor(if (allSet) R.color.muted else R.color.warnText))
            setPadding(ui.dp(12), 0, ui.dp(4), 0)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(ImageButton(this).apply {
            setImageResource(R.drawable.ic_settings)
            setBackgroundResource(R.drawable.round_ripple)
            contentDescription = "Set up"
            setOnClickListener { showSetup = !showSetup; draw() }
        }, LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)))
        body.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(60)))
        if (!allSet || showSetup) body.addView(setupCard(store, vault, notify, exact))

        // Coming up: Today, Tomorrow and Later, each its own panel on the darker page.
        val now = System.currentTimeMillis()
        val today = LocalDate.parse(Moments.today(now))
        val snoozed = store.snoozed
        val at = { r: Reminder -> snoozed[r.id]?.let { Moments.of(it) } ?: r.time }
        val days = Sync.upcoming(this, 30).groupBy {
            when (at(it).take(10)) {
                today.toString() -> 0
                today.plusDays(1).toString() -> 1
                else -> 2
            }
        }
        val dayName = { d: LocalDate -> Moments.describe(d.toString(), 0L) }
        val panels = listOf(Triple("Today", dayName(today), 0), Triple("Tomorrow", dayName(today.plusDays(1)), 1), Triple("Later", "", 2))
        for ((name, date, i) in panels) {
            val list = days[i].orEmpty()
            if (list.isEmpty() && i != 0) continue
            val panel = panel(name, date, main = i == 0)
            if (list.isEmpty()) {
                panel.addView(ui.text(if (days.isEmpty()) "No reminders coming up." else "No more reminders today.", muted = true).apply { setPadding(ui.dp(10), 0, ui.dp(10), ui.dp(8)) })
            }
            for (r in list) panel.addView(row(at(r), r, r.id in snoozed, now, extras, dated = i == 2))
            body.addView(panel)
        }
    }

    /** "Read at 09:12" on the clock Praxis is set to. */
    private fun readAt(status: String, clock12: Boolean): String {
        val time = Regex("\\d{2}:\\d{2}$").find(status)?.value ?: return status
        return "read at ${Moments.showTime(time, clock12)}"
    }

    private fun panel(name: String, date: String, main: Boolean) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = ui.round(R.color.card, 18)
        setPadding(ui.dp(8), ui.dp(14), ui.dp(8), ui.dp(6))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = ui.dp(12) }
        val head = LinearLayout(this@MainActivity).apply { setPadding(ui.dp(10), 0, ui.dp(10), ui.dp(10)); isBaselineAligned = true }
        head.addView(TextView(this@MainActivity).apply {
            text = name
            textSize = if (main) 20f else 17f
            typeface = ui.medium
            setTextColor(getColor(R.color.text))
        })
        if (date.isNotEmpty()) head.addView(TextView(this@MainActivity).apply {
            text = date
            textSize = 13f
            setTextColor(getColor(R.color.muted))
            setPadding(ui.dp(7), 0, 0, 0)
        })
        addView(head)
    }

    /** One reminder: the time in its own column, the title over its project, and "Snoozed". */
    private fun row(at: String, r: Reminder, isSnoozed: Boolean, now: Long, extras: Extras, dated: Boolean): View {
        val surface = getColor(R.color.card)
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val tint = Colours.of(extras.colourOf(r.project))?.let { Tint.of(it, surface, getColor(R.color.text), night) }
        val row = LinearLayout(this).apply {
            minimumHeight = ui.dp(48)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(10), ui.dp(9), ui.dp(10), ui.dp(9))
            background = ui.pressable(tint?.fill ?: getColor(R.color.row), 12)
            setOnClickListener { startActivity(Notify.openIntent(this@MainActivity, r)) }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = ui.dp(4) }
        }
        fun words(s: String, size: Float, colour: Int, lines: Int = 1) = TextView(this).apply {
            text = s
            textSize = size
            setTextColor(colour)
            maxLines = lines
            ellipsize = TextUtils.TruncateAt.END
        }
        val time = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        time.addView(words(Moments.showTime(at.substring(11), extras.clock12), 15f, getColor(R.color.text)).apply { typeface = ui.medium })
        if (dated) time.addView(words(Moments.describe(at.take(10), now).removeSuffix(" ${at.take(4)}"), 12f, getColor(R.color.muted)))
        row.addView(time, LinearLayout.LayoutParams(ui.dp(if (dated || extras.clock12) 82 else 56), ViewGroup.LayoutParams.WRAP_CONTENT))
        val task = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        task.addView(words(r.title, 15f, getColor(R.color.text), 2))
        r.project?.let { task.addView(words(it, 13f, tint?.ink ?: getColor(R.color.muted))) }
        row.addView(task, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (isSnoozed) row.addView(words("Snoozed", 12f, getColor(R.color.muted)).apply { setPadding(ui.dp(8), 0, 0, 0) })
        return row
    }

    /** What needs doing (or, from the settings button, everything with its state). */
    private fun setupCard(store: Store, vault: Vault?, notify: Boolean, exact: Boolean): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(12))
            background = ui.round(R.color.card, 18)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = ui.dp(12) }
        }
        fun item(name: String, state: String, ok: Boolean, action: String?, run: () -> Unit) {
            val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; minimumHeight = ui.dp(52) }
            val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            words.addView(TextView(this).apply { text = name; textSize = 15f; setTextColor(getColor(R.color.text)) })
            words.addView(TextView(this).apply { text = state; textSize = 13f; setTextColor(getColor(if (ok) R.color.okText else R.color.warnText)) })
            r.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (action != null) r.addView(ui.button(action, primary = !ok, onClick = run))
            card.addView(r)
        }
        item("Vault folder", vault?.name ?: "Not chosen", vault != null, if (vault == null) "Choose" else "Change") { choose() }
        item("Praxis folder", store.folder, true, "Change") { changeFolder(store) }
        item("Notifications", if (notify) "Allowed" else "Not allowed", notify, if (notify) null else "Allow") { allowNotifications() }
        if (Build.VERSION.SDK_INT >= 31) {
            item("Alarms on time", if (exact) "Allowed" else "Not allowed: reminders may be late", exact, if (exact) null else "Allow") {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            }
        }
        item("Reminders note", if (store.readOk) store.status else store.status, store.readOk, null) {}
        if (store.widgets.length() > 0) {
            val (state, ok) = Lists.status(store, Extras(store.extras).clock12)
            item("Lists", state, ok, null) {}
        }
        card.addView(ui.text("On the computer: Settings → Praxis → Tasks and dates → \"Reminders note for the phone app\". Add the + and list widgets from your home screen's widget menu.", muted = true))
        return card
    }

    /** The Praxis folder's name, for vaults where it was changed in Praxis's settings (0.2.1). */
    private fun changeFolder(store: Store) {
        val box = EditText(this).apply { setText(store.folder); setSingleLine(); ui.field(this) }
        val holder = FrameLayout(this).apply { setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0); addView(box) }
        AlertDialog.Builder(this)
            .setTitle("Praxis folder")
            .setMessage("The same as in Praxis's settings, under General. Leave it as Praxis if you haven't changed it there.")
            .setView(holder)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val folder = InboxFiles.cleanFolder(box.text.toString())
                if (folder == null) Toast.makeText(this, "A folder can't have that name.", Toast.LENGTH_LONG).show()
                else {
                    store.folder = folder
                    read()
                }
            }
            .show()
    }

    private fun choose() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
        ), pickFolder)
    }

    private fun allowNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        } else {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        draw()
    }

    @Deprecated("Activity result API kept simple: one folder pick")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != pickFolder || resultCode != RESULT_OK || uri == null) return
        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        Store(this).vaultUri = uri
        read()
    }
}
