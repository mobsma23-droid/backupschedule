package tl.backup.schedule

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Scheduler.ACTION_RUN) return
        val app = context.applicationContext
        val item = ScheduleStore.find(app, intent.getIntExtra(Scheduler.EXTRA_ID, -1)) ?: return
        if (!item.enabled) return
        Scheduler.arm(app, item)
        val result = goAsync()
        Thread {
            try {
                val message = if (item.type == ScheduleItem.TYPE_RESTORE) {
                    BackupFlow.restoreFlow(app, item.target)
                } else {
                    BackupFlow.backupFor(app, item.target)
                }
                BackupFlow.setLast(app, message)
            } finally {
                result.finish()
            }
        }.start()
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != Intent.ACTION_TIME_CHANGED &&
            action != Intent.ACTION_TIMEZONE_CHANGED
        ) {
            return
        }
        Scheduler.rearmAll(context.applicationContext)
    }
}

class TriggerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val request = Automation.parse(
            app,
            intent.action,
            intent.getStringExtra("profile") ?: Automation.profileFromComponent(intent.component?.className)
        ) ?: return
        if (!Automation.enabled(app)) return
        val result = goAsync()
        Thread {
            try {
                Automation.run(app, request)
            } finally {
                result.finish()
            }
        }.start()
    }
}
