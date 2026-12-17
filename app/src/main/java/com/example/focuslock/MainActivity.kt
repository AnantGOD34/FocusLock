package com.example.focuslock

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Process
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import java.time.LocalDate
import java.time.ZoneId

data class AppEntry(
    val name: String,
    val packageName: String,
    val icon: Drawable
)

class MainActivity : AppCompatActivity() {

    private lateinit var tvTimer: TextView
    private lateinit var tvStreak: TextView
    private lateinit var switchStrictMode: Switch
    private lateinit var switchShortsBlocker: Switch
    private lateinit var etDailyLimitMins: EditText
    private lateinit var listApps: ListView

    private var timer: CountDownTimer? = null
    private var selectedMinutes = 25
    private var isRunning = false
    private val blockedApps = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvTimer = findViewById(R.id.tvTimer)
        tvStreak = findViewById(R.id.tvStreak)
        switchStrictMode = findViewById(R.id.switchStrictMode)
        switchShortsBlocker = findViewById(R.id.switchShortsBlocker)
        etDailyLimitMins = findViewById(R.id.etDailyLimitMins)
        listApps = findViewById(R.id.listApps)

        val prefs = getSharedPreferences("FocusLockPrefs", Context.MODE_PRIVATE)
        blockedApps.addAll(prefs.getStringSet("blocked_apps", emptySet()) ?: emptySet())
        switchShortsBlocker.isChecked = prefs.getBoolean("block_shorts", true)
        etDailyLimitMins.setText(prefs.getInt("daily_limit_mins", 15).toString())
        updateStreakUI()

        findViewById<Button>(R.id.btnPomodoro).setOnClickListener {
            if (!isRunning) { selectedMinutes = 25; tvTimer.text = "25:00" }
        }
        findViewById<Button>(R.id.btnDeepFocus).setOnClickListener {
            if (!isRunning) { selectedMinutes = 60; tvTimer.text = "60:00" }
        }
        findViewById<Button>(R.id.btnQuickFocus).setOnClickListener {
            if (!isRunning) { selectedMinutes = 5; tvTimer.text = "05:00" }
        }

        findViewById<Button>(R.id.btnStart).setOnClickListener { startFocus() }
        findViewById<Button>(R.id.btnStop).setOnClickListener { stopFocus() }
        findViewById<Button>(R.id.btnAccessibility).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        findViewById<Button>(R.id.btnUsageAccess).setOnClickListener {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }

        switchShortsBlocker.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("block_shorts", checked).apply()
        }

        etDailyLimitMins.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) saveDailyLimit()
        }

        loadInstalledApps()
    }

    private fun saveDailyLimit() {
        val mins = etDailyLimitMins.text.toString().toIntOrNull()?.coerceAtLeast(1) ?: 15
        etDailyLimitMins.setText(mins.toString())
        getSharedPreferences("FocusLockPrefs", Context.MODE_PRIVATE)
            .edit()
            .putInt("daily_limit_mins", mins)
            .apply()
    }

    private fun updateStreakUI() {
        val prefs = getSharedPreferences("FocusLockPrefs", Context.MODE_PRIVATE)
        val count = prefs.getInt("sessions_completed", 0)
        tvStreak.text = "$count Sessions"
    }

    private fun startFocus() {
        if (isRunning) return
        saveDailyLimit()
        isRunning = true
        val endTime = System.currentTimeMillis() + selectedMinutes * 60 * 1000L
        val prefs = getSharedPreferences("FocusLockPrefs", Context.MODE_PRIVATE)
        prefs.edit()
            .putLong("lock_until", endTime)
            .putBoolean("strict_mode", switchStrictMode.isChecked)
            .apply()

        switchStrictMode.isEnabled = false
        Toast.makeText(this, "Focus session started", Toast.LENGTH_SHORT).show()

        timer = object : CountDownTimer(selectedMinutes * 60 * 1000L, 1000L) {
            override fun onTick(ms: Long) {
                val mins = (ms / 1000) / 60
                val secs = (ms / 1000) % 60
                tvTimer.text = String.format("%02d:%02d", mins, secs)
            }

            override fun onFinish() {
                isRunning = false
                switchStrictMode.isEnabled = true
                tvTimer.text = String.format("%02d:00", selectedMinutes)
                val completed = prefs.getInt("sessions_completed", 0) + 1
                prefs.edit()
                    .putLong("lock_until", 0L)
                    .putBoolean("strict_mode", false)
                    .putInt("sessions_completed", completed)
                    .apply()
                updateStreakUI()
                Toast.makeText(this@MainActivity, "Focus session complete", Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun stopFocus() {
        val prefs = getSharedPreferences("FocusLockPrefs", Context.MODE_PRIVATE)
        val strictActive = prefs.getBoolean("strict_mode", false) &&
            System.currentTimeMillis() < prefs.getLong("lock_until", 0L)
        if (strictActive) {
            Toast.makeText(this, "Strict Mode is active until the timer ends", Toast.LENGTH_SHORT).show()
            return
        }
        timer?.cancel()
        isRunning = false
        switchStrictMode.isEnabled = true
        tvTimer.text = String.format("%02d:00", selectedMinutes)
        prefs.edit().putLong("lock_until", 0L).apply()
    }

    private fun hasUsageStatsPermission(): Boolean {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun getTodayUsedMinutesMap(): Map<String, Long> {
        if (!hasUsageStatsPermission()) return emptyMap()
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val start = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val end = System.currentTimeMillis()
        val stats = usm.queryAndAggregateUsageStats(start, end)
        return stats.mapValues { (_, usage) -> usage.totalTimeInForeground / 60_000L }
    }

    private fun loadInstalledApps() {
        val pm = packageManager
        val usedMap = getTodayUsedMinutesMap()
        val apps = pm.getInstalledApplications(0)
            .filter {
                (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 ||
                    it.packageName.contains("youtube") ||
                    it.packageName.contains("instagram") ||
                    it.packageName.contains("chrome")
            }
            .filter { it.packageName != packageName }
            .map {
                AppEntry(
                    name = pm.getApplicationLabel(it).toString(),
                    packageName = it.packageName,
                    icon = pm.getApplicationIcon(it)
                )
            }
            .sortedBy { it.name.lowercase() }

        val prefs = getSharedPreferences("FocusLockPrefs", Context.MODE_PRIVATE)
        listApps.adapter = object : BaseAdapter() {
            override fun getCount() = apps.size
            override fun getItem(pos: Int) = apps[pos]
            override fun getItemId(pos: Int) = pos.toLong()
            override fun getView(pos: Int, convertView: View?, parent: ViewGroup): View {
                val view = convertView ?: LayoutInflater.from(this@MainActivity)
                    .inflate(R.layout.item_app, parent, false)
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
}
