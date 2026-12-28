package com.ptachlasp.praxis.companion

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import com.ptachlasp.praxis.companion.core.InboxFiles
import com.ptachlasp.praxis.companion.core.Moments
import com.ptachlasp.praxis.companion.core.Reminder
import org.json.JSONObject

/**
 * Quick Task: a page running Praxis's own code (assets/quickadd.*), shown as a card in the middle of
 * the screen. "Add" leaves the task in the vault's `Praxis/inbox/` for Praxis to put in that day's
 * daily note, and sets its reminders here.
 */
class QuickAddActivity : Activity() {
    private lateinit var web: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        web = WebView(this).apply {
            setBackgroundColor(0)
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    view.requestFocus()
                    view.evaluateJavascript("document.getElementById('text').focus()", null)
                }
            }
            addJavascriptInterface(Bridge(), "Android")
        }
        // 0.1.2: the page sits in a frame that the keyboard's height is taken from, so the page itself
        // gets shorter and its card stays in the middle of what's left (a WebView ignores its own padding).
        val frame = FrameLayout(this)
        frame.addView(web, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(frame)
        Insets.pad(frame, keyboard = true)
        web.loadUrl("file:///android_asset/quickadd.html")
    }

    inner class Bridge {
        @JavascriptInterface
        fun data(): String = Store(this@QuickAddActivity).extras

        @JavascriptInterface
        fun today(): String = Moments.today(System.currentTimeMillis())

        @JavascriptInterface
        fun close() = runOnUiThread { finish() }

        /** Returns "" when the task is saved, or a message to show. */
        @JavascriptInterface
        fun add(json: String): String {
            val ctx = this@QuickAddActivity
            val vault = Vault.of(ctx) ?: return "Choose your vault folder in the app first."
            val o = runCatching { JSONObject(json) }.getOrNull() ?: return "Something went wrong."
            val line = o.optString("line")
            val added = o.optString("added").ifEmpty { Moments.today(System.currentTimeMillis()) }
            val title = o.optString("title")
            if (!line.startsWith("- [")) return "Something went wrong."
            val id = InboxFiles.newId("pxa")
            val fileName = "task-$id.md"
            if (!vault.create(InboxFiles.inbox(Store(this@QuickAddActivity).folder), fileName, InboxFiles.task(id, added, line))) {
                return "Couldn't save it in the vault folder. Choose the folder again in the app."
            }
            val rems = o.optJSONArray("reminders")
            if (rems != null && rems.length() > 0) {
                val store = Store(ctx)
                val start = o.optString("start").ifEmpty { null }
                val project = o.optString("project").ifEmpty { null }
                val new = (0 until rems.length()).mapNotNull { i ->
                    val w = rems.getJSONObject(i).optString("when")
                    if (Moments.toMillis(w) == null) null
                    else Reminder("local|$id|$w", w, title, project = project, start = start, block = id, inboxFile = fileName)
                }
                store.local = store.local + new
                Sync.apply(ctx)
            }
            ListsWorker.now(ctx) // it may belong in a list
            return ""
        }
    }
}
