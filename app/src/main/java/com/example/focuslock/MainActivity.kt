package com.example.focuslock

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

data class AppEntry(val name: String, val packageName: String, val icon: Drawable)

class MainActivity : AppCompatActivity() {

    private lateinit var tvTimer: TextView
    private lateinit var tvTimerSubtitle: TextView
    private lateinit var tvStreak: TextView
    private lateinit var switchStrictMode: Switch
    private lateinit var switchFocusSound: Switch
    private lateinit var switchShortsBlocker: Switch
    private lateinit var switchYoutubeStudy: Switch
    private lateinit var switchSchedule: Switch
    private lateinit var etDailyLimitMins: EditText
    private lateinit var etStartHour: EditText
    private lateinit var etEndHour: EditText
    private lateinit var etBlockedSite: EditText
    private lateinit var tvBlockedSites: TextView
    private lateinit var listApps: ListView
    private lateinit var tvTotalUsage: TextView
    private lateinit var tvStatsBreakdown: TextView

    private var timer: CountDownTimer? = null
    private var stopwatchHandler = Handler(Looper.getMainLooper())
    private var stopwatchSeconds = 0
    private var selectedMinutes = 25
    private var mode = "timer" // timer, pomodoro, stopwatch
    private var isRunning = false
    private val blockedApps = mutableSetOf<String>()
    private val blockedSites = mutableSetOf<String>()
    private var noiseTrack: AudioTrack? = null
    private var isNoisePlaying = false

    private val stopwatchRunnable = object : Runnable {
        override fun run() {
            if (isRunning && mode == "stopwatch") {
                stopwatchSeconds++
                val m = stopwatchSeconds / 60
                val s = stopwatchSeconds % 60
                tvTimer.text = String.format("%02d:%02d", m, s)
                stopwatchHandler.postDelayed(this, 1000L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvTimer = findViewById(R.id.tvTimer)
        tvTimerSubtitle = findViewById(R.id.tvTimerSubtitle)
        tvStreak = findViewById(R.id.tvStreak)
        switchStrictMode = findViewById(R.id.switchStrictMode)
        switchFocusSound = findViewById(R.id.switchFocusSound)
        switchShortsBlocker = findViewById(R.id.switchShortsBlocker)
        switchYoutubeStudy = findViewById(R.id.switchYoutubeStudy)
        switchSchedule = findViewById(R.id.switchSchedule)
        etDailyLimitMins = findViewById(R.id.etDailyLimitMins)
        etStartHour = findViewById(R.id.etStartHour)
        etEndHour = findViewById(R.id.etEndHour)
        etBlockedSite = findViewById(R.id.etBlockedSite)
        tvBlockedSites = findViewById(R.id.tvBlockedSites)
        listApps = findViewById(R.id.listApps)
        tvTotalUsage = findViewById(R.id.tvTotalUsage)
        tvStatsBreakdown = findViewById(R.id.tvStatsBreakdown)

        val prefs = getSharedPreferences("FocusLockPrefs", Context.MODE_PRIVATE)
        blockedApps.addAll(prefs.getStringSet("blocked_apps", emptySet()) ?: emptySet())
        blockedSites.addAll(prefs.getStringSet("blocked_sites", emptySet()) ?: emptySet())
        switchShortsBlocker.isChecked = prefs.getBoolean("block_shorts", true)
        switchYoutubeStudy.isChecked = prefs.getBoolean("youtube_study", false)
        switchSchedule.isChecked = prefs.getBoolean("schedule_enabled", false)
        etStartHour.setText(prefs.getInt("schedule_start", 18).toString())
        etEndHour.setText(prefs.getInt("schedule_end", 21).toString())
        etDailyLimitMins.setText(prefs.getInt("daily_limit_mins", 15).toString())
        updateStreakUI()
        updateBlockedSitesText()
        applyTheme(prefs.getString("theme", "indigo") ?: "indigo")

        setupTabs()

        findViewById<Button>(R.id.btnModeTimer).setOnClickListener { setMode("timer") }
        findViewById<Button>(R.id.btnModePomodoro).setOnClickListener { setMode("pomodoro") }
        findViewById<Button>(R.id.btnModeStopwatch).setOnClickListener { setMode("stopwatch") }

        findViewById<Button>(R.id.btn15m).setOnClickListener { if (!isRunning) { selectedMinutes = 15; tvTimer.text = "15:00" } }
        findViewById<Button>(R.id.btn25m).setOnClickListener { if (!isRunning) { selectedMinutes = 25; tvTimer.text = "25:00" } }
        findViewById<Button>(R.id.btn60m).setOnClickListener { if (!isRunning) { selectedMinutes = 60; tvTimer.text = "60:00" } }

        findViewById<Button>(R.id.btnStart).setOnClickListener { startFocus() }
        findViewById<Button>(R.id.btnStop).setOnClickListener { stopFocus() }

        switchFocusSound.setOnCheckedChangeListener { _, checked ->
            if (checked) startFocusNoise() else stopFocusNoise()
        }

        findViewById<Button>(R.id.btnThemeIndigo).setOnClickListener { saveTheme("indigo") }
        findViewById<Button>(R.id.btnThemeCyan).setOnClickListener { saveTheme("cyan") }
        findViewById<Button>(R.id.btnThemeEmerald).setOnClickListener { saveTheme("emerald") }

        switchShortsBlocker.setOnCheckedChangeListener { _, c -> prefs.edit().putBoolean("block_shorts", c).apply() }
        switchYoutubeStudy.setOnCheckedChangeListener { _, c -> prefs.edit().putBoolean("youtube_study", c).apply() }

        findViewById<Button>(R.id.btnAddSite).setOnClickListener {
            val site = etBlockedSite.text.toString().trim().lowercase()
            if (site.isNotEmpty()) {
                blockedSites.add(site)
                prefs.edit().putStringSet("blocked_sites", HashSet(blockedSites)).apply()
                etBlockedSite.text.clear()
                updateBlockedSitesText()
            }
        }

        findViewById<Button>(R.id.btnSaveSchedule).setOnClickListener {
            val start = (etStartHour.text.toString().toIntOrNull() ?: 18).coerceIn(0, 23)
            val end = (etEndHour.text.toString().toIntOrNull() ?: 21).coerceIn(0, 23)
            val limit = (etDailyLimitMins.text.toString().toIntOrNull() ?: 15).coerceAtLeast(1)
            prefs.edit()
                .putBoolean("schedule_enabled", switchSchedule.isChecked)
                .putInt("schedule_start", start)
                .putInt("schedule_end", end)
                .putInt("daily_limit_mins", limit)
                .apply()
            Toast.makeText(this, "Schedule & limits saved", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnAccessibility).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        findViewById<Button>(R.id.btnUsageAccess).setOnClickListener {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }

        loadInstalledApps()
        refreshStats()
    }

    private fun setupTabs() {
        val tabFocus = findViewById<View>(R.id.tabFocus)
        val tabBlock = findViewById<View>(R.id.tabBlock)
        val tabSchedule = findViewById<View>(R.id.tabSchedule)
        val tabStats = findViewById<View>(R.id.tabStats)
        val navFocus = findViewById<Button>(R.id.navFocus)
        val navBlock = findViewById<Button>(R.id.navBlock)
        val navSchedule = findViewById<Button>(R.id.navSchedule)
        val navStats = findViewById<Button>(R.id.navStats)

        fun show(index: Int) {
            tabFocus.visibility = if (index == 0) View.VISIBLE else View.GONE
            tabBlock.visibility = if (index == 1) View.VISIBLE else View.GONE
            tabSchedule.visibility = if (index == 2) View.VISIBLE else View.GONE
            tabStats.visibility = if (index == 3) View.VISIBLE else View.GONE
            val active = Color.parseColor("#38BDF8")
            val idle = Color.parseColor("#94A3B8")
            navFocus.setTextColor(if (index == 0) active else idle)
            navBlock.setTextColor(if (index == 1) active else idle)
            navSchedule.setTextColor(if (index == 2) active else idle)
            navStats.setTextColor(if (index == 3) active else idle)
            if (index == 3) refreshStats()
        }

        navFocus.setOnClickListener { show(0) }
        navBlock.setOnClickListener { show(1) }
        navSchedule.setOnClickListener { show(2) }
        navStats.setOnClickListener { show(3) }
    }

    private fun saveTheme(name: String) {
        getSharedPreferences("FocusLockPrefs", Context.MODE_PRIVATE).edit().putString("theme", name).apply()
        applyTheme(name)
    }

    private fun applyTheme(name: String) {
        val color = when (name) {
            "cyan" -> "#0EA5E9"
            "emerald" -> "#10B981"
            else -> "#6366F1"
        }
        findViewById<Button>(R.id.btnStart).setBackgroundColor(Color.parseColor(color))
        tvTimer.setTextColor(Color.parseColor(if (name == "emerald") "#34D399" else "#38BDF8"))
    }

    private fun setMode(newMode: String) {
        if (isRunning) return
        mode = newMode
        val btnTimer = findViewById<Button>(R.id.btnModeTimer)
        val btnPomo = findViewById<Button>(R.id.btnModePomodoro)
        val btnStop = findViewById<Button>(R.id.btnModeStopwatch)
        btnTimer.setBackgroundColor(if (mode == "timer") Color.parseColor("#6366F1") else Color.TRANSPARENT)
        btnPomo.setBackgroundColor(if (mode == "pomodoro") Color.parseColor("#6366F1") else Color.TRANSPARENT)
        btnStop.setBackgroundColor(if (mode == "stopwatch") Color.parseColor("#6366F1") else Color.TRANSPARENT)
        when (mode) {
            "pomodoro" -> { selectedMinutes = 25; tvTimer.text = "25:00"; tvTimerSubtitle.text = "25m focus / 5m break" }
            "stopwatch" -> { stopwatchSeconds = 0; tvTimer.text = "00:00"; tvTimerSubtitle.text = "Count up session" }
            else -> { tvTimer.text = String.format("%02d:00", selectedMinutes); tvTimerSubtitle.text = "Ready to focus" }
        }
    }

    private fun startFocus() {
        if (isRunning) return
        isRunning = true
        val prefs = getSharedPreferences("FocusLockPrefs", Context.MODE_PRIVATE)
        if (mode == "stopwatch") {
            stopwatchSeconds = 0
            prefs.edit().putLong("lock_until", System.currentTimeMillis() + 6 * 3600_000L).putBoolean("strict_mode", switchStrictMode.isChecked).apply()
            tvTimerSubtitle.text = "Stopwatch active"
            stopwatchHandler.post(stopwatchRunnable)
            return
        }
        val endTime = System.currentTimeMillis() + selectedMinutes * 60 * 1000L
        prefs.edit().putLong("lock_until", endTime).putBoolean("strict_mode", switchStrictMode.isChecked).apply()
        switchStrictMode.isEnabled = false
        tvTimerSubtitle.text = if (switchStrictMode.isChecked) "Strict Mode locked" else "Focus session active"

        timer = object : CountDownTimer(selectedMinutes * 60 * 1000L, 1000L) {
            override fun onTick(ms: Long) {
                tvTimer.text = String.format("%02d:%02d", (ms / 1000) / 60, (ms / 1000) % 60)
            }
            override fun onFinish() {
                isRunning = false
                switchStrictMode.isEnabled = true
                val completed = prefs.getInt("sessions_completed", 0) + 1
                prefs.edit().putLong("lock_until", 0L).putBoolean("strict_mode", false).putInt("sessions_completed", completed).apply()
                updateStreakUI()
                tvTimer.text = String.format("%02d:00", selectedMinutes)
                tvTimerSubtitle.text = if (mode == "pomodoro") "Break time! Take 5m." else "Session complete!"
            }
        }.start()
    }

    private fun stopFocus() {
        val prefs = getSharedPreferences("FocusLockPrefs", Context.MODE_PRIVATE)
        if (prefs.getBoolean("strict_mode", false) && System.currentTimeMillis() < prefs.getLong("lock_until", 0L)) {
            Toast.makeText(this, "Strict Mode is ON! Finish the timer first.", Toast.LENGTH_SHORT).show()
            return
        }
        timer?.cancel()
        stopwatchHandler.removeCallbacks(stopwatchRunnable)
        isRunning = false
        switchStrictMode.isEnabled = true
        tvTimerSubtitle.text = "Ready to focus"
        tvTimer.text = if (mode == "stopwatch") "00:00" else String.format("%02d:00", selectedMinutes)
        prefs.edit().putLong("lock_until", 0L).apply()
    }

    private fun startFocusNoise() {
        if (isNoisePlaying) return
        isNoisePlaying = true
        Thread {
            val rate = 16000
            val bufSize = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(bufSize)
                .build()
            noiseTrack = track
            track.play()
            val buffer = ShortArray(bufSize / 2)
            var last = 0f
            while (isNoisePlaying) {
                for (i in buffer.indices) {
                    val white = Random.nextFloat() * 2f - 1f
                    last = (last + 0.08f * white) / 1.08f
                    buffer[i] = (last * 6000f).toInt().toShort()
                }
                track.write(buffer, 0, buffer.size)
            }
            track.stop()
            track.release()
        }.start()
    }

    private fun stopFocusNoise() {
        isNoisePlaying = false
    }

    private fun updateStreakUI() {
        val count = getSharedPreferences("FocusLockPrefs", Context.MODE_PRIVATE).getInt("sessions_completed", 0)
        tvStreak.text = "🔥 $count Streak"
    }

    private fun updateBlockedSitesText() {
        tvBlockedSites.text = if (blockedSites.isEmpty()) "Blocked sites: none" else "Blocked: ${blockedSites.joinToString(", ")}"
    }

    private fun hasUsageStatsPermission(): Boolean {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun getTodayUsedMinutesMap(): Map<String, Long> {
        if (!hasUsageStatsPermission()) return emptyMap()
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val start = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val stats = usm.queryAndAggregateUsageStats(start, System.currentTimeMillis())
        return stats.mapValues { (_, u) -> u.totalTimeInForeground / 60_000L }.filterValues { it > 0 }
    }

    private fun refreshStats() {
        val map = getTodayUsedMinutesMap()
        if (map.isEmpty()) {
            tvTotalUsage.text = "Total today: 0m"
            tvStatsBreakdown.text = "Enable Usage Access in the Schedule tab to view screen time."
            return
        }
        val total = map.values.sum()
        tvTotalUsage.text = "Total today: ${total / 60}h ${total % 60}m"
        val pm = packageManager
        val top = map.entries.sortedByDescending { it.value }.take(8).joinToString("\n") { (pkg, mins) ->
            val name = try { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { pkg }
            "• $name — ${mins}m"
        }
        tvStatsBreakdown.text = top
    }

    private fun loadInstalledApps() {
        val pm = packageManager
        val usedMap = getTodayUsedMinutesMap()
        val apps = pm.getInstalledApplications(0)
            .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 || it.packageName.contains("youtube") || it.packageName.contains("instagram") || it.packageName.contains("chrome") }
            .filter { it.packageName != packageName }
            .map { AppEntry(pm.getApplicationLabel(it).toString(), it.packageName, pm.getApplicationIcon(it)) }
            .sortedBy { it.name.lowercase() }

        val prefs = getSharedPreferences("FocusLockPrefs", Context.MODE_PRIVATE)
        listApps.adapter = object : BaseAdapter() {
            override fun getCount() = apps.size
            override fun getItem(pos: Int) = apps[pos]
            override fun getItemId(pos: Int) = pos.toLong()
            override fun getView(pos: Int, convertView: View?, parent: ViewGroup): View {
                val view = convertView ?: LayoutInflater.from(this@MainActivity).inflate(R.layout.item_app, parent, false)
                val app = apps[pos]
                val usedMins = usedMap[app.packageName] ?: 0L
                view.findViewById<ImageView>(R.id.imgAppIcon).setImageDrawable(app.icon)
                view.findViewById<TextView>(R.id.tvAppName).text = app.name
                view.findViewById<TextView>(R.id.tvAppMeta).text = "Today: ${usedMins}m"
                val cb = view.findViewById<CheckBox>(R.id.cbBlock)
                cb.setOnCheckedChangeListener(null)
                cb.isChecked = blockedApps.contains(app.packageName)
                cb.setOnCheckedChangeListener { _, checked ->
                    if (checked) blockedApps.add(app.packageName) else blockedApps.remove(app.packageName)
                    prefs.edit().putStringSet("blocked_apps", HashSet(blockedApps)).apply()
                }
                view.setOnClickListener { cb.toggle() }
                return view
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopFocusNoise()
        timer?.cancel()
        stopwatchHandler.removeCallbacks(stopwatchRunnable)
    }
}
