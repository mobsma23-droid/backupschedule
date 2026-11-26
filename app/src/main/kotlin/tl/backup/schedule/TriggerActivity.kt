package tl.backup.schedule

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class TriggerActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val request = Automation.parse(
            this,
            intent.action,
            intent.getStringExtra("profile") ?: Automation.profileFromComponent(intent.component?.className)
        )
        if (request == null) {
            Toast.makeText(this, R.string.unknown_request, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        if (Automation.enabled(this)) {
            runRequest(request)
            finish()
            return
        }
        val message = if (request.type == ScheduleItem.TYPE_RESTORE) {
            getString(R.string.automation_prompt_restore)
        } else {
            getString(R.string.automation_prompt_title)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.automation_prompt_title)
            .setMessage(message)
            .setPositiveButton(R.string.run_once) { _, _ ->
                runRequest(request)
                finish()
            }
            .setNeutralButton(R.string.allow_automation) { _, _ ->
                Automation.setEnabled(this, true)
                runRequest(request)
                finish()
            }
            .setNegativeButton(R.string.cancel) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun runRequest(request: AutomationRequest) {
        val app = applicationContext
        Thread { Automation.run(app, request) }.start()
    }
}
