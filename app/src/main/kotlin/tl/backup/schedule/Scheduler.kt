package tl.backup.schedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.util.Calendar

object Scheduler {
    const val ACTION_RUN = "tl.backup.schedule.RUN"
    const val EXTRA_ID = "id"
    private const val ALL_DAYS = ScheduleItem.ALL_DAYS
    private val DAYS = arrayOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

    fun pending(context: Context, id: Int): PendingIntent {
        val intent = Intent(ACTION_RUN)
        intent.setClass(context, ScheduleReceiver::class.java)
        intent.putExtra(EXTRA_ID, id)
        return PendingIntent.getBroadcast(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun arm(context: Context, item: ScheduleItem) {
        val app = context.applicationContext
        val alarm = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarm.cancel(pending(app, item.id))

        val workName = "backup_work_${item.id}"
        if (item.enabled && item.periodMin > 0) {
            val constraints = androidx.work.Constraints.Builder()
                .setRequiredNetworkType(androidx.work.NetworkType.NOT_REQUIRED)
                .build()
            val data = androidx.work.workDataOf(
                "target" to item.target,
                "type" to item.type
            )
            val intervalMinutes = item.periodMin.toLong().coerceAtLeast(15L)
            val periodicWork = androidx.work.PeriodicWorkRequestBuilder<BackupWorker>(
                intervalMinutes, java.util.concurrent.TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .setInputData(data)
                .build()
            androidx.work.WorkManager.getInstance(app).enqueueUniquePeriodicWork(
                workName,
                androidx.work.ExistingPeriodicWorkPolicy.UPDATE,
                periodicWork
            )
        } else {
            androidx.work.WorkManager.getInstance(app).cancelUniqueWork(workName)
        }

        if (!item.enabled) return
        val now = System.currentTimeMillis()
        val trigger = when {
            item.periodMin > 0 && item.winStart >= 0 -> nextWindowTrigger(
                item.anchor,
                item.periodMin,
                item.winStart,
                item.winEnd,
                now
            )
            item.periodMin > 0 -> nextPeriodTrigger(item.anchor, item.periodMin, now)
            else -> nextTrigger(item.hour, item.min, item.days, now)
        }
        if (trigger > 0L) {
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending(app, item.id))
        }
    }

    fun cancel(context: Context, id: Int) {
        val app = context.applicationContext
        val alarm = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarm.cancel(pending(app, id))
        androidx.work.WorkManager.getInstance(app).cancelUniqueWork("backup_work_$id")
    }

    fun cancelAll(context: Context) {
        val app = context.applicationContext
        val alarm = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val limit = ScheduleStore.nextId(app) + 2
        for (id in 0..limit) {
            alarm.cancel(pending(app, id))
            androidx.work.WorkManager.getInstance(app).cancelUniqueWork("backup_work_$id")
        }
    }

    fun rearmAll(context: Context) {
        val app = context.applicationContext
        cancelAll(app)
        ScheduleStore.load(app).filter { it.enabled }.forEach { arm(app, it) }
    }

    fun nextTrigger(hour: Int, minute: Int, days: Int, now: Long): Long {
        val calendar = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        for (i in 0..7) {
            val bit = 1 shl (calendar.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY)
            if (days and bit != 0 && calendar.timeInMillis > now) return calendar.timeInMillis
            calendar.add(Calendar.DAY_OF_YEAR, 1)
        }
        return -1L
    }

    fun nextPeriodTrigger(anchor: Long, periodMin: Int, now: Long): Long {
        if (periodMin <= 0) return -1L
        val interval = periodMin * 60_000L
        val base = if (anchor > 0L) anchor else now
        if (base > now) return base
        val count = (now - base) / interval + 1L
        return base + count * interval
    }

    fun nextWindowTrigger(anchor: Long, periodMin: Int, start: Int, end: Int, now: Long): Long {
        if (periodMin <= 0 || start < 0 || end < 0) return nextPeriodTrigger(anchor, periodMin, now)
        val interval = periodMin * 60_000L
        var candidate = nextPeriodTrigger(anchor, periodMin, now)
        val limit = now + 8L * 24L * 60L * 60L * 1000L
        while (candidate > 0L && candidate <= limit) {
            val calendar = Calendar.getInstance().apply { timeInMillis = candidate }
            val minuteOfDay = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
            if (withinWindow(minuteOfDay, start, end)) return candidate
            candidate += interval
        }
        return -1L
    }

    fun withinWindow(minuteOfDay: Int, start: Int, end: Int): Boolean {
        if (start < 0 || end < 0 || start == end) return true
        return if (start < end) {
            minuteOfDay >= start && minuteOfDay < end
        } else {
            minuteOfDay >= start || minuteOfDay < end
        }
    }

    fun hhmm(minutes: Int): String =
        String.format(java.util.Locale.getDefault(), "%02d:%02d", minutes / 60, minutes % 60)

    fun periodText(minutes: Int): String = when {
        minutes <= 0 -> ""
        minutes < 60 || minutes % 60 != 0 -> "$minutes minutes"
        minutes == 60 -> "hour"
        else -> "${minutes / 60} hours"
    }

    fun describe(item: ScheduleItem): String {
        val what = if (item.type == ScheduleItem.TYPE_RESTORE) {
            "Restore: ${item.target}"
        } else {
            "Backup"
        }
        val whenText = if (item.periodMin > 0) {
            "every ${periodText(item.periodMin)}"
        } else {
            hhmm(item.hour * 60 + item.min)
        }
        val dayText = if (item.days == ALL_DAYS) {
            "Every day"
        } else {
            DAYS.filterIndexed { index, _ -> item.days and (1 shl index) != 0 }
                .joinToString(", ")
                .ifEmpty { "Never" }
        }
        val windowText = if (item.winStart >= 0 && item.winEnd >= 0) {
            "  -  ${hhmm(item.winStart)} to ${hhmm(item.winEnd)}"
        } else {
            ""
        }
        val nameText = if (item.type == ScheduleItem.TYPE_BACKUP && item.target.isNotEmpty()) {
            "  -  ${Automation.backupTargetLabel(item.target)}"
        } else {
            ""
        }
        return "$what  -  $whenText  -  $dayText$windowText$nameText"
    }
}
