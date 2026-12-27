package com.ostify.app

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Process

data class InstalledApp(val label: String, val packageName: String)

fun launchableApps(context: Context): List<InstalledApp> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(intent, 0)
        .map { InstalledApp(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
        .filter { it.packageName != context.packageName }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
}

fun hasUsageAccess(context: Context): Boolean {
    val ops = context.getSystemService(AppOpsManager::class.java)
    @Suppress("DEPRECATION") // unsafeCheckOpNoThrow is the only query available down to API 29.
    val mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
    return mode == AppOpsManager.MODE_ALLOWED
}

/** Reports the most recently resumed app from usage events. Reads package names only. */
class ForegroundAppSource(context: Context) {
    private val usage = context.getSystemService(UsageStatsManager::class.java)
    private var since = System.currentTimeMillis() - 60 * 60 * 1000
    private var latest: String? = null

    fun current(): String? {
        val now = System.currentTimeMillis()
        val events = usage.queryEvents(since, now) ?: return latest
        val event = UsageEvents.Event()
        while (events.getNextEvent(event)) {
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) latest = event.packageName
        }
        since = now - 1000 // Overlap so late-written events are not missed.
        return latest
    }
}
