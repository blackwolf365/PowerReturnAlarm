package ua.blackwolf.powerreturnalarm

import android.content.Context

object AppPrefs {
    private const val FILE = "power_return_alarm_prefs"
    private const val KEY_MONITORING = "monitoring_enabled"
    private const val KEY_WIFI = "wifi_connected"
    private const val KEY_SIREN = "siren_active"
    private const val KEY_POLLING = "polling_enabled"
    private const val KEY_POLL_INTERVAL = "poll_interval_minutes"
    private const val KEY_SOUND_PATH = "sound_path"
    private const val KEY_SOUND_NAME = "sound_name"
    private const val KEY_DARK_THEME = "dark_theme"

    private fun prefs(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun monitoringEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MONITORING, false)

    fun setMonitoringEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_MONITORING, enabled).apply()
    }

    fun wifiConnected(context: Context): Boolean =
        prefs(context).getBoolean(KEY_WIFI, false)

    fun setWifiConnected(context: Context, connected: Boolean) {
        prefs(context).edit().putBoolean(KEY_WIFI, connected).apply()
    }

    fun sirenActive(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SIREN, false)

    fun setSirenActive(context: Context, active: Boolean) {
        prefs(context).edit().putBoolean(KEY_SIREN, active).apply()
    }

    fun pollingEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_POLLING, false)

    fun pollingIntervalMinutes(context: Context): Int =
        prefs(context).getInt(KEY_POLL_INTERVAL, 5).coerceIn(5, 30)

    fun setPolling(context: Context, enabled: Boolean, intervalMinutes: Int) {
        prefs(context).edit()
            .putBoolean(KEY_POLLING, enabled)
            .putInt(KEY_POLL_INTERVAL, intervalMinutes.coerceIn(5, 30))
            .apply()
    }

    fun soundPath(context: Context): String? =
        prefs(context).getString(KEY_SOUND_PATH, null)

    fun soundName(context: Context): String? =
        prefs(context).getString(KEY_SOUND_NAME, null)

    fun setSound(context: Context, path: String, name: String) {
        prefs(context).edit()
            .putString(KEY_SOUND_PATH, path)
            .putString(KEY_SOUND_NAME, name)
            .apply()
    }

    fun darkTheme(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DARK_THEME, false)

    fun setDarkTheme(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_DARK_THEME, enabled).apply()
    }
}
