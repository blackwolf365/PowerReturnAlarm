package ua.blackwolf.powerreturnalarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock

object PollScheduler {
    private const val REQUEST_CODE = 4107

    private fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, PollAlarmReceiver::class.java).setAction(ACTION_POLL_ALARM)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun schedule(context: Context, intervalMinutes: Int) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerAt = SystemClock.elapsedRealtime() + intervalMinutes.coerceIn(5, 30) * 60_000L
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            triggerAt,
            pendingIntent(context)
        )
    }

    fun cancel(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(pendingIntent(context))
    }

    const val ACTION_POLL_ALARM = "ua.blackwolf.powerreturnalarm.POLL_ALARM"
}

class PollAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (!AppPrefs.monitoringEnabled(context) || !AppPrefs.pollingEnabled(context)) return

        val serviceIntent = Intent(context, WifiMonitorService::class.java)
            .setAction(WifiMonitorService.ACTION_POLL)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent)
            } else {
                context.startService(serviceIntent)
            }
        } catch (exception: Exception) {
            EventLog.add(
                context,
                "Не вдалося запустити додаткову перевірку: ${exception.javaClass.simpleName}"
            )
        }
    }
}
