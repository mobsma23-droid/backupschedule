package tl.backup.schedule

import android.content.Context

data class AutomationRequest(val type: Int, val profile: String)

object Automation {
    const val ACTION_BACKUP = "tl.backup.schedule.action.BACKUP"
    const val ACTION_RESTORE = "tl.backup.schedule.action.RESTORE"
    const val LEGACY_BACKUP = "com.ss.launcher2.bkpsched.action.BACKUP"
    const val LEGACY_RESTORE = "com.ss.launcher2.bkpsched.action.RESTORE"

    fun enabled(context: Context): Boolean = ScheduleStore.automationEnabled(context)

    fun setEnabled(context: Context, value: Boolean) {
        ScheduleStore.setAutomationEnabled(context, value)
    }

    fun normalize(context: Context, type: Int, value: String?): String {
        val raw = value?.trim().orEmpty()
        if (raw.isEmpty() || raw.equals("active", true) ||
            raw.equals("auto", true) || raw.equals("automatic", true)
        ) {
            return if (type == ScheduleItem.TYPE_BACKUP) "@active" else ""
        }
        val profile = ScheduleStore.canonicalProfile(context, raw)
        if (profile.isNotEmpty()) return profile
        return if (type == ScheduleItem.TYPE_BACKUP && ScheduleStore.isSafeProfileName(raw)) {
            raw
        } else {
            ""
        }
    }

    fun parse(context: Context, action: String?, profile: String?): AutomationRequest? {
        val type = when (action) {
            ACTION_BACKUP, LEGACY_BACKUP -> ScheduleItem.TYPE_BACKUP
            ACTION_RESTORE, LEGACY_RESTORE -> ScheduleItem.TYPE_RESTORE
            else -> return null
        }
        val normalized = normalize(context, type, profile)
        if (type == ScheduleItem.TYPE_RESTORE && normalized.isEmpty()) return null
        return AutomationRequest(type, normalized)
    }

    fun profileFromComponent(component: String?): String? = when (component?.substringAfterLast('.')) {
        "AliasBackupActive" -> "@active"
        "AliasBackupWork" -> "Work"
        "AliasBackupHome" -> "Home"
        "AliasRestoreWork" -> "Work"
        "AliasRestoreHome" -> "Home"
        else -> null
    }

    fun widgetLabel(target: String): String = when (target) {
        "" -> "Not set"
        "@active" -> "Active profile"
        "@auto" -> "Automatic"
        "Work" -> "Work"
        "Home" -> "Home"
        else -> target
    }

    fun backupTargetLabel(target: String): String = when (target) {
        "" -> "Automatic"
        else -> widgetLabel(target)
    }

    fun run(context: Context, request: AutomationRequest): String {
        val app = context.applicationContext
        val result = if (request.type == ScheduleItem.TYPE_RESTORE) {
            BackupFlow.restoreFlow(app, request.profile)
        } else {
            BackupFlow.backupFor(app, request.profile)
        }
        BackupFlow.setLast(app, result)
        return result
    }
}
