package com.arenote.app

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateUtils
import androidx.compose.runtime.mutableStateMapOf
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.text.DateFormat
import java.util.Date

const val REMINDER_CHANNEL_ID = "arenote_reminders"
const val EXTRA_OPEN_NOTE_ID = "open_note_id"
const val EXTRA_OPEN_NOTE_CHECK = "open_note_check"
const val EXTRA_REMINDER_NOTE_ID = "reminder_note_id"

/**
 * Local reminder storage and scheduling built exclusively on Android APIs.
 * Zero Firebase, backend, internet, or Room schema changes.
 */
class ReminderManager(private val context: Context) {
    private val prefs = context.getSharedPreferences("arenote_reminders", Context.MODE_PRIVATE)
    val reminders = mutableStateMapOf<Long, ReminderRecord>().apply {
        putAll(loadAll())
    }

    init {
        ensureChannel(context)
    }

    private fun loadAll(): Map<Long, ReminderRecord> {
        val out = mutableMapOf<Long, ReminderRecord>()
        prefs.all.forEach { (k, v) ->
            val id = k.toLongOrNull() ?: return@forEach
            val decoded = decodeReminder(id, v as? String) ?: return@forEach
            out[id] = decoded
        }
        return out
    }

    fun get(noteId: Long): ReminderRecord? = reminders[noteId]

    fun setReminder(noteId: Long, timeMillis: Long, title: String, isChecklist: Boolean) {
        val record = ReminderRecord(noteId, timeMillis, title, isChecklist, done = false)
        reminders[noteId] = record
        prefs.edit().putString(noteId.toString(), encodeReminder(record)).apply()
        val appPrefs = (context.applicationContext as? App)?.prefs
        if (appPrefs?.notificationsEnabled != false) {
            scheduleAlarm(context, record)
        }
    }

    fun updateTitle(noteId: Long, title: String, isChecklist: Boolean) {
        val existing = reminders[noteId] ?: return
        if (existing.title == title && existing.isChecklist == isChecklist) return
        val updated = existing.copy(title = title, isChecklist = isChecklist)
        reminders[noteId] = updated
        prefs.edit().putString(noteId.toString(), encodeReminder(updated)).apply()
        if (shouldScheduleReminder(updated, System.currentTimeMillis())) {
            val appPrefs = (context.applicationContext as? App)?.prefs
            if (appPrefs?.notificationsEnabled != false) {
                scheduleAlarm(context, updated)
            }
        }
    }

    fun markDone(noteId: Long) {
        val existing = reminders[noteId] ?: return
        val updated = existing.copy(done = true)
        reminders[noteId] = updated
        prefs.edit().putString(noteId.toString(), encodeReminder(updated)).apply()
        cancelAlarm(context, noteId)
    }

    fun removeReminder(noteId: Long) {
        reminders.remove(noteId)
        prefs.edit().remove(noteId.toString()).apply()
        cancelAlarm(context, noteId)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(notificationIdFor(noteId))
    }

    fun rescheduleAll(notificationsEnabled: Boolean) {
        val now = System.currentTimeMillis()
        loadAll().values.forEach { record ->
            reminders[record.noteId] = record
            if (notificationsEnabled && shouldScheduleReminder(record, now)) {
                scheduleAlarm(context, record)
            } else {
                cancelAlarm(context, record.noteId)
            }
        }
    }

    companion object {
        fun ensureChannel(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(REMINDER_CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    REMINDER_CHANNEL_ID,
                    "Note Reminders",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Local reminders for your Arenote notes"
                    enableVibration(true)
                }
                nm.createNotificationChannel(channel)
            }
        }

        fun hasNotificationPermission(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
            return ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        }

        fun notificationIdFor(noteId: Long): Int = (noteId xor (noteId ushr 32)).toInt()

        fun scheduleAlarm(context: Context, record: ReminderRecord) {
            val now = System.currentTimeMillis()
            if (!shouldScheduleReminder(record, now)) {
                cancelAlarm(context, record.noteId)
                return
            }
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = alarmPendingIntent(context, record.noteId)
            runCatching {
                val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    am.canScheduleExactAlarms()
                } else {
                    true
                }
                if (canExact) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, record.timeMillis, pi)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, record.timeMillis, pi)
                }
            }.onFailure {
                // Safe fallback if OS restricts exact alarms
                runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, record.timeMillis, pi) }
            }
        }

        fun cancelAlarm(context: Context, noteId: Long) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, ReminderReceiver::class.java).apply {
                putExtra(EXTRA_REMINDER_NOTE_ID, noteId)
            }
            val pi = PendingIntent.getBroadcast(
                context,
                notificationIdFor(noteId),
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) {
                am.cancel(pi)
                pi.cancel()
            }
        }

        private fun alarmPendingIntent(context: Context, noteId: Long): PendingIntent {
            val intent = Intent(context, ReminderReceiver::class.java).apply {
                putExtra(EXTRA_REMINDER_NOTE_ID, noteId)
            }
            return PendingIntent.getBroadcast(
                context,
                notificationIdFor(noteId),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun formatReminderTime(context: Context, timeMillis: Long): String {
            return if (DateUtils.isToday(timeMillis)) {
                "Today, ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(timeMillis))}"
            } else {
                DateUtils.formatDateTime(
                    context,
                    timeMillis,
                    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME
                )
            }
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val noteId = intent.getLongExtra(EXTRA_REMINDER_NOTE_ID, -1L)
        if (noteId <= 0L) return

        val appPrefs = context.getSharedPreferences("arenote_prefs", Context.MODE_PRIVATE)
        if (!appPrefs.getBoolean("notifications_enabled", true)) return
        if (!ReminderManager.hasNotificationPermission(context)) return

        val remPrefs = context.getSharedPreferences("arenote_reminders", Context.MODE_PRIVATE)
        val record = decodeReminder(noteId, remPrefs.getString(noteId.toString(), null)) ?: return
        if (record.done) return

        // Mark reminder completed so it won't re-fire after reboot
        remPrefs.edit().putString(noteId.toString(), encodeReminder(record.copy(done = true))).apply()

        val app = context.applicationContext as? App
        app?.reminders?.reminders?.set(noteId, record.copy(done = true))

        ReminderManager.ensureChannel(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_NOTE_ID, noteId)
            putExtra(EXTRA_OPEN_NOTE_CHECK, record.isChecklist)
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            ReminderManager.notificationIdFor(noteId),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val displayTitle = record.title.ifBlank { "Arenote reminder" }
        val notification = NotificationCompat.Builder(context, REMINDER_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(displayTitle)
            .setContentText("Tap to open this note in Arenote")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.notify(ReminderManager.notificationIdFor(noteId), notification)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return
        val appPrefs = context.getSharedPreferences("arenote_prefs", Context.MODE_PRIVATE)
        val enabled = appPrefs.getBoolean("notifications_enabled", true)
        val manager = ReminderManager(context.applicationContext)
        manager.rescheduleAll(enabled)
    }
}
