package com.ptachlasp.praxis.companion

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.widget.RemoteViews
import com.ptachlasp.praxis.companion.core.Extras
import com.ptachlasp.praxis.companion.core.InboxFiles
import com.ptachlasp.praxis.companion.core.ListQuery
import com.ptachlasp.praxis.companion.core.Moments
import com.ptachlasp.praxis.companion.core.Reminder
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * A home-screen list (0.1.1): the results of one Praxis query. Since 0.3.0 this phone runs it (Lists.kt).
 * The query is also kept in `Praxis/widgets/<id>.md`, where Praxis runs it and puts the results in the
 * reminders note, for a phone that can't. 0.1.2: the Praxis lockup, a settings button and the phone's
 * own colours. 0.3.0: a refresh button, and when the list was run.
 */
class ListWidget : AppWidgetProvider() {
    companion object {
        const val TICK = "com.ptachlasp.praxis.companion.LIST_TICK"
        const val OPEN = "com.ptachlasp.praxis.companion.LIST_OPEN"
        const val REFRESH = "com.ptachlasp.praxis.companion.LIST_REFRESH"
        const val EXTRA_ROW = "row"

        /** The widget's saved query and its id in the vault. */
        fun config(context: Context, appWidgetId: Int): JSONObject? = Store(context).widgets.optJSONObject(appWidgetId.toString())

        /**
         * Its results: this phone's own, or Praxis's from the note if the phone couldn't run it or
         * hasn't yet. Null if there are none.
         */
        fun result(context: Context, appWidgetId: Int): JSONObject? {
            val cfg = config(context, appWidgetId) ?: return null
            val store = Store(context)
            val id = cfg.optString("id")
            val here = store.lists.optJSONObject(id)?.takeIf { !pending(cfg, it) }?.put(HERE, true)
            val note = runCatching { JSONObject(store.extras).optJSONObject("widgets")?.optJSONObject(id) }.getOrNull()
            return if (here != null && (store.listProblem.isEmpty() || pending(cfg, note))) here else note
        }

        /** Marks results this phone worked out. */
        private const val HERE = "here"

        fun refreshAll(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, ListWidget::class.java))
            for (id in ids) update(context, mgr, id)
            if (ids.isNotEmpty()) mgr.notifyAppWidgetViewDataChanged(ids, R.id.list)
        }

        fun pending(cfg: JSONObject?, res: JSONObject?) = ListQuery.pending(cfg, res)

        fun anyPending(context: Context): Boolean {
            val mgr = AppWidgetManager.getInstance(context)
            return mgr.getAppWidgetIds(ComponentName(context, ListWidget::class.java)).any { pending(config(context, it), result(context, it)) }
        }

        /** How many tasks the list shows: open ones, less any ticked here. */
        fun count(context: Context, res: JSONObject?): Int {
            val groups = res?.optJSONArray("groups") ?: return 0
            val ticked = Store(context).tickedRows
            var n = 0
            for (g in 0 until groups.length()) {
                val rows = groups.getJSONObject(g).optJSONArray("rows") ?: continue
                for (i in 0 until rows.length()) {
                    val r = rows.getJSONObject(i)
                    if (!r.optBoolean("done") && rowKey(r) !in ticked) n++
                }
            }
            return n
        }

        fun update(context: Context, mgr: AppWidgetManager, appWidgetId: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_list)
            val cfg = config(context, appWidgetId)
            val res = result(context, appWidgetId)
            val waiting = pending(cfg, res)
            val name = cfg?.optString("title")?.ifEmpty { null } ?: res?.optString("title")?.ifEmpty { null } ?: "Praxis list"
            // "Today · 3": the count in the muted colour.
            val title = SpannableStringBuilder(name)
            if (res != null && !res.has("error") && !waiting) {
                val from = title.length
                title.append(" · ").append(count(context, res).toString())
                title.setSpan(ForegroundColorSpan(context.getColor(R.color.wMuted)), from, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            views.setTextViewText(R.id.title, title)
            val asOf = res?.optString("asOf").orEmpty()
            val store = Store(context)
            val problem = store.listProblem
            val now = System.currentTimeMillis()
            val today = Moments.today(now)
            val sub = when {
                cfg == null -> "Tap the settings to choose a query"
                waiting && problem.isNotEmpty() -> "$problem Tap to open Obsidian, so Praxis can run it."
                waiting -> "Reading your notes…"
                res!!.has("error") -> "Query problem: " + res.optString("error")
                res.optBoolean(HERE) -> "Run " + Moments.describe(Moments.of(store.listsAt), now, Extras(store.extras).clock12) + " · " + ListQuery.summary(cfg.optString("query"))
                asOf.isNotEmpty() && asOf != today -> "As of " + Moments.describe(asOf, now)
                else -> ListQuery.summary(cfg.optString("query"))
            }
            views.setTextViewText(R.id.subtitle, sub)
            views.setViewVisibility(R.id.subtitle, if (sub.isEmpty()) View.GONE else View.VISIBLE)
            views.setTextColor(R.id.subtitle, context.getColor(if (waiting || res?.has("error") == true) R.color.wAccent else R.color.wMuted))

            // The list, filled by ListWidgetService; taps go through one template.
            val svc = Intent(context, ListWidgetService::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            svc.data = Uri.parse(svc.toUri(Intent.URI_INTENT_SCHEME))
            views.setRemoteAdapter(R.id.list, svc)
            views.setEmptyView(R.id.list, R.id.empty)
            views.setTextViewText(R.id.empty, if (res != null && !res.has("error") && !waiting) "Nothing to show" else "")
            val template = PendingIntent.getBroadcast(
                context, appWidgetId,
                Intent(context, ListWidget::class.java).setAction(TICK).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            views.setPendingIntentTemplate(R.id.list, template)

            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            // Settings (0.1.2): the title and query.
            val settings = Intent(context, ListWidgetConfigActivity::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            views.setOnClickPendingIntent(R.id.settings, PendingIntent.getActivity(context, appWidgetId, settings, flags))
            val again = Intent(context, ListWidget::class.java).setAction(REFRESH).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            views.setOnClickPendingIntent(R.id.refresh, PendingIntent.getBroadcast(context, 30_000 + appWidgetId, again, flags))
            views.setViewVisibility(R.id.refresh, if (cfg == null) View.GONE else View.VISIBLE)
            // The title opens the app (the set-up screen before there's a query); while it waits for
            // Praxis, Obsidian, whose opening on the phone is what syncs the changed query.
            val head = when {
                cfg == null -> settings
                waiting && problem.isNotEmpty() -> Notify.openIntent(context, Reminder("open", Moments.of(System.currentTimeMillis()), ""))
                else -> Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            views.setOnClickPendingIntent(R.id.header, PendingIntent.getActivity(context, 10_000 + appWidgetId, head, flags))
            views.setOnClickPendingIntent(R.id.brand, PendingIntent.getActivity(context, 20_000, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags))
            val add = Intent(context, QuickAddActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            views.setOnClickPendingIntent(R.id.add, PendingIntent.getActivity(context, 0, add, flags))
            mgr.updateAppWidget(appWidgetId, views)
        }

        /** The key a ticked row is remembered by. */
        fun rowKey(row: JSONObject) = "${row.optString("path")}|${row.optInt("line")}|${row.optString("title")}"
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) update(context, manager, id)
        SyncWorker.schedule(context)
        ListsWorker.now(context)
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        val store = Store(context)
        val all = store.widgets
        val gone = ArrayList<String>()
        for (id in ids) all.optJSONObject(id.toString())?.optString("id")?.let { gone.add(it) }
        for (id in ids) all.remove(id.toString())
        store.widgets = all
        // Its query file goes too (the app's own file).
        thread { Vault.of(context)?.let { v -> for (g in gone) v.delete("${InboxFiles.widgets(Store(context).folder)}/$g.md") } }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == REFRESH) {
            val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            val views = RemoteViews(context.packageName, R.layout.widget_list)
            views.setTextViewText(R.id.subtitle, "Refreshing…")
            views.setViewVisibility(R.id.subtitle, View.VISIBLE)
            AppWidgetManager.getInstance(context).partiallyUpdateAppWidget(id, views)
            ListsWorker.now(context) // draws the list again when it's done
            return
        }
        if (intent.action != TICK) return
        val row = intent.getStringExtra(EXTRA_ROW)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return
        if (intent.getBooleanExtra(OPEN, false)) {
            val r = Reminder("open", Moments.of(System.currentTimeMillis()), row.optString("title"), path = row.optString("path"))
            context.startActivity(Notify.openIntent(context, r))
            return
        }
        // Ticked: hide it at once, and tell Praxis through the inbox.
        val store = Store(context)
        val key = rowKey(row)
        store.tick(key)
        refreshAll(context)
        val pending = goAsync()
        thread {
            try {
                if (save(context, row)) store.tickSaved(key)
                // Not saved: it isn't ticked off, so let it show again.
                else store.tickDone(setOf(key))
                ListsWorker.now(context)
                refreshAll(context)
            } finally {
                pending.finish()
            }
        }
    }

    /** Ticks a row off: in its inbox file if Praxis hasn't filed it yet, else through a "done" file for Praxis. */
    private fun save(context: Context, row: JSONObject): Boolean {
        val vault = Vault.of(context) ?: return false
        val inbox = InboxFiles.inbox(Store(context).folder)
        val name = row.optString("inboxFile")
        if (name.isNotEmpty()) {
            val file = vault.find("$inbox/$name")
            val text = file?.let { vault.read(it) }
            val ticked = text?.let { InboxFiles.tickPendingLine(it, Moments.today(System.currentTimeMillis()), row.optInt("line")) }
            if (file != null && ticked != null && vault.write(file, ticked)) return true
            // Filed meanwhile: found by its id. A step has none; the next run shows it from its note.
            if (row.optString("block").isEmpty()) return false
        }
        val r = Reminder(
            "row", Moments.of(System.currentTimeMillis()), row.optString("title"),
            path = row.optString("path"), line = row.optInt("line", -1),
            block = row.optString("block").ifEmpty { null },
        )
        val id = InboxFiles.newId("pxd")
        return vault.create(inbox, "done-$id.md", InboxFiles.done(id, r))
    }
}
