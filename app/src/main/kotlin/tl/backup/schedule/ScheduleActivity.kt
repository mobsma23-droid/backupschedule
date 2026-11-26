package tl.backup.schedule

import android.app.TimePickerDialog
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import rikka.shizuku.Shizuku

class ScheduleActivity : AppCompatActivity() {
    private lateinit var scheduleList: LinearLayout
    private lateinit var tvLast: TextView
    private lateinit var tvActive: TextView
    private lateinit var tvShizuku: TextView
    private lateinit var btnCleanupMode: Button
    private lateinit var btnAutomation: Button

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, _ -> refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        scheduleList = findViewById(R.id.scheduleList)
        tvLast = findViewById(R.id.tvLast)
        tvActive = findViewById(R.id.tvActive)
        tvShizuku = findViewById(R.id.tvShizuku)
        btnCleanupMode = findViewById(R.id.btnCleanupMode)
        btnAutomation = findViewById(R.id.btnAutomation)

        findViewById<Button>(R.id.btnShizuku).setOnClickListener { requestShizuku() }
        findViewById<Button>(R.id.btnAdd).setOnClickListener { showWizard(null) }
        findViewById<Button>(R.id.btnBackupNow).setOnClickListener { runTestBackup() }
        findViewById<Button>(R.id.btnRestoreNow).setOnClickListener { chooseRestore() }
        findViewById<Button>(R.id.btnActive).setOnClickListener { pickActiveProfile() }
        findViewById<Button>(R.id.btnProfiles).setOnClickListener { showProfilesDialog() }
        btnCleanupMode.setOnClickListener { cycleCleanup() }
        findViewById<Button>(R.id.btnCleanupNow).setOnClickListener { runCleanup() }
        btnAutomation.setOnClickListener { toggleAutomation() }

        Shizuku.addRequestPermissionResultListener(permissionListener)
        Scheduler.rearmAll(this)
        refresh()
    }

    override fun onResume() {
        super.onResume()
        Scheduler.rearmAll(this)
        refresh()
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        super.onDestroy()
    }

    private fun refresh() {
        tvShizuku.text = getString(
            if (BackupEngine.isReady()) R.string.shizuku_ready else R.string.shizuku_required
        )
        val active = ScheduleStore.getActive(this)
        tvActive.text = getString(
            R.string.active_profile,
            if (active.isEmpty()) getString(R.string.active_none) else active
        )
        val last = ScheduleStore.getLast(this)
        tvLast.text = getString(
            R.string.last_result,
            if (last.isEmpty()) getString(R.string.last_none) else last
        )
        btnCleanupMode.text = getString(R.string.cleanup_label, cleanupLabel())
        btnAutomation.setText(
            if (Automation.enabled(this)) R.string.automation_on else R.string.automation_off
        )
        renderSchedules()
    }

    private fun cleanupLabel(): String {
        val keep = ScheduleStore.getKeep(this)
        return if (keep <= 0) {
            getString(R.string.cleanup_off)
        } else {
            getString(R.string.cleanup_keep, keep)
        }
    }

    private fun renderSchedules() {
        scheduleList.removeAllViews()
        val items = ScheduleStore.load(this)
        if (items.isEmpty()) {
            scheduleList.addView(TextView(this).apply {
                text = getString(R.string.no_schedules)
                textSize = 14f
            })
            return
        }
        for (item in items) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 8, 0, 8)
            }
            row.addView(TextView(this).apply {
                text = Scheduler.describe(item)
                textSize = 14f
            })
            val controls = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            val toggle = CheckBox(this).apply {
                text = getString(R.string.enabled)
                isChecked = item.enabled
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            toggle.setOnCheckedChangeListener { _, checked ->
                item.enabled = checked
                ScheduleStore.update(this, item)
                if (checked) Scheduler.arm(this, item) else Scheduler.cancel(this, item.id)
                refresh()
            }
            controls.addView(toggle)

            val edit = controlButton(R.string.edit) { showWizard(item) }
            val run = controlButton(R.string.run_now) { runSchedule(item) }
            val delete = controlButton(R.string.delete) {
                ScheduleStore.remove(this, item.id)
                Scheduler.cancel(this, item.id)
                refresh()
            }
            controls.addView(edit)
            controls.addView(run)
            controls.addView(delete)
            row.addView(controls)
            scheduleList.addView(row)
        }
    }

    private fun controlButton(label: Int, action: () -> Unit): Button = Button(this).apply {
        text = getString(label)
        textSize = 11f
        layoutParams = LinearLayout.LayoutParams(
            0,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            1f
        )
        setOnClickListener { action() }
    }

    private fun requestShizuku() {
        if (BackupEngine.isReady()) {
            refresh()
            return
        }
        try {
            if (Shizuku.pingBinder()) {
                Shizuku.requestPermission(1001)
            } else {
                Toast.makeText(this, R.string.shizuku_not_running, Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, R.string.shizuku_not_running, Toast.LENGTH_SHORT).show()
        }
    }

    private fun requireShizuku(): Boolean {
        if (BackupEngine.isReady()) return true
        Toast.makeText(this, R.string.shizuku_required, Toast.LENGTH_SHORT).show()
        return false
    }

    private fun runTestBackup() {
        if (!requireShizuku()) return
        val values = backupTargets()
        val labels = values.map { Automation.backupTargetLabel(it) }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.backup_now_target)
            .setItems(labels) { _, which -> runBackupTarget(values[which]) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun runBackupTarget(target: String) {
        Thread {
            val result = BackupFlow.backupFor(this, target)
            BackupFlow.setLast(this, result)
            runOnUiThread { refresh() }
        }.start()
    }

    private fun backupTargets(): Array<String> =
        arrayOf("", *ScheduleStore.getProfiles(this).toTypedArray(), "@active")

    private fun chooseRestore() {
        if (!requireShizuku()) return
        val names = BackupEngine.listBackups()
        if (names.isEmpty()) {
            Toast.makeText(this, R.string.no_backups, Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.choose_backup)
            .setItems(names.toTypedArray()) { _, which -> confirmRestore(names[which]) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun confirmRestore(name: String) {
        AlertDialog.Builder(this)
            .setTitle(R.string.restore_confirm_title)
            .setMessage(getString(R.string.restore_confirm_message, name))
            .setPositiveButton(R.string.restore_positive) { _, _ -> runRestore(name) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun runRestore(name: String) {
        Thread {
            val result = BackupFlow.restoreFlow(this, name)
            BackupFlow.setLast(this, result)
            runOnUiThread { refresh() }
        }.start()
    }

    private fun runSchedule(item: ScheduleItem) {
        if (!requireShizuku()) return
        Thread {
            val result = if (item.type == ScheduleItem.TYPE_RESTORE) {
                BackupFlow.restoreFlow(this, item.target)
            } else {
                BackupFlow.backupFor(this, item.target)
            }
            BackupFlow.setLast(this, result)
            runOnUiThread { refresh() }
        }.start()
    }

    private fun pickActiveProfile() {
        val profiles = ScheduleStore.getProfiles(this)
        val values = arrayOf("", *profiles.toTypedArray())
        val labels = arrayOf(getString(R.string.active_none), *profiles.toTypedArray())
        AlertDialog.Builder(this)
            .setTitle(R.string.set_active)
            .setItems(labels) { _, which ->
                ScheduleStore.setActive(this, values[which])
                refresh()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showProfilesDialog() {
        val profiles = ScheduleStore.getProfiles(this)
        AlertDialog.Builder(this)
            .setTitle(R.string.manage_profiles)
            .setMessage(
                if (profiles.isEmpty()) {
                    getString(R.string.no_profiles)
                } else {
                    profiles.joinToString("\n")
                }
            )
            .setPositiveButton(R.string.add_profile) { _, _ -> addProfileDialog() }
            .setNegativeButton(R.string.remove_profile) { _, _ -> removeProfileDialog() }
            .setNeutralButton(R.string.cancel, null)
            .show()
    }

    private fun addProfileDialog() {
        val input = EditText(this).apply {
            hint = getString(R.string.profile_name)
            isSingleLine = true
            setPadding(48, 24, 48, 24)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.add_profile)
            .setView(input)
            .setPositiveButton(R.string.add_profile) { _, _ ->
                val name = input.text?.toString().orEmpty()
                if (!ScheduleStore.isSafeProfileName(name)) {
                    Toast.makeText(this, R.string.invalid_profile, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (!ScheduleStore.addProfile(this, name)) {
                    Toast.makeText(this, R.string.profile_exists, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                Toast.makeText(this, R.string.profile_added, Toast.LENGTH_SHORT).show()
                refresh()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun removeProfileDialog() {
        val profiles = ScheduleStore.getProfiles(this)
        if (profiles.isEmpty()) {
            Toast.makeText(this, R.string.no_profiles, Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.remove_profile)
            .setItems(profiles.toTypedArray()) { _, which ->
                ScheduleStore.removeProfile(this, profiles[which])
                refresh()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun cycleCleanup() {
        val next = when (ScheduleStore.getKeep(this)) {
            0 -> 1
            1 -> 3
            3 -> 7
            else -> 0
        }
        ScheduleStore.setKeep(this, next)
        refresh()
    }

    private fun runCleanup() {
        if (!requireShizuku()) return
        Thread {
            val result = BackupFlow.cleanupNow(this)
            BackupFlow.setLast(this, result)
            runOnUiThread { refresh() }
        }.start()
    }

    private fun toggleAutomation() {
        Automation.setEnabled(this, !Automation.enabled(this))
        refresh()
    }

    private fun showWizard(existing: ScheduleItem?) {
        val item = existing?.copy() ?: ScheduleItem()
        AlertDialog.Builder(this)
            .setTitle(R.string.type_title)
            .setItems(
                arrayOf(getString(R.string.type_backup), getString(R.string.type_restore))
            ) { _, which ->
                item.type = if (which == 0) ScheduleItem.TYPE_BACKUP else ScheduleItem.TYPE_RESTORE
                if (item.type == ScheduleItem.TYPE_RESTORE) {
                    pickRestoreTarget(item, existing) { pickTime(item, false) { pickDays(item) { finishWizard(item, existing) } } }
                } else {
                    pickBackupMode(item, existing)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun pickBackupMode(item: ScheduleItem, existing: ScheduleItem?) {
        AlertDialog.Builder(this)
            .setTitle(R.string.mode_title)
            .setItems(
                arrayOf(getString(R.string.mode_time), getString(R.string.mode_period))
            ) { _, which ->
                if (which == 0) {
                    item.periodMin = 0
                    pickName(item) { pickTime(item, true) { pickDays(item) { finishWizard(item, existing) } } }
                } else {
                    pickName(item) { pickPeriod(item) { finishWizard(item, existing) } }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun pickRestoreTarget(item: ScheduleItem, existing: ScheduleItem?, onDone: () -> Unit) {
        val names = BackupEngine.listBackups()
        if (names.isEmpty()) {
            Toast.makeText(this, R.string.no_backups, Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.choose_backup)
            .setItems(names.toTypedArray()) { _, which ->
                item.target = names[which]
                onDone()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun pickName(item: ScheduleItem, onDone: () -> Unit) {
        val values = backupTargets()
        val labels = values.map { Automation.backupTargetLabel(it) }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.name_title)
            .setItems(labels) { _, which ->
                item.target = values[which]
                onDone()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun pickTime(item: ScheduleItem, backup: Boolean, onDone: () -> Unit) {
        val title = if (backup) R.string.backup_time_title else R.string.restore_time_title
        TimePickerDialog(
            this,
            { _, hour, minute ->
                item.hour = hour
                item.min = minute
                onDone()
            },
            item.hour,
            item.min,
            true
        ).apply {
            setTitle(title)
            show()
        }
    }

    private fun pickDays(item: ScheduleItem, onDone: () -> Unit) {
        val values = intArrayOf(1, 2, 4, 8, 16, 32, 64)
        val labels = arrayOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        val checked = BooleanArray(values.size) { item.days and values[it] != 0 }
        AlertDialog.Builder(this)
            .setTitle(R.string.repeat_on)
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton(R.string.save) { _, _ ->
                var mask = 0
                checked.forEachIndexed { index, value -> if (value) mask = mask or values[index] }
                item.days = if (mask == 0) ScheduleItem.ALL_DAYS else mask
                onDone()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun pickPeriod(item: ScheduleItem, onDone: () -> Unit) {
        val values = intArrayOf(15, 30, 60, 120, 180, 360, 720, 1440)
        val labels = values.map { Scheduler.periodText(it) }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.period_title)
            .setItems(labels) { _, which ->
                item.periodMin = values[which]
                item.anchor = System.currentTimeMillis()
                item.days = ScheduleItem.ALL_DAYS
                pickWindow(item, onDone)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun pickWindow(item: ScheduleItem, onDone: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(R.string.window_title)
            .setItems(
                arrayOf(getString(R.string.window_all), getString(R.string.window_range))
            ) { _, which ->
                if (which == 0) {
                    item.winStart = -1
                    item.winEnd = -1
                    onDone()
                } else {
                    pickWindowStart(item, onDone)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun pickWindowStart(item: ScheduleItem, onDone: () -> Unit) {
        val initial = if (item.winStart >= 0) item.winStart else 22 * 60
        TimePickerDialog(
            this,
            { _, hour, minute ->
                item.winStart = hour * 60 + minute
                pickWindowEnd(item, onDone)
            },
            initial / 60,
            initial % 60,
            true
        ).apply {
            setTitle(R.string.window_start)
            show()
        }
    }

    private fun pickWindowEnd(item: ScheduleItem, onDone: () -> Unit) {
        val initial = if (item.winEnd >= 0) item.winEnd else (item.winStart + 8 * 60) % (24 * 60)
        TimePickerDialog(
            this,
            { _, hour, minute ->
                item.winEnd = hour * 60 + minute
                onDone()
            },
            initial / 60,
            initial % 60,
            true
        ).apply {
            setTitle(R.string.window_end)
            show()
        }
    }

    private fun finishWizard(item: ScheduleItem, existing: ScheduleItem?) {
        if (existing == null) {
            val saved = ScheduleStore.add(this, item)
            Scheduler.arm(this, saved)
        } else {
            ScheduleStore.update(this, item)
            Scheduler.arm(this, item)
        }
        Toast.makeText(this, R.string.schedule_saved, Toast.LENGTH_SHORT).show()
        refresh()
    }
}
