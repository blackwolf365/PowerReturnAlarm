package ua.blackwolf.powerreturnalarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.app.KeyguardManager
import java.io.File

class WifiMonitorService : Service() {
    companion object {
        const val ACTION_START = "ua.blackwolf.powerreturnalarm.START"
        const val ACTION_STOP = "ua.blackwolf.powerreturnalarm.STOP"
        const val ACTION_POLL = "ua.blackwolf.powerreturnalarm.POLL"
        const val ACTION_UPDATE_POLLING = "ua.blackwolf.powerreturnalarm.UPDATE_POLLING"
        const val ACTION_STATUS_CHANGED = "ua.blackwolf.powerreturnalarm.STATUS_CHANGED"

        private const val CHANNEL_ID = "wifi_monitoring"
        private const val NOTIFICATION_ID = 7142

        @Volatile
        var isRunning: Boolean = false
            private set
    }

    private lateinit var connectivityManager: ConnectivityManager
    private lateinit var mainHandler: Handler
    private val wifiNetworks = mutableSetOf<Network>()

    private var monitoring = false
    private var wifiConnected = false
    private var networkCallbackRegistered = false
    private var deviceStateReceiverRegistered = false
    private var lastKeyguardLockedState: Boolean? = null
    private var foregroundStarted = false
    private var sirenPlayer: MediaPlayer? = null

    private val wifiCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (!monitoring) return
            val wasConnected = wifiConnected
            wifiNetworks.add(network)
            if (!wasConnected && wifiNetworks.isNotEmpty()) {
                setWifiConnected(true, fromPolling = false)
            }
        }

        override fun onLost(network: Network) {
            if (!monitoring) return
            wifiNetworks.remove(network)
            if (wifiNetworks.isEmpty() && wifiConnected) {
                setWifiConnected(false, fromPolling = false)
            }
        }
    }

    private val deviceStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    // Let Android finish applying the keyguard state before checking it.
                    mainHandler.postDelayed({
                        if (!monitoring) return@postDelayed
                        val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
                        val locked = keyguard.isKeyguardLocked
                        if (locked && lastKeyguardLockedState != true) {
                            lastKeyguardLockedState = true
                            EventLog.add(this@WifiMonitorService, "Телефон заблоковано.")
                        }
                    }, 500L)
                }
                Intent.ACTION_USER_PRESENT -> {
                    lastKeyguardLockedState = false
                    if (sirenPlayer != null) {
                        stopSiren("Телефон розблоковано — сирену вимкнено.")
                    } else {
                        EventLog.add(this@WifiMonitorService, "Телефон розблоковано.")
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        mainHandler = Handler(Looper.getMainLooper())
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForeground()

        when (intent?.action) {
            ACTION_START -> startMonitoring()
            ACTION_STOP -> stopMonitoring()
            ACTION_POLL -> {
                if (AppPrefs.monitoringEnabled(this)) {
                    if (!monitoring) startMonitoring(resuming = true)
                    runPeriodicCheck()
                } else {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf(startId)
                }
            }
            ACTION_UPDATE_POLLING -> updatePollingSchedule()
            null -> {
                // START_STICKY may recreate the service after process reclamation.
                // It is not launched after reboot because there is no boot receiver.
                if (AppPrefs.monitoringEnabled(this)) startMonitoring(resuming = true) else stopSelf(startId)
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureForeground() {
        if (foregroundStarted) return
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        foregroundStarted = true
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Моніторинг Wi-Fi",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Індикатор активного моніторингу Wi-Fi"
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            1,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val text = when {
            AppPrefs.sirenActive(this) -> "Сирена звучить — розблокуйте телефон, щоб вимкнути"
            monitoring && wifiConnected -> "Моніторинг активний · Wi-Fi підключено"
            monitoring -> "Моніторинг активний · очікування Wi-Fi"
            else -> "Запуск моніторингу"
        }

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Wi-Fi Alarm")
            .setContentText(text)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setContentIntent(openPendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification() {
        if (!foregroundStarted) return
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification())
        sendBroadcast(Intent(ACTION_STATUS_CHANGED).setPackage(packageName))
    }

    private fun startMonitoring(resuming: Boolean = false) {
        if (monitoring) {
            updatePollingSchedule()
            updateNotification()
            return
        }

        val previousWifiState = AppPrefs.wifiConnected(this)
        val previousSirenState = AppPrefs.sirenActive(this)
        monitoring = true
        AppPrefs.setMonitoringEnabled(this, true)
        wifiNetworks.clear()

        val request = NetworkRequest.Builder()
            .clearCapabilities()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()

        try {
            connectivityManager.registerNetworkCallback(request, wifiCallback, mainHandler)
            networkCallbackRegistered = true
        } catch (exception: Exception) {
            monitoring = false
            AppPrefs.setMonitoringEnabled(this, false)
            EventLog.add(this, "Не вдалося зареєструвати Wi-Fi моніторинг: ${exception.message ?: exception.javaClass.simpleName}")
            stopForeground(STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
            stopSelf()
            return
        }

        // Register first, then read the current state. Callback delivery is posted
        // to mainHandler, so the initial snapshot is established before callbacks run.
        wifiNetworks.addAll(queryWifiNetworks())
        val currentWifiState = wifiNetworks.isNotEmpty()
        wifiConnected = if (resuming) previousWifiState else currentWifiState
        AppPrefs.setSirenActive(this, false)

        registerDeviceStateReceiver()
        lastKeyguardLockedState = (getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked
        if (resuming) {
            EventLog.add(this, "Моніторинг відновлено після перезапуску служби.")
            if (currentWifiState != previousWifiState) {
                setWifiConnected(currentWifiState, fromPolling = true)
            } else {
                AppPrefs.setWifiConnected(this, currentWifiState)
                if (previousSirenState && currentWifiState) {
                    val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
                    if (keyguard.isKeyguardLocked) startSiren()
                }
            }
        } else {
            wifiConnected = currentWifiState
            AppPrefs.setWifiConnected(this, wifiConnected)
            EventLog.add(
                this,
                if (wifiConnected) {
                    "Моніторинг запущено. На момент запуску Wi-Fi вже підключено."
                } else {
                    "Моніторинг запущено. Очікування підключення Wi-Fi."
                }
            )
        }

        updatePollingSchedule()
        updateNotification()
    }

    private fun registerDeviceStateReceiver() {
        if (deviceStateReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            // System broadcasts from privileged components require an exported receiver.
            registerReceiver(deviceStateReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(deviceStateReceiver, filter)
        }
        deviceStateReceiverRegistered = true
    }

    private fun unregisterDeviceStateReceiver() {
        if (!deviceStateReceiverRegistered) return
        try {
            unregisterReceiver(deviceStateReceiver)
        } catch (_: IllegalArgumentException) {
        }
        deviceStateReceiverRegistered = false
        lastKeyguardLockedState = null
    }

    private fun queryWifiNetworks(): Set<Network> {
        return connectivityManager.allNetworks.filterTo(mutableSetOf()) { network ->
            val capabilities = connectivityManager.getNetworkCapabilities(network)
            capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
    }

    private fun setWifiConnected(connected: Boolean, fromPolling: Boolean) {
        if (wifiConnected == connected) return
        wifiConnected = connected
        AppPrefs.setWifiConnected(this, connected)

        if (connected) {
            EventLog.add(
                this,
                if (fromPolling) "Wi-Fi відновлено під час додаткової перевірки."
                else "Wi-Fi знову підключено."
            )
            val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            if (keyguard.isKeyguardLocked) {
                startSiren()
            } else {
                EventLog.add(this, "Телефон уже розблокований — сирену не запускаю.")
            }
        } else {
            EventLog.add(this, "З'єднання Wi-Fi втрачено.")
        }
        updateNotification()
    }

    private fun runPeriodicCheck() {
        if (!monitoring || !AppPrefs.pollingEnabled(this)) {
            PollScheduler.cancel(this)
            return
        }

        val currentNetworks = queryWifiNetworks()
        val currentConnected = currentNetworks.isNotEmpty()
        if (currentConnected != wifiConnected) {
            wifiNetworks.clear()
            wifiNetworks.addAll(currentNetworks)
            setWifiConnected(currentConnected, fromPolling = true)
        }

        EventLog.add(
            this,
            "Додаткова перевірка Wi-Fi: ${if (currentConnected) "підключено" else "не підключено"}."
        )
        PollScheduler.schedule(this, AppPrefs.pollingIntervalMinutes(this))
    }

    private fun updatePollingSchedule() {
        if (!monitoring || !AppPrefs.pollingEnabled(this)) {
            PollScheduler.cancel(this)
            return
        }
        PollScheduler.schedule(this, AppPrefs.pollingIntervalMinutes(this))
    }

    private fun startSiren() {
        if (sirenPlayer != null) return

        val player = MediaPlayer()
        sirenPlayer = player
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        try {
            player.setAudioAttributes(audioAttributes)
            player.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)

            val selectedPath = AppPrefs.soundPath(this)
            if (!selectedPath.isNullOrBlank() && File(selectedPath).isFile) {
                player.setDataSource(this, Uri.fromFile(File(selectedPath)))
            } else {
                val defaultSound = Uri.parse("android.resource://$packageName/${R.raw.default_alarm}")
                player.setDataSource(this, defaultSound)
            }

            player.isLooping = true
            player.setOnPreparedListener { preparedPlayer ->
                if (sirenPlayer !== preparedPlayer) return@setOnPreparedListener
                val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
                if (!keyguard.isKeyguardLocked) {
                    stopSiren("Телефон розблоковано до початку відтворення — сирену скасовано.")
                    return@setOnPreparedListener
                }
                try {
                    preparedPlayer.start()
                    AppPrefs.setSirenActive(this, true)
                    EventLog.add(this, "Сирену запущено.")
                    updateNotification()
                } catch (exception: Exception) {
                    stopSiren("Не вдалося відтворити сирену: ${exception.message ?: exception.javaClass.simpleName}")
                }
            }
            player.setOnErrorListener { mediaPlayer, what, extra ->
                if (sirenPlayer === mediaPlayer) {
                    sirenPlayer = null
                    AppPrefs.setSirenActive(this, false)
                    EventLog.add(this, "Помилка відтворення аудіо (код $what/$extra).")
                    updateNotification()
                }
                mediaPlayer.release()
                true
            }
            player.prepareAsync()
        } catch (exception: Exception) {
            sirenPlayer = null
            AppPrefs.setSirenActive(this, false)
            try {
                player.release()
            } catch (_: Exception) {
            }
            EventLog.add(this, "Помилка запуску сирени: ${exception.message ?: exception.javaClass.simpleName}")
            updateNotification()
        }
    }

    private fun stopSiren(reason: String) {
        val player = sirenPlayer ?: return
        val wasPlaying = AppPrefs.sirenActive(this)
        sirenPlayer = null
        try {
            player.setOnPreparedListener(null)
            player.setOnErrorListener(null)
            if (wasPlaying) player.stop()
        } catch (_: Exception) {
        }
        try {
            player.release()
        } catch (_: Exception) {
        }
        AppPrefs.setSirenActive(this, false)
        EventLog.add(this, reason)
        updateNotification()
    }

    private fun stopMonitoring() {
        val wasMonitoring = monitoring || AppPrefs.monitoringEnabled(this)
        monitoring = false
        AppPrefs.setMonitoringEnabled(this, false)
        PollScheduler.cancel(this)

        if (networkCallbackRegistered) {
            try {
                connectivityManager.unregisterNetworkCallback(wifiCallback)
            } catch (_: Exception) {
            }
            networkCallbackRegistered = false
        }
        unregisterDeviceStateReceiver()

        if (sirenPlayer != null) stopSiren("Моніторинг зупинено — сирену вимкнено.")
        AppPrefs.setWifiConnected(this, false)
        AppPrefs.setSirenActive(this, false)
        if (wasMonitoring) EventLog.add(this, "Моніторинг зупинено вручну.")

        stopForeground(STOP_FOREGROUND_REMOVE)
        foregroundStarted = false
        stopSelf()
    }

    override fun onDestroy() {
        if (networkCallbackRegistered) {
            try {
                connectivityManager.unregisterNetworkCallback(wifiCallback)
            } catch (_: Exception) {
            }
            networkCallbackRegistered = false
        }
        unregisterDeviceStateReceiver()
        sirenPlayer?.let {
            try {
                it.release()
            } catch (_: Exception) {
            }
        }
        sirenPlayer = null
        isRunning = false
        sendBroadcast(Intent(ACTION_STATUS_CHANGED).setPackage(packageName))
        super.onDestroy()
    }
}
