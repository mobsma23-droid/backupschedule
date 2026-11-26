package tl.backup.schedule

import android.content.pm.PackageManager
import android.util.Log
import rikka.shizuku.Shizuku

object BackupEngine {
    private const val BACKUP_ROOT = "/sdcard/Android/data/com.ss.launcher2/files/backups"
    private const val BACKUP_ROOT_ALT = "/storage/emulated/0/Android/data/com.ss.launcher2/files/backups"
    private const val DATA_DIR = "/data/data/com.ss.launcher2/files"
    private const val DATA_DIR_ALT = "/data/user/0/com.ss.launcher2/files"
    private const val LAUNCHER = "com.ss.launcher2"

    fun isReady(): Boolean = try {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (e: Exception) {
        false
    }

    fun validName(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." &&
            !value.contains('/') && !value.contains('\\')

    fun q(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    fun runShell(command: String, timeoutSeconds: Long = 90L): String? {
        if (!isReady()) return null
        return try {
            val method = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            )
            method.isAccessible = true
            val process = method.invoke(
                null,
                arrayOf("sh", "-c", command),
                null,
                null
            ) as Process
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val error = process.errorStream.bufferedReader().use { it.readText() }
            val finished = awaitExit(process, timeoutSeconds)
            if (!finished) {
                process.destroy()
                Log.e("BackupEngine", "shell timed out")
                null
            } else if (process.exitValue() == 0) {
                output
            } else {
                Log.e("BackupEngine", error.ifBlank { "shell failed" })
                null
            }
        } catch (e: Exception) {
            Log.e("BackupEngine", e.message ?: "shell failed")
            null
        }
    }

    private fun awaitExit(process: Process, timeoutSeconds: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutSeconds * 1000L
        while (System.currentTimeMillis() < deadline) {
            try {
                process.exitValue()
                return true
            } catch (e: IllegalThreadStateException) {
                Thread.sleep(100L)
            }
        }
        return try {
            process.exitValue()
            true
        } catch (e: IllegalThreadStateException) {
            false
        }
    }

    fun backupRoot(): String {
        val command = listOf(
            "R=${q(BACKUP_ROOT)}",
            "A=${q(BACKUP_ROOT_ALT)}",
            "if [ -d \"\$R\" ]; then echo \"\$R\"; elif [ -d \"\$A\" ]; then echo \"\$A\"; else echo \"\$R\"; fi"
        ).joinToString("; ")
        val output = runShell(command)
        return output?.trim()?.lineSequence()?.firstOrNull { it.isNotEmpty() } ?: BACKUP_ROOT
    }

    private fun sourceDir(): String? {
        val command = listOf(
            "D=${q(DATA_DIR)}",
            "A=${q(DATA_DIR_ALT)}",
            "if [ -d \"\$D\" ]; then echo \"\$D\"; elif [ -d \"\$A\" ]; then echo \"\$A\"; fi"
        ).joinToString("; ")
        val output = runShell(command)
        return output?.trim()?.lineSequence()?.firstOrNull { it.isNotEmpty() }
    }

    fun backup(name: String): Boolean {
        if (!validName(name)) return false
        val source = sourceDir() ?: return false
        val root = backupRoot()
        val destination = "$root/.$name"
        val owner = runShell("stat -c %u:%g ${q(root)}")?.trim()?.takeIf { it.isNotEmpty() }
            ?: "1000:1000"
        val command = listOf(
            "mkdir -p ${q(root)}",
            "rm -rf ${q(destination)}",
            "mkdir -p ${q(destination)}",
            "cp -a ${q(source)}/. ${q(destination)}/",
            "chown -R ${q(owner)} ${q(destination)}",
            "echo ok"
        ).joinToString(" && ")
        return runShell(command, 180L)?.trim()?.lines()?.any { it.trim() == "ok" } == true
    }

    fun exists(name: String): Boolean {
        if (!validName(name)) return false
        val marker = "${backupRoot()}/.$name/prefs"
        return runShell("[ -e ${q(marker)} ] && echo ok || echo no")?.trim() == "ok"
    }

    fun listBackups(): List<String> {
        val command = listOf(
            "R=${q(backupRoot())}",
            "ls -1A \"\$R\" 2>/dev/null | while IFS= read -r n; do case \"\$n\" in .*) [ -e \"\$R/\$n/prefs\" ] && printf '%s\\n' \"\${n#.}\";; esac; done"
        ).joinToString("; ")
        return runShell(command)?.lineSequence()
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toList() ?: emptyList()
    }

    fun listBackupsWithTime(): List<Pair<String, Long>> {
        val command = listOf(
            "R=${q(backupRoot())}",
            "ls -1A \"\$R\" 2>/dev/null | while IFS= read -r n; do case \"\$n\" in .*) [ -e \"\$R/\$n/prefs\" ] && printf '%s\\t%s\\n' \"\${n#.}\" \"\$(stat -c %Y \"\$R/\$n\")\";; esac; done"
        ).joinToString("; ")
        return runShell(command)?.lineSequence()?.mapNotNull { line ->
            val parts = line.split('\t', limit = 2)
            if (parts.size == 2) {
                val time = parts[1].trim().toLongOrNull() ?: 0L
                parts[0].trim() to time
            } else {
                null
            }
        }?.filter { it.first.isNotEmpty() }?.toList() ?: emptyList()
    }

    fun delete(name: String): Boolean {
        if (!validName(name)) return false
        val command = "rm -rf ${q("${backupRoot()}/.$name")} && echo ok"
        return runShell(command)?.trim()?.lines()?.any { it.trim() == "ok" } == true
    }

    fun rename(from: String, to: String): Boolean {
        if (!validName(from) || !validName(to)) return false
        val root = backupRoot()
        val command = listOf(
            "[ -e ${q("$root/.$from")} ]",
            "mv ${q("$root/.$from")} ${q("$root/.$to")}",
            "echo ok"
        ).joinToString(" && ")
        return runShell(command)?.trim()?.lines()?.any { it.trim() == "ok" } == true
    }

    fun restore(name: String): Boolean {
        if (!validName(name) || !exists(name)) return false
        val source = sourceDir() ?: return false
        val folder = "${backupRoot()}/.$name"
        val owner = runShell("stat -c %u:%g ${q(source)}")?.trim()?.takeIf { it.isNotEmpty() }
            ?: "1000:1000"
        val command = listOf(
            "am force-stop $LAUNCHER",
            "find ${q(source)} -mindepth 1 -maxdepth 1 -exec rm -rf {} +",
            "cp -a ${q(folder)}/. ${q(source)}/",
            "chown -R ${q(owner)} ${q(source)}",
            "am start -n $LAUNCHER/.MainActivity",
            "echo ok"
        ).joinToString("; ")
        return runShell(command, 180L)?.trim()?.lines()?.any { it.trim() == "ok" } == true
    }

    fun restartLauncher() {
        runShell("am force-stop $LAUNCHER; am start -n $LAUNCHER/.MainActivity")
    }
}
