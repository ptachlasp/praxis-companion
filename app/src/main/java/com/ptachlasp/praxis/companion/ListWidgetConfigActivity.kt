package com.ptachlasp.praxis.companion

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.ptachlasp.praxis.companion.core.InboxFiles
import org.json.JSONObject
import kotlin.concurrent.thread

/** Sets up (or changes) a home-screen list: a title and a Praxis query. */
class ListWidgetConfigActivity : Activity() {
    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()
        val have = ListWidget.config(this, appWidgetId)
        val ui = Ui(this)
        val body = ui.page(this)
        body.addView(ui.title("Praxis list"))
        body.addView(ui.text("Shows the tasks a Praxis query finds, as in a praxis block. This phone runs it on the notes it has. Changes made on a computer show once Obsidian has synced them here, which it does while it's open.", muted = true))
        body.addView(ui.label("Title"))
        val title = EditText(this).apply {
            setText(have?.optString("title") ?: "Today")
            setSingleLine()
            ui.field(this)
        }
        body.addView(title)
        body.addView(ui.label("Query"))
        val query = EditText(this).apply {
            setText(have?.optString("query") ?: "not done\nhappens today")
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            minLines = 4
            gravity = Gravity.TOP
            typeface = Typeface.MONOSPACE
            ui.field(this)
        }
        body.addView(query)
        body.addView(ui.text("For example: not done · happens today · happens this week · +Short · has reminder · sort by time · group by project · group by priority", muted = true))
        val row = LinearLayout(this).apply { gravity = Gravity.END }
        row.addView(ui.button("Cancel", primary = false) { finish() })
        row.addView(ui.button("Save", primary = true) { save(title.text.toString().trim(), query.text.toString().trim()) })
        body.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(16) })
    }

    private fun save(title: String, query: String) {
        if (query.isEmpty()) return
        val store = Store(this)
        val all = store.widgets
        val id = all.optJSONObject(appWidgetId.toString())?.optString("id")?.ifEmpty { null } ?: InboxFiles.newId("w")
        all.put(appWidgetId.toString(), JSONObject().put("id", id).put("title", title).put("query", query))
        store.widgets = all
        // 0.1.2: a save that fails says so (before, it failed silently and looked like a slow sync).
        // The file is for Praxis, whose results are used if this phone can't run the query (0.3.0).
        val app = applicationContext
        thread {
            val ok = Vault.of(app)?.put(InboxFiles.widgets(store.folder), "$id.md", InboxFiles.widget(id, title, query)) == true
            Handler(Looper.getMainLooper()).post {
                if (!ok) Toast.makeText(app, "Couldn't save the list's query in the vault folder. Choose the folder again in the app.", Toast.LENGTH_LONG).show()
            }
        }
        ListsWorker.now(app)
        ListWidget.update(this, AppWidgetManager.getInstance(this), appWidgetId)
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        finish()
    }
}

/** Small helpers for the app's plain screens. */
class Ui(private val a: Activity) {
    fun dp(n: Int) = (n * a.resources.displayMetrics.density).toInt()

    val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    /** A plain surface with round corners (0.2.0: tones a shade apart, no borders). */
    fun round(colour: Int, radius: Int) = GradientDrawable().apply { cornerRadius = dp(radius).toFloat(); setColor(a.getColor(colour)) }

    /** The same for something to tap: it ripples. `colour` is a colour, not a resource. */
    fun pressable(colour: Int, radius: Int): RippleDrawable {
        val shape = { c: Int -> GradientDrawable().apply { cornerRadius = dp(radius).toFloat(); setColor(c) } }
        return RippleDrawable(ColorStateList.valueOf(a.getColor(R.color.ripple)), shape(colour), shape(-1))
    }

    /** A scrolling page that keeps clear of the status and navigation bars. */
    fun page(activity: Activity): LinearLayout {
        val scroll = android.widget.ScrollView(activity)
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(24))
        }
        scroll.addView(body)
        Insets.pad(scroll)
        activity.setContentView(scroll)
        return body
    }

    fun title(s: String) = TextView(a).apply {
        text = s
        textSize = 24f
        typeface = medium
        setTextColor(a.getColor(R.color.text))
        setPadding(0, dp(8), 0, dp(8))
    }

    fun label(s: String) = TextView(a).apply {
        text = s
        textSize = 13f
        setTextColor(a.getColor(R.color.muted))
        setPadding(0, dp(16), 0, dp(6))
    }

    fun text(s: String, muted: Boolean = false) = TextView(a).apply {
        text = s
        textSize = 15f
        setTextColor(a.getColor(if (muted) R.color.muted else R.color.text))
        setLineSpacing(0f, 1.2f)
        setPadding(0, dp(4), 0, dp(4))
    }

    fun field(e: EditText) {
        e.setBackgroundResource(R.drawable.field)
        e.setPadding(dp(12), dp(10), dp(12), dp(10))
        e.setTextColor(a.getColor(R.color.text))
        e.textSize = 16f
    }

    fun button(s: String, primary: Boolean, onClick: () -> Unit) = Button(a, null, 0, if (primary) R.style.Praxis_Button_Primary else R.style.Praxis_Button).apply {
        text = s
        isAllCaps = false
        if (primary) { backgroundTintList = null; background = pressable(a.getColor(R.color.accent), 12); setPadding(dp(18), 0, dp(18), 0) }
        minHeight = dp(44)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)).apply { marginStart = dp(8) }
    }
}
