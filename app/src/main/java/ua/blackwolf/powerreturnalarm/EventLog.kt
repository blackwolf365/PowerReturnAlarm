package ua.blackwolf.powerreturnalarm

import android.content.Context
import android.content.Intent
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object EventLog {
    private const val FILE_NAME = "events.log"
    private const val MAX_BYTES = 96 * 1024
    private val lock = Any()

    fun add(context: Context, message: String) {
        val stamp = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault()).format(Date())
        val file = File(context.filesDir, FILE_NAME)
        synchronized(lock) {
            file.appendText("$stamp  $message\n", Charsets.UTF_8)
            if (file.length() > MAX_BYTES) {
                val lines = file.readLines(Charsets.UTF_8).takeLast(350)
                file.writeText(lines.joinToString(separator = "\n", postfix = "\n"), Charsets.UTF_8)
            }
        }
        context.sendBroadcast(
            Intent(WifiMonitorService.ACTION_STATUS_CHANGED).setPackage(context.packageName)
        )
    }

    fun read(context: Context): String {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) return "Подій поки немає."
        return synchronized(lock) {
            file.readText(Charsets.UTF_8).ifBlank { "Подій поки немає." }
        }
    }

    fun clear(context: Context) {
        val file = File(context.filesDir, FILE_NAME)
        synchronized(lock) {
            file.writeText("", Charsets.UTF_8)
        }
        context.sendBroadcast(
            Intent(WifiMonitorService.ACTION_STATUS_CHANGED).setPackage(context.packageName)
        )
    }
}
