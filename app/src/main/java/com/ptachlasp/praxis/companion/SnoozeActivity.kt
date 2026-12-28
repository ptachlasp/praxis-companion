package com.ptachlasp.praxis.companion

import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.ptachlasp.praxis.companion.core.Extras
import com.ptachlasp.praxis.companion.core.Moments
import com.ptachlasp.praxis.companion.core.Reminder
import com.ptachlasp.praxis.companion.core.SnoozeChoices
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * "Snooze…" on a notification (0.2.0): Praxis's own snooze choices, each with when it comes back,
 * then a day and time of your own. The notification stays until one is picked.
 */
class SnoozeActivity : Activity() {
    companion object {
        fun intent(context: Context, r: Reminder): Intent = Intent(context, SnoozeActivity::class.java)
            .setData(Uri.parse("praxis-snooze:" + Uri.encode(r.id)))
            .putExtra(Alarms.EXTRA, r.toJson().toString())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }

    private lateinit var reminder: Reminder
    private lateinit var extras: Extras

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reminder = reminderOf(intent) ?: return finish()
        extras = Extras(Store(this).extras)
        val ui = Ui(this)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ui.round(R.color.card, 20)
            setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(12))
            isClickable = true // a tap on the card isn't a tap outside it
        }
        card.addView(TextView(this).apply {
            text = "Snooze"
            textSize = 18f
            typeface = ui.medium
            setTextColor(getColor(R.color.text))
        })
        card.addView(TextView(this).apply {
            text = listOf(reminder.title, Notify.text(this@SnoozeActivity, reminder)).joinToString(" · ")
            textSize = 13f
            maxLines = 2
            setTextColor(getColor(R.color.muted))
            setPadding(0, ui.dp(2), 0, ui.dp(12))
        })
        val now = System.currentTimeMillis()
        for (c in SnoozeChoices.of(LocalDateTime.now(), extras.remindTime)) {
            card.addView(option(ui, c.label, Moments.describe(c.until, now, extras.clock12), R.color.text) { snooze(c.until) })
        }
        card.addView(option(ui, "Pick a day and time…", "", R.color.accentText) { pick() })

        val scroll = ScrollView(this).apply { addView(card); isVerticalScrollBarEnabled = false }
        val root = FrameLayout(this).apply {
            setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14))
            setOnClickListener { finish() }
            addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        }
        Insets.pad(root)
        setContentView(root)
    }

    private fun option(ui: Ui, label: String, whenText: String, colour: Int, run: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = ui.dp(48)
        setPadding(ui.dp(14), 0, ui.dp(14), 0)
        background = ui.pressable(getColor(R.color.option), 12)
        addView(TextView(this@SnoozeActivity).apply {
            text = label
            textSize = 15f
            setTextColor(getColor(colour))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(TextView(this@SnoozeActivity).apply {
            text = whenText
            textSize = 14f
            setTextColor(getColor(R.color.muted))
        })
        setOnClickListener { run() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = ui.dp(4) }
    }

    /** A day, then a time: the phone's own pickers, starting from tomorrow at the usual time. */
    private fun pick() {
        val start = LocalDate.now().plusDays(1)
        val time = LocalTime.parse(extras.remindTime)
        DatePickerDialog(this, { _, y, m, d ->
            TimePickerDialog(this, { _, hour, minute ->
                val until = "%04d-%02d-%02d %02d:%02d".format(java.util.Locale.ROOT, y, m + 1, d, hour, minute)
                if ((Moments.toMillis(until) ?: 0) <= System.currentTimeMillis()) {
                    Toast.makeText(this, "That time has passed.", Toast.LENGTH_SHORT).show()
                } else {
                    snooze(until)
                }
            }, time.hour, time.minute, !extras.clock12).show()
        }, start.year, start.monthValue - 1, start.dayOfMonth).apply {
            datePicker.minDate = System.currentTimeMillis()
        }.show()
    }

    private fun snooze(until: String) {
        val at = Moments.toMillis(until) ?: return
        Snooze.until(this, reminder, at)
        Toast.makeText(this, "Snoozed until ${Moments.describe(until, System.currentTimeMillis(), extras.clock12)}", Toast.LENGTH_SHORT).show()
        finish()
    }
}

/** Puts a reminder off until a moment: from the notification's 10 min, or the Snooze sheet. */
object Snooze {
    fun until(context: Context, r: Reminder, at: Long) {
        Notify.cancel(context, r)
        val store = Store(context)
        store.snoozed = store.snoozed + (r.id to at)
        store.scheduled = store.scheduled + r.id
        Alarms.set(context, r, at)
    }
}

fun reminderOf(intent: Intent): Reminder? =
    intent.getStringExtra(Alarms.EXTRA)?.let { runCatching { Reminder.fromJson(JSONObject(it)) }.getOrNull() }
