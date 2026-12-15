package com.example.focuslock

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

class AppBlockerService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val openedPackage = event.packageName?.toString() ?: return

            if (openedPackage == packageName || openedPackage == "com.android.systemui") return

            if (FocusManager.isFocusActive(this)) {
                val blockedApps = FocusManager.getBlockedApps(this)
                if (blockedApps.contains(openedPackage)) {
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    Toast.makeText(this, "App blocked! Stay focused on studying.", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    override fun onInterrupt() {
    }
}
