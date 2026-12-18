package dev.dotsuite.ghostboard

import androidx.core.content.edit
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** The schedule is private to the app. Only opaque IDs, UTC seconds and delivery stages are stored. */
internal object TokenReminders {
    const val DAY = 86400L
    private const val CHANNEL = "token_expiry"
    private const val NOTICE = 24
    private val code = Regex("""DGB1:([0-9A-F]{32}):([1-9][0-9]{0,11})""")
    fun parse(text: String): Pair<String, Long>? {
        val match = code.matchEntire(text.trim()) ?: return null
        val seconds = match.groupValues[2].toLong()
        return if (seconds <= 253402300799L) match.groupValues[1] to seconds else null
    }

    private fun prefs(c: Context) = c.getSharedPreferences("token_reminders_v1", Context.MODE_PRIVATE)
    fun laptop(c: Context): Map<String, Long> = prefs(c).all.filterKeys { it.startsWith("pc:") }
        .mapValues { (_, v) -> (v as String).substringBefore(':').toLong() }

    @Synchronized fun updateLocal(c: Context, dates: Map<String, Long?>, replace: Boolean) {
        val changes = dates.mapKeys { "local:" + it.key }.toMutableMap()
        if (replace) prefs(c).all.keys.filter { it.startsWith("local:") && it !in changes }
            .forEach { changes[it] = null }
        update(c, changes)
    }

    @Synchronized fun updateLaptop(c: Context, id: String, seconds: Long?) {
        update(c, mapOf("pc:$id" to seconds))
    }

    private fun update(c: Context, changes: Map<String, Long?>) {
        val p = prefs(c)
        val edit = p.edit()
        var changed = false
        for ((id, value) in changes) {
            if (p.getString(id, null)?.substringBefore(':')?.toLong() == value) continue
            if (value == null) edit.remove(id) else edit.putString(id, "$value:0")
            changed = true
        }
        if (changed) {
            edit.apply()
            c.getSystemService(NotificationManager::class.java).cancel(NOTICE)
        }
        check(c)
    }

    @Synchronized fun check(c: Context) {
        val now = System.currentTimeMillis() / 1000
        val p = prefs(c)
        val due = mutableMapOf<String, String>()
        var next = Long.MAX_VALUE
        var expired = false
        for ((id, raw) in p.all) {
            val (at, sent) = (raw as String).split(':').map(String::toLong)
            val phase = when { now >= at -> 2L; now >= at - DAY -> 1L; else -> 0L }
            if (phase > sent) {
                expired = expired || phase == 2L
                due[id] = "$at:$phase"
            }
            if (now < at - DAY && sent < 1) next = minOf(next, at - DAY)
            else if (now < at && sent < 2) next = minOf(next, at)
        }
        val nm = c.getSystemService(NotificationManager::class.java)
        if (due.isNotEmpty()) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, c.getString(R.string.reminders), NotificationManager.IMPORTANCE_DEFAULT))
            if (nm.areNotificationsEnabled() && nm.getNotificationChannel(CHANNEL).importance != NotificationManager.IMPORTANCE_NONE) {
                val open = PendingIntent.getActivity(c, NOTICE, Intent(c, ReminderActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
                val message = if (expired) R.string.token_expired else R.string.token_soon
                val notice = Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_stat_ghost)
                    .setContentTitle(c.getString(R.string.reminders)).setContentText(c.getString(message))
                    .setVisibility(Notification.VISIBILITY_PUBLIC).setContentIntent(open).setAutoCancel(true).build()
                nm.notify(NOTICE, notice)
                p.edit { due.forEach { (id, state) -> putString(id, state) } }
            }
        }
        val alarm = c.getSystemService(AlarmManager::class.java)
        val tick = PendingIntent.getBroadcast(c, NOTICE, Intent(c, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
        if (next == Long.MAX_VALUE) alarm.cancel(tick)
        else alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next * 1000, tick)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            null, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> TokenReminders.check(context)
        }
    }
}
