package com.ptachlasp.praxis.companion

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.ptachlasp.praxis.companion.core.Reminder

/** Alarms, one per reminder. Each is told apart by its data URI, so ids never clash. */
object Alarms {
    const val EXTRA = "reminder"

    private fun intent(context: Context, id: String) =
        Intent(context, AlarmReceiver::class.java).setData(Uri.parse("praxis-reminder:" + Uri.encode(id)))

    fun canExact(context: Context): Boolean {
        val am = context.getSystemService(AlarmManager::class.java)
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
    }

    fun set(context: Context, r: Reminder, at: Long) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            context, 0, intent(context, r.id).putExtra(EXTRA, r.toJson().toString()),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (canExact(context)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    fun cancel(context: Context, id: String) {
        val pi = PendingIntent.getBroadcast(
            context, 0, intent(context, id),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        context.getSystemService(AlarmManager::class.java).cancel(pi)
        pi.cancel()
    }
}
