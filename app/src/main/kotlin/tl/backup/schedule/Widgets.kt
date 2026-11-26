package tl.backup.schedule

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class BackupWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { update(context, manager, it) }
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        ids.forEach { ScheduleStore.clearWidget(context, it) }
    }

    companion object {
        fun update(context: Context, manager: AppWidgetManager, id: Int) {
            val target = ScheduleStore.getWidgetTarget(context, id)
            val label = context.getString(R.string.widget_backup_label, Automation.widgetLabel(target))
            val views = RemoteViews(context.packageName, R.layout.widget_backup)
            views.setTextViewText(R.id.widgetButton, label)
            val destination = if (target.isEmpty()) {
                BackupWidgetConfigActivity::class.java
            } else {
                BackupRunActivity::class.java
            }
            val intent = Intent(context, destination)
            intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            val pending = PendingIntent.getActivity(
                context,
                id + 1000,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widgetButton, pending)
            manager.updateAppWidget(id, views)
        }

        fun refresh(context: Context, id: Int) {
            update(context, AppWidgetManager.getInstance(context), id)
        }
    }
}

class BackupWidgetConfigActivity : AppCompatActivity() {
    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        widgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        val values = arrayOf("@active", *ScheduleStore.getProfiles(this).toTypedArray(), "@auto")
        val labels = values.map { Automation.widgetLabel(it) }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.name_title)
            .setItems(labels) { _, which ->
                ScheduleStore.setWidgetTarget(this, widgetId, values[which])
                BackupWidgetProvider.refresh(this, widgetId)
                setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
                finish()
            }
            .setOnCancelListener { finish() }
            .show()
    }
}

class BackupRunActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        val target = if (id == AppWidgetManager.INVALID_APPWIDGET_ID) {
            ""
        } else {
            ScheduleStore.getWidgetTarget(this, id)
        }
        if (target.isEmpty()) {
            startActivity(Intent(this, BackupWidgetConfigActivity::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            })
            finish()
            return
        }
        val app = applicationContext
        Thread {
            val result = BackupFlow.backupFor(app, target)
            BackupFlow.setLast(app, result)
            runOnUiThread {
                Toast.makeText(this, result, Toast.LENGTH_LONG).show()
                finish()
            }
        }.start()
    }
}

class RestoreWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { update(context, manager, it) }
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        ids.forEach { ScheduleStore.clearWidget(context, it) }
    }

    companion object {
        fun update(context: Context, manager: AppWidgetManager, id: Int) {
            val target = ScheduleStore.getWidgetTarget(context, id)
            val label = context.getString(R.string.widget_restore_label, Automation.widgetLabel(target))
            val views = RemoteViews(context.packageName, R.layout.widget_restore)
            views.setTextViewText(R.id.widgetButton, label)
            val destination = if (target.isEmpty()) {
                RestoreWidgetConfigActivity::class.java
            } else {
                RestoreConfirmActivity::class.java
            }
            val intent = Intent(context, destination)
            intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            intent.putExtra("target", target)
            val pending = PendingIntent.getActivity(
                context,
                id + 2000,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widgetButton, pending)
            manager.updateAppWidget(id, views)
        }

        fun refresh(context: Context, id: Int) {
            update(context, AppWidgetManager.getInstance(context), id)
        }
    }
}

class RestoreWidgetConfigActivity : AppCompatActivity() {
    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        widgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        val values = ScheduleStore.getProfiles(this).toTypedArray()
        if (values.isEmpty()) {
            Toast.makeText(this, R.string.no_profiles, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val labels = values.map { Automation.widgetLabel(it) }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.choose_backup)
            .setItems(labels) { _, which ->
                ScheduleStore.setWidgetTarget(this, widgetId, values[which])
                RestoreWidgetProvider.refresh(this, widgetId)
                setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
                finish()
            }
            .setOnCancelListener { finish() }
            .show()
    }
}

class RestoreConfirmActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val target = intent?.getStringExtra("target").orEmpty()
        if (target.isEmpty()) {
            finish()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.restore_confirm_title)
            .setMessage(getString(R.string.restore_confirm_message, target))
            .setPositiveButton(R.string.restore_positive) { _, _ ->
                val app = applicationContext
                Thread {
                    val result = BackupFlow.restoreFlow(app, target)
                    BackupFlow.setLast(app, result)
                    runOnUiThread {
                        Toast.makeText(this, result, Toast.LENGTH_LONG).show()
                        finish()
                    }
                }.start()
            }
            .setNegativeButton(R.string.cancel) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }
}
