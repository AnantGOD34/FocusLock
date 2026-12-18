package com.example.focuslock

import android.accessibilityservice.AccessibilityService
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class AppBlockerService : AccessibilityService() {

    private var lastBlockTimeMs = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg == packageName) return

        val now = System.currentTimeMillis()
        if (now - lastBlockTimeMs < 700L) return

        val prefs = getSharedPreferences("FocusLockPrefs", Context.MODE_PRIVATE)
        val blockedApps = prefs.getStringSet("blocked_apps", emptySet()) ?: emptySet()
        val blockedSites = prefs.getStringSet("blocked_sites", emptySet()) ?: emptySet()
        val focusActive = now < prefs.getLong("lock_until", 0L)
        val blockShorts = prefs.getBoolean("block_shorts", true)
        val youtubeStudy = prefs.getBoolean("youtube_study", false)
        val dailyLimitMins = prefs.getInt("daily_limit_mins", 15).coerceAtLeast(1)

        val scheduleActive = isWithinSchedule(
            prefs.getBoolean("schedule_enabled", false),
            prefs.getInt("schedule_start", 18),
            prefs.getInt("schedule_end", 21)
        )

        val root = rootInActiveWindow
        val shouldBlockApp = blockedApps.contains(pkg) &&
            (focusActive || scheduleActive || getTodayUsedMinutes(pkg) >= dailyLimitMins)

        val shouldBlockShort = blockShorts && isShortVideoScreen(pkg, root)
        val shouldBlockYtFeed = youtubeStudy && pkg == "com.google.android.youtube" &&
            hasTextOrDescription(root, listOf("home", "shorts", "subscriptions"))
        val shouldBlockSite = pkg.contains("chrome") && blockedSites.isNotEmpty() &&
            hasTextOrDescription(root, blockedSites.toList())

        if (shouldBlockApp || shouldBlockShort || shouldBlockYtFeed || shouldBlockSite) {
            lastBlockTimeMs = now
            performGlobalAction(GLOBAL_ACTION_HOME)
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        }
    }

    private fun isWithinSchedule(enabled: Boolean, startHour: Int, endHour: Int): Boolean {
        if (!enabled) return false
        val hour = LocalTime.now().hour
        return if (startHour <= endHour) hour in startHour until endHour else (hour >= startHour || hour < endHour)
    }

    private fun getTodayUsedMinutes(pkg: String): Long {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return 0L
        val start = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return (usm.queryAndAggregateUsageStats(start, System.currentTimeMillis())[pkg]?.totalTimeInForeground ?: 0L) / 60_000L
    }

    private fun isShortVideoScreen(pkg: String, root: AccessibilityNodeInfo?): Boolean {
        root ?: return false
        return when (pkg) {
            "com.google.android.youtube" -> hasTextOrDescription(root, listOf("shorts", "create a short"))
            "com.instagram.android" -> hasTextOrDescription(root, listOf("reels"))
            "com.snapchat.android" -> hasTextOrDescription(root, listOf("spotlight"))
            "com.facebook.katana" -> hasTextOrDescription(root, listOf("reels"))
            else -> false
        }
    }

    private fun hasTextOrDescription(node: AccessibilityNodeInfo?, keywords: List<String>): Boolean {
        node ?: return false
        val text = node.text?.toString()?.lowercase().orEmpty()
        val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
        if (keywords.any { text.contains(it) || desc.contains(it) }) return true
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (hasTextOrDescription(child, keywords)) return true
        }
        return false
    }

    override fun onInterrupt() = Unit
}
