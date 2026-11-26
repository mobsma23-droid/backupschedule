package tl.backup.schedule

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object BackupFlow {
    private const val MIN_AGE_MS = 15L * 60L * 1000L
    private val OUR_NAME = Regex("^(Auto|PreRestore)_\\d{4}-\\d{2}-\\d{2}_\\d{6}$")

    fun stamp(): String = SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.US).format(Date())

    fun autoName(): String = "Auto_${stamp()}"

    fun preRestoreName(): String = "PreRestore_${stamp()}"

    fun setLast(context: Context, value: String) {
        ScheduleStore.setLast(context.applicationContext, value)
    }

    fun backupFlow(context: Context): String {
        val app = context.applicationContext
        val name = autoName()
        if (!BackupEngine.backup(name)) return "Backup FAILED: $name"
        val confirmed = waitFor(name, 30_000L)
        val result = if (confirmed) {
            "Backup created: $name"
        } else {
            "Backup started but not confirmed: $name"
        }
        val keep = ScheduleStore.getKeep(app)
        if (keep <= 0) return result
        val deleted = cleanup(app, keep, name, "")
        return if (deleted > 0) "$result (cleaned up $deleted old)" else result
    }

    fun namedBackupFlow(context: Context, profile: String): String {
        val app = context.applicationContext
        if (!ScheduleStore.isValidProfile(app, profile)) {
            return "Backup FAILED: invalid backup name"
        }
        val target = ScheduleStore.canonicalProfile(app, profile)
        val temp = "zz_tmp_$profile"
        val old = "zz_old_$profile"

        fun restoreOld() {
            if (BackupEngine.exists(old) && !BackupEngine.exists(target)) {
                BackupEngine.rename(old, target)
            } else {
                BackupEngine.delete(old)
            }
        }

        restoreOld()
        BackupEngine.delete(temp)
        val hadPrevious = BackupEngine.exists(target)
        if (hadPrevious) {
            BackupEngine.rename(target, old)
        } else {
            BackupEngine.delete(old)
        }

        if (!BackupEngine.backup(temp)) {
            restoreOld()
            return "Backup '$profile' FAILED to replace the previous one - it was kept"
        }
        if (!waitFor(temp, 30_000L)) {
            BackupEngine.delete(temp)
            restoreOld()
            return "Backup '$profile' not confirmed - the previous one was kept"
        }

        BackupEngine.delete(target)
        val swapped = BackupEngine.rename(temp, target)
        BackupEngine.delete(old)
        if (!swapped) {
            restoreOld()
            return "Backup '$profile' FAILED to replace the previous one - it was kept"
        }
        val suffix = if (hadPrevious) " (replaced the previous one)" else ""
        return "Backup saved: $profile$suffix"
    }

    fun backupFor(context: Context, target: String): String {
        val app = context.applicationContext
        return when (target) {
            "", "@auto", "@automatic" -> backupFlow(app)
            "@active" -> {
                val active = ScheduleStore.getActive(app)
                if (active.isEmpty()) {
                    val result = backupFlow(app)
                    "$result (no active profile yet: restore a profile, or set one on the schedule screen)"
                } else {
                    namedBackupFlow(app, active)
                }
            }
            else -> if (ScheduleStore.isValidProfile(app, target)) {
                namedBackupFlow(app, ScheduleStore.canonicalProfile(app, target))
            } else {
                backupFlow(app)
            }
        }
    }

    fun restoreFlow(context: Context, target: String): String {
        val app = context.applicationContext
        if (!BackupEngine.exists(target)) {
            return "Restore skipped: backup '$target' not found (nothing was changed)"
        }
        val keep = ScheduleStore.getKeep(app)
        if (keep > 0) cleanup(app, keep, target, "")
        val ok = BackupEngine.restore(target)
        if (!ok) return "Restore FAILED: backup folder unavailable (nothing was changed)"
        if (ScheduleStore.isValidProfile(app, target)) ScheduleStore.setActive(app, target)
        BackupEngine.restartLauncher()
        return "Restored backup: $target"
    }

    fun waitFor(name: String, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (BackupEngine.exists(name)) return true
            Thread.sleep(500L)
        }
        return BackupEngine.exists(name)
    }

    fun cleanup(context: Context, keep: Int, protectedFirst: String, protectedSecond: String): Int {
        val app = context.applicationContext
        if (keep <= 0) return 0
        val protected = setOf(protectedFirst, protectedSecond).filter { it.isNotEmpty() }.toSet()
        val now = System.currentTimeMillis()
        val victims = BackupEngine.listBackupsWithTime()
            .filter { (name, _) -> OUR_NAME.matches(name) }
            .filter { (name, _) -> name !in protected }
            .sortedByDescending { (_, time) -> time }
            .drop(keep)
            .filter { (_, time) -> now - time >= MIN_AGE_MS }
        var deleted = 0
        for ((name, _) in victims) {
            if (BackupEngine.delete(name)) deleted++
        }
        return deleted
    }

    fun cleanupNow(context: Context): String {
        val app = context.applicationContext
        val keep = ScheduleStore.getKeep(app)
        if (keep <= 0) return "Cleanup skipped: choose how many backups to keep first"
        val deleted = cleanup(app, keep, "", "")
        return if (deleted == 0) "Cleanup: nothing to delete" else "Cleanup: deleted $deleted old backup"
    }
}
