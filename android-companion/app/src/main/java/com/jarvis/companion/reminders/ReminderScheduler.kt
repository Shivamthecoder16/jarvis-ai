package com.jarvis.companion.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class ScheduledReminder(
    val id: Int,
    val message: String,
    val triggerAtMs: Long,
    val displayTime: String
)

/**
 * Pure-Kotlin friendly natural-language reminder parser & AlarmManager scheduler.
 * Zero paid services, 100% local on-device.
 */
object ReminderScheduler {

    fun parseAndSchedule(context: Context, rawText: String): ScheduledReminder? {
        val text = rawText.trim()
        val low = text.lowercase()
            .replace(Regex("^(?:(?:hey|hi|ok|okay)\\s+)?jarvis[,\\s]+"), "")
            .replace(Regex("^(?:please\\s+|can you\\s+|could you\\s+)+"), "")
            .trim()

        // 1. "remind me in <N> <second/minute/hour>(s) to <message>"
        val relMatch = Regex(
            "^remind\\s+me\\s+in\\s+(\\d+)\\s+(second|seconds|sec|secs|minute|minutes|min|mins|hour|hours|hr|hrs)(?:\\s+(?:to|about|that))?\\s+(.+)$"
        ).find(low)
        if (relMatch != null) {
            val amount = relMatch.groupValues[1].toLongOrNull() ?: return null
            val unit = relMatch.groupValues[2]
            val msg = relMatch.groupValues[3].trim().replaceFirstChar { it.uppercase() }
            val millis = when {
                unit.startsWith("sec") -> amount * 1000L
                unit.startsWith("min") -> amount * 60_000L
                else -> amount * 3_600_000L
            }
            if (millis < 1000L) return null
            return scheduleAt(context, msg, System.currentTimeMillis() + millis)
        }

        // 2. "remind me at <H>(:<MM>)? (am|pm)? to <message>"
        val absMatch = Regex(
            "^remind\\s+me\\s+at\\s+(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?(?:\\s+(?:to|about|that))?\\s+(.+)$"
        ).find(low)
        if (absMatch != null) {
            var hour = absMatch.groupValues[1].toIntOrNull() ?: return null
            val minute = absMatch.groupValues[2].toIntOrNull() ?: 0
            val ampm = absMatch.groupValues[3]
            val msg = absMatch.groupValues[4].trim().replaceFirstChar { it.uppercase() }
            if (ampm == "pm" && hour in 1..11) hour += 12
            if (ampm == "am" && hour == 12) hour = 0
            if (hour !in 0..23 || minute !in 0..59) return null

            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) {
                    add(Calendar.DAY_OF_YEAR, 1)
                }
            }
            return scheduleAt(context, msg, cal.timeInMillis)
        }

        return null
    }

    fun scheduleAt(context: Context, message: String, triggerAtMs: Long): ScheduledReminder {
        val id = ((System.currentTimeMillis() xor message.hashCode().toLong()) and 0x7FFFFFFF).toInt()
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra(ReminderReceiver.EXTRA_MESSAGE, message)
            putExtra(ReminderReceiver.EXTRA_ID, id)
        }
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pending = PendingIntent.getBroadcast(context, id, intent, piFlags)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        // Use inexact setAndAllowWhileIdle so it never crashes on Android 12–14 without SCHEDULE_EXACT_ALARM
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pending)

        val fmt = SimpleDateFormat("EEE, h:mm a", Locale.getDefault())
        return ScheduledReminder(
            id = id,
            message = message,
            triggerAtMs = triggerAtMs,
            displayTime = fmt.format(Date(triggerAtMs))
        )
    }
}
