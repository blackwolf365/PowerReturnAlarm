package ua.blackwolf.powerreturnalarm

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.IOException

class MainActivity : Activity() {
    companion object {
        private const val REQUEST_AUDIO = 2101
        private const val REQUEST_NOTIFICATIONS = 2102
        private val POLL_INTERVALS = listOf(5, 10, 15, 30)
    }

    private lateinit var statusText: TextView
    private lateinit var soundText: TextView
    private lateinit var pollingCheck: CheckBox
    private lateinit var intervalSpinner: Spinner
    private lateinit var logText: TextView
    private lateinit var logScroll: ScrollView
    private var darkTheme = false
    private lateinit var startButton: Button
    private lateinit var stopButton: Button

    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshScreen()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        darkTheme = AppPrefs.darkTheme(this)
        setTheme(if (darkTheme) R.style.AppTheme_Dark else R.style.AppTheme)
        super.onCreate(savedInstanceState)
        createNotificationChannel()
        buildInterface()
        loadSettings()
        refreshScreen()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(WifiMonitorService.ACTION_STATUS_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(statusReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(statusReceiver, filter)
        }
    }

    override fun onStop() {
        try {
            unregisterReceiver(statusReceiver)
        } catch (_: IllegalArgumentException) {
        }
        super.onStop()
    }

    private fun buildInterface() {
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(28))
        }
        scroll.addView(content)
        setContentView(scroll)
        if (Build.VERSION.SDK_INT >= 30) {
            scroll.setOnApplyWindowInsetsListener { _, windowInsets ->
                val safeInsets = windowInsets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                content.setPadding(
                    dp(20) + safeInsets.left,
                    dp(22) + safeInsets.top,
                    dp(20) + safeInsets.right,
                    dp(28) + safeInsets.bottom
                )
                windowInsets
            }
        }

        scroll.setBackgroundColor(themeColor(0xFFF3F5F7L, 0xFF121820L))

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "Wi-Fi Alarm"
            textSize = 27f
            setTextColor(themeColor(0xFF18212BL, 0xFFE6EDF3L))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        header.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val themeButton = TextView(this).apply {
            text = if (darkTheme) "☀️" else "🌙"
            textSize = 24f
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(5), dp(4), dp(5))
            contentDescription = if (darkTheme) "Увімкнути світлу тему" else "Увімкнути темну тему"
            isClickable = true
            isFocusable = true
            setBackgroundResource(android.R.drawable.list_selector_background)
            setOnClickListener {
                AppPrefs.setDarkTheme(this@MainActivity, !AppPrefs.darkTheme(this@MainActivity))
                recreate()
            }
        }
        header.addView(themeButton, LinearLayout.LayoutParams(dp(48), dp(48)))
        content.addView(header, matchWrap())

        statusText = TextView(this).apply {
            textSize = 16f
            setTextColor(themeColor(0xFF315E8AL, 0xFF8AB4F8L))
            setPadding(0, dp(14), 0, dp(16))
        }
        content.addView(statusText, matchWrap())

        startButton = Button(this).apply {
            text = "Запустити моніторинг"
            setOnClickListener { requestPermissionAndStart() }
        }
        content.addView(startButton, matchWrap())

        stopButton = Button(this).apply {
            text = "Зупинити моніторинг"
            setOnClickListener { stopMonitoring() }
        }
        content.addView(stopButton, withTopMargin(matchWrap(), 4))

        addSectionTitle(content, "Звук сирени")
        val chooseSoundButton = Button(this).apply {
            text = "Вибрати аудіофайл"
            setOnClickListener { chooseAudioFile() }
        }
        content.addView(chooseSoundButton, matchWrap())

        soundText = TextView(this).apply {
            textSize = 13f
            setTextColor(themeColor(0xFF52606DL, 0xFFB3C0CCL))
            setPadding(0, dp(5), 0, dp(8))
        }
        content.addView(soundText, matchWrap())

        addSectionTitle(content, "Додаткова перевірка")
        pollingCheck = CheckBox(this).apply {
            text = "Увімкнути періодичне опитування Wi-Fi"
            textSize = 15f
        }
        content.addView(pollingCheck, matchWrap())

        intervalSpinner = Spinner(this).apply {
            val labels = POLL_INTERVALS.map { "$it хвилин" }
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_item,
                labels
            ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        }
        content.addView(intervalSpinner, matchWrap())

        val pollingNote = TextView(this).apply {
            text = "Вимкнено за замовчуванням. Android може відкладати перевірки під час енергозбереження."
            textSize = 12f
            setTextColor(themeColor(0xFF687581L, 0xFFA0ACB8L))
            setPadding(0, dp(4), 0, dp(8))
        }
        content.addView(pollingNote, matchWrap())

        pollingCheck.setOnCheckedChangeListener { _, checked ->
            intervalSpinner.isEnabled = checked
            savePollingSettings()
        }
        intervalSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                savePollingSettings()
            }

            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
        }

        addSectionTitle(content, "Журнал подій")
        logText = TextView(this).apply {
            textSize = 12f
            setTextColor(themeColor(0xFF34404BL, 0xFFD9E2ECL))
            setPadding(dp(10), dp(10), dp(10), dp(10))
            typeface = android.graphics.Typeface.MONOSPACE
            text = "Подій поки немає."
            setTextIsSelectable(true)
        }
        logScroll = ScrollView(this).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = true
            setBackgroundColor(themeColor(0xFFF0F2F4L, 0xFF202A35L))
            addView(logText)
        }
        content.addView(logScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(190)
        ))

        val logButtons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val copyLogButton = Button(this).apply {
            text = "Копіювати"
            setOnClickListener { copyEventLog() }
        }
        val clearLogButton = Button(this).apply {
            text = "Очистити"
            setOnClickListener { confirmClearEventLog() }
        }
        val copyParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        copyParams.marginEnd = dp(5)
        logButtons.addView(copyLogButton, copyParams)
        val clearParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        clearParams.marginStart = dp(5)
        logButtons.addView(clearLogButton, clearParams)
        content.addView(logButtons, withTopMargin(matchWrap(), 2))
    }

    private fun addSectionTitle(parent: LinearLayout, text: String) {
        val view = TextView(this).apply {
            this.text = text
            textSize = 18f
            setTextColor(themeColor(0xFF18212BL, 0xFFE6EDF3L))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(0, dp(20), 0, dp(6))
        }
        parent.addView(view, matchWrap())
    }

    private fun loadSettings() {
        pollingCheck.isChecked = AppPrefs.pollingEnabled(this)
        val interval = AppPrefs.pollingIntervalMinutes(this)
        intervalSpinner.setSelection(POLL_INTERVALS.indexOf(interval).coerceAtLeast(0))
        intervalSpinner.isEnabled = pollingCheck.isChecked
        refreshSoundName()
    }

    private fun savePollingSettings() {
        if (!::pollingCheck.isInitialized || !::intervalSpinner.isInitialized) return
        val interval = POLL_INTERVALS.getOrElse(intervalSpinner.selectedItemPosition) { 5 }
        AppPrefs.setPolling(this, pollingCheck.isChecked, interval)
        if (WifiMonitorService.isRunning) {
            startService(
                Intent(this, WifiMonitorService::class.java)
                    .setAction(WifiMonitorService.ACTION_UPDATE_POLLING)
            )
        }
    }

    private fun refreshSoundName() {
        val name = AppPrefs.soundName(this)
        soundText.text = if (name.isNullOrBlank()) {
            "Зараз використовується стандартний сигнал застосунку."
        } else {
            "Вибрано: $name"
        }
    }

    private fun refreshScreen() {
        if (!::statusText.isInitialized) return
        if (!WifiMonitorService.isRunning) {
            statusText.text = "Моніторинг не запущено"
            statusText.setTextColor(themeColor(0xFF687581L, 0xFFA0ACB8L))
        } else {
            val siren = AppPrefs.sirenActive(this)
            val wifi = AppPrefs.wifiConnected(this)
            statusText.text = when {
                siren -> "Сирена активна"
                wifi -> "Моніторинг активний · Wi-Fi підключено"
                else -> "Моніторинг активний · очікування Wi-Fi"
            }
            statusText.setTextColor(if (siren) themeColor(0xFFB3261EL, 0xFFFF7B72L) else themeColor(0xFF315E8AL, 0xFF8AB4F8L))
        }
        startButton.isEnabled = !WifiMonitorService.isRunning
        stopButton.isEnabled = WifiMonitorService.isRunning
        logText.text = EventLog.read(this)
    }

    private fun requestPermissionAndStart() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_NOTIFICATIONS
            )
            return
        }

        if (!notificationsEnabled()) {
            Toast.makeText(
                this,
                "Дозволь сповіщення для Wi-Fi Alarm у налаштуваннях Android.",
                Toast.LENGTH_LONG
            ).show()
            val settingsIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            startActivity(settingsIntent)
            return
        }
        startMonitoringService()
    }

    private fun notificationsEnabled(): Boolean {
        val manager = getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = manager.getNotificationChannel("wifi_monitoring")
            if (channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE) return false
        }
        return true
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_NOTIFICATIONS) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                if (notificationsEnabled()) startMonitoringService()
            } else {
                Toast.makeText(
                    this,
                    "Для індикатора роботи потрібен дозвіл на сповіщення.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun startMonitoringService() {
        val intent = Intent(this, WifiMonitorService::class.java)
            .setAction(WifiMonitorService.ACTION_START)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
        refreshScreen()
    }

    private fun stopMonitoring() {
        startService(
            Intent(this, WifiMonitorService::class.java)
                .setAction(WifiMonitorService.ACTION_STOP)
        )
        refreshScreen()
    }

    private fun copyEventLog() {
        val text = EventLog.read(this)
        if (text == "Подій поки немає.") {
            Toast.makeText(this, "Журнал порожній.", Toast.LENGTH_SHORT).show()
            return
        }
        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("Wi-Fi Alarm — журнал подій", text))
        Toast.makeText(this, "Журнал скопійовано.", Toast.LENGTH_SHORT).show()
    }

    private fun confirmClearEventLog() {
        AlertDialog.Builder(this)
            .setTitle("Очистити журнал подій?")
            .setMessage("Усі записи буде видалено.")
            .setNegativeButton("Скасувати", null)
            .setPositiveButton("Очистити") { _, _ ->
                EventLog.clear(this)
                refreshScreen()
                Toast.makeText(this, "Журнал очищено.", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun chooseAudioFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
        }
        startActivityForResult(intent, REQUEST_AUDIO)
    }

    @Deprecated("Uses the platform document picker for compatibility without extra libraries")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_AUDIO || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            val displayName = queryDisplayName(uri) ?: "custom_audio"
            val extension = displayName.substringAfterLast('.', "audio")
                .filter { it.isLetterOrDigit() }
                .take(8)
                .ifBlank { "audio" }
            val destination = File(filesDir, "selected_siren.$extension")
            val input = contentResolver.openInputStream(uri)
                ?: throw IOException("Не вдалося відкрити вибраний файл")
            input.use { source ->
                destination.outputStream().use { output -> source.copyTo(output) }
            }
            AppPrefs.setSound(this, destination.absolutePath, displayName)
            refreshSoundName()
            Toast.makeText(this, "Аудіофайл вибрано.", Toast.LENGTH_SHORT).show()
        } catch (exception: Exception) {
            Toast.makeText(
                this,
                "Не вдалося скопіювати аудіофайл: ${exception.message ?: "помилка"}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        var cursor: Cursor? = null
        return try {
            cursor = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            if (cursor != null && cursor.moveToFirst()) {
                cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
            } else null
        } finally {
            cursor?.close()
        }
    }

    private fun themeColor(light: Long, dark: Long): Int =
        (if (darkTheme) dark else light).toInt()

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun matchWrap() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )

    private fun withTopMargin(params: LinearLayout.LayoutParams, margin: Int): LinearLayout.LayoutParams {
        params.topMargin = dp(margin)
        return params
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = android.app.NotificationChannel(
                "wifi_monitoring",
                "Моніторинг Wi-Fi",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Індикатор активного моніторингу Wi-Fi"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
}
