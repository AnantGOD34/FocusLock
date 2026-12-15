package com.example.focuslock

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.CountDownTimer
import android.provider.Settings
import android.widget.*
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var lvInstalledApps: ListView
    private lateinit var tvTimerStatus: TextView
    private lateinit var etMinutes: EditText
    private var countDownTimer: CountDownTimer? = null

    private val appNames = mutableListOf<String>()
    private val appPackages = mutableListOf<String>()
    private val selectedPackages = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        lvInstalledApps = findViewById(R.id.lvInstalledApps)
        tvTimerStatus = findViewById(R.id.tvTimerStatus)
        etMinutes = findViewById(R.id.etMinutes)
        val btnEnablePermission: Button = findViewById(R.id.btnEnablePermission)
        val btnStartFocus: Button = findViewById(R.id.btnStartFocus)

        selectedPackages.addAll(FocusManager.getBlockedApps(this))

        btnEnablePermission.setOnClickListener {
            Toast.makeText(this, "Find 'FocusLock' in Installed Services and turn it ON", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        scanInstalledApps()

        btnStartFocus.setOnClickListener {
            val mins = etMinutes.text.toString().toIntOrNull()
            if (mins == null || mins <= 0) {
                Toast.makeText(this, "Enter valid minutes", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (selectedPackages.isEmpty()) {
                Toast.makeText(this, "Select at least one app to block", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            FocusManager.saveBlockedApps(this, selectedPackages)
            FocusManager.startTimer(this, mins)
            startCountdownUI()
        }

        if (FocusManager.isFocusActive(this)) {
            startCountdownUI()
        }
    }

    private fun scanInstalledApps() {
        val pm = packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolvedApps = pm.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)

        for (resolveInfo in resolvedApps) {
            val pkgName = resolveInfo.activityInfo.packageName
            if (pkgName == packageName) continue

            val label = resolveInfo.loadLabel(pm).toString()
            appNames.add(label)
            appPackages.add(pkgName)
        }

        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_multiple_choice, appNames)
        lvInstalledApps.choiceMode = ListView.CHOICE_MODE_MULTIPLE
        lvInstalledApps.adapter = adapter

        for (i in appPackages.indices) {
            if (selectedPackages.contains(appPackages[i])) {
                lvInstalledApps.setItemChecked(i, true)
            }
        }

        lvInstalledApps.setOnItemClickListener { _, _, position, _ ->
            val pkg = appPackages[position]
            if (lvInstalledApps.isItemChecked(position)) {
                selectedPackages.add(pkg)
            } else {
                selectedPackages.remove(pkg)
            }
            FocusManager.saveBlockedApps(this, selectedPackages)
        }
    }

    private fun startCountdownUI() {
        countDownTimer?.cancel()
        val remaining = FocusManager.getRemainingMillis(this)

        countDownTimer = object : CountDownTimer(remaining, 1000) {
            override fun onTick(millisUntilFinished: Long) {
                val mins = (millisUntilFinished / 1000) / 60
                val secs = (millisUntilFinished / 1000) % 60
                tvTimerStatus.text = String.format("Status: FOCUSING (%02d:%02d left)", mins, secs)
            }

            override fun onFinish() {
                tvTimerStatus.text = "Status: Idle (Session Complete!)"
            }
        }.start()
    }
}
