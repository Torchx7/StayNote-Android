package com.example.staynote

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray

/** Keeps phone alarms in step with the reminders saved in the web app. */
object ReminderScheduler {

    const val CHANNEL = "reminders"
    private const val PREFS = "staynote_prefs"

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                val channel = NotificationChannel(
                    CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH
                )
                channel.description = "StayNote reminders"
                nm.createNotificationChannel(channel)
            }
        }
    }

    fun save(ctx: Context, json: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("reminders", json).apply()
    }

    fun scheduleAll(ctx: Context) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        // 1. cancel the alarms set last time
        val old = prefs.getStringSet("codes", emptySet()) ?: emptySet()
        for (c in old) {
            val code = c.toIntOrNull() ?: continue
            val existing = PendingIntent.getBroadcast(
                ctx, code, Intent(ctx, ReminderReceiver::class.java),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (existing != null) {
                am.cancel(existing)
                existing.cancel()
            }
        }

        // 2. set alarms for the reminders that are still in the future
        val list = try {
            JSONArray(prefs.getString("reminders", "[]"))
        } catch (e: Exception) {
            JSONArray()
        }
        val codes = HashSet<String>()
        val now = System.currentTimeMillis()
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val at = o.optLong("at")
            if (at <= now) continue
            val code = o.optString("id").hashCode()
            val intent = Intent(ctx, ReminderReceiver::class.java)
                .putExtra("nid", o.optString("nid"))
                .putExtra("title", o.optString("title"))
                .putExtra("body", o.optString("body"))
                .putExtra("code", code)
            val pi = PendingIntent.getBroadcast(
                ctx, code, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            try {
                if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                } else {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                }
            } catch (e: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
            codes.add(code.toString())
        }
        prefs.edit().putStringSet("codes", codes).apply()
    }
}
