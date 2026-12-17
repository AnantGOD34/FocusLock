package com.example.focuslock

import android.accessibilityservice.AccessibilityService
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.time.LocalDate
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
        val focusActive = now < prefs.getLong("lock_until", 0L)
        val blockShorts = prefs.getBoolean("block_shorts", true)
        val dailyLimitMins = prefs.getInt("daily_limit_mins", 15).coerceAtLeast(1)

        val shouldBlockWholeApp = blockedApps.contains(pkg) &&
            (focusActive || getTodayUsedMinutes(pkg) >= dailyLimitMins)

        val shouldBlockShortFeed = blockShorts && isShortVideoScreen(pkg, rootInActiveWindow)

        if (shouldBlockWholeApp || shouldBlockShortFeed) {
            lastBlockTimeMs = now
            performGlobalAction(GLOBAL_ACTION_HOME)
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        }
    }

    private fun getTodayUsedMinutes(pkg: String): Long {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return 0L
        val start = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val end = System.currentTimeMillis()
        val stats = usm.queryAndAggregateUsageStats(start, end)
        return (stats[pkg]?.totalTimeInForeground ?: 0L) / 60_000L
    }

    private fun isShortVideoScreen(pkg: String, root: AccessibilityNodeInfo?): Boolean {
        root ?: return false
        return when (pkg) {
            "com.google.android.youtube" -> hasTextOrDescription(root, listOf("shorts", "create a short"))
            "com.instagram.android" -> hasTextOrDescription(root, listOf("reels"))
            else -> false
        }
    }

    private fun hasTextOrDescription(node: AccessibilityNodeInfo, keywords: List<String>): Boolean {
        val text = node.text?.toString()?.lowercase().orEmpty()
        val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
        if (keywords.any { text.contains(it) || desc.contains(it) }) {
            return true
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (hasTextOrDescription(child, keywords)) {
                return true
            }
        }
        return false
    }

    override fun onInterrupt() = Unit
}
