package com.ptachlasp.praxis.companion

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.ptachlasp.praxis.companion.core.Extras
import com.ptachlasp.praxis.companion.core.Moments
import org.json.JSONObject

/** The rows of a home-screen list: group headings, then tasks. */
class ListWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        Factory(applicationContext, intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0))

    private class Factory(val context: Context, val appWidgetId: Int) : RemoteViewsFactory {
        private var rows: List<Pair<String?, JSONObject?>> = emptyList()

        override fun onCreate() {}
        override fun onDestroy() {}
        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount() = 2
        override fun getItemId(position: Int) = position.toLong()
        override fun hasStableIds() = false
        override fun getCount() = rows.size

        private var extras = Extras("{}")
        private var colours = WidgetColours(context)

        override fun onDataSetChanged() {
            extras = Extras(Store(context).extras)
            colours = WidgetColours(context)
            val res = ListWidget.result(context, appWidgetId) ?: run { rows = emptyList(); return }
            val ticked = Store(context).tickedRows
            val out = mutableListOf<Pair<String?, JSONObject?>>()
            val groups = res.optJSONArray("groups") ?: return run { rows = emptyList() }
            for (g in 0 until groups.length()) {
                val grp = groups.getJSONObject(g)
                val list = grp.optJSONArray("rows") ?: continue
                val items = (0 until list.length()).map { list.getJSONObject(it) }.filter { ListWidget.rowKey(it) !in ticked && !it.optBoolean("done") }
                if (items.isEmpty()) continue
                grp.optString("heading").ifEmpty { null }?.let { out += it to null }
                items.forEach { out += null to it }
            }
            rows = out
        }

        override fun getViewAt(position: Int): RemoteViews {
            val (heading, row) = rows.getOrNull(position) ?: return RemoteViews(context.packageName, R.layout.widget_list_heading)
            if (row == null) {
                return RemoteViews(context.packageName, R.layout.widget_list_heading).apply { setTextViewText(R.id.heading, heading) }
            }
            val v = RemoteViews(context.packageName, R.layout.widget_list_row)
            v.setTextViewText(R.id.rowTitle, row.optString("title"))
            val now = System.currentTimeMillis()
            val date = row.optString("date")
            val meta = when {
                date.isNotEmpty() -> {
                    val time = row.optString("time")
                    Moments.describe(if (time.isNotEmpty()) "$date $time" else date, now, extras.clock12)
                }
                row.optString("deadline").isNotEmpty() -> "Due " + Moments.describe(row.optString("deadline"), now, extras.clock12)
                else -> ""
            }
            v.setTextViewText(R.id.rowMeta, meta)
            v.setViewVisibility(R.id.rowMeta, if (meta.isEmpty()) View.GONE else View.VISIBLE)
            colours.text(v, R.id.rowMeta, if (row.optBoolean("overdue")) R.color.wLate else R.color.wMuted)
            // 0.2.0: the row in its project's colour, with the project's full name (a pill with the short name before).
            val project = row.optString("project")
            v.setTextViewText(R.id.rowProject, if (project.isEmpty()) "" else extras.projectName(project))
            colours.row(v, R.id.rowTint, R.id.rowProject, if (project.isEmpty()) null else Colours.of(row.optString("colour")))
            val bars = when (row.optInt("priority")) {
                1 -> R.drawable.w_priority_high
                2 -> R.drawable.w_priority_medium
                3 -> R.drawable.w_priority_low
                else -> 0
            }
            if (bars != 0) {
                v.setImageViewResource(R.id.rowPriority, bars)
                v.setContentDescription(R.id.rowPriority, listOf("High", "Medium", "Low")[row.optInt("priority") - 1] + " priority")
            }
            v.setViewVisibility(R.id.rowPriority, if (bars == 0) View.GONE else View.VISIBLE)
            v.setViewVisibility(R.id.rowMetaLine, if (meta.isEmpty() && project.isEmpty() && bars == 0) View.GONE else View.VISIBLE)
            v.setOnClickFillInIntent(R.id.rowTick, Intent().putExtra(ListWidget.EXTRA_ROW, row.toString()))
            v.setOnClickFillInIntent(R.id.rowText, Intent().putExtra(ListWidget.EXTRA_ROW, row.toString()).putExtra(ListWidget.OPEN, true))
            return v
        }
    }
}
