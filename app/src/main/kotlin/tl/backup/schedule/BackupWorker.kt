package tl.backup.schedule

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters

class BackupWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val target = inputData.getString("target") ?: ""
        val type = inputData.getInt("type", ScheduleItem.TYPE_BACKUP)
        val result = if (type == ScheduleItem.TYPE_RESTORE) {
            BackupFlow.restoreFlow(applicationContext, target)
        } else {
            BackupFlow.backupFor(applicationContext, target)
        }
        BackupFlow.setLast(applicationContext, result)
        return Result.success()
    }
}
