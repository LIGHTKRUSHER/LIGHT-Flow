package com.lightkrusher.flow

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process

/**
 * Foreground app detection shared by Auto Mode and the FPS overlay.
 * Primary source is UsageStats (cheap, no process spawn); Shizuku `dumpsys`
 * works as a fallback when usage access isn't available yet.
 */
object Foreground {
    private const val PKG_REGEX = "([A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+)/[A-Za-z0-9_.$]+"

    private var lastQueryEnd = 0L
    private var lastPkg: String? = null

    /** Returns true when this app already holds the Usage Access app-op. */
    fun hasUsageAccess(ctx: Context): Boolean = try {
        val appOps = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        @Suppress("DEPRECATION")
        val mode = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            ctx.packageName
        )
        mode == AppOpsManager.MODE_ALLOWED
    } catch (_: Throwable) {
        false
    }

    /** Grants Usage Access to LIGHT-Flow through Shizuku when possible. */
    fun ensureUsageAccess(ctx: Context): Boolean {
        if (hasUsageAccess(ctx)) return true
        if (!Shell.granted()) return false
        val r = Shell.exec("appops set ${ctx.packageName} GET_USAGE_STATS allow", 8000L)
        return r.ok || hasUsageAccess(ctx)
    }

    @Synchronized
    fun currentPackage(ctx: Context): String? {
        val fromUsage = queryUsage(ctx)
        if (fromUsage != null) {
            lastPkg = fromUsage
            return fromUsage
        }
        // Fallback: Shizuku dumpsys (reliable on ColorOS 12 where
        // `dumpsys window windows` misses focus lines).
        if (Shell.granted()) {
            val viaWindow = detectViaDumpsys(ctx)
            if (viaWindow != null) {
                lastPkg = viaWindow
                return viaWindow
            }
        }
        return lastPkg
    }

    private fun queryUsage(ctx: Context): String? {
        return try {
            val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
                ?: return null
            val now = System.currentTimeMillis()
            val from = if (lastQueryEnd > 0L) (lastQueryEnd - 800L).coerceAtMost(now) else (now - 30 * 60_000L)
            var found = lastForegroundEvent(usm, from, now)
            if (found == null) {
                // No new foreground event since the last tick (the same app is still
                // on screen). Re-read a short lookback window so we don't fall back to
                // an expensive dumpsys on every second while a game is running.
                val wideFrom = (now - 10 * 60_000L).coerceAtLeast(0L)
                if (wideFrom < from) found = lastForegroundEvent(usm, wideFrom, now)
            }
            lastQueryEnd = now
            found
        } catch (_: Throwable) {
            null
        }
    }

    private fun lastForegroundEvent(usm: UsageStatsManager, from: Long, to: Long): String? {
        return try {
            val events = usm.queryEvents(from, to) ?: return null
            var found: String? = null
            val ev = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(ev)
                // ACTIVITY_RESUMED (API 29+) shares value 1 with MOVE_TO_FOREGROUND.
                if (ev.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                    val pkg = ev.packageName
                    if (!pkg.isNullOrBlank()) found = pkg
                }
            }
            found
        } catch (_: Throwable) {
            null
        }
    }

    private fun detectViaDumpsys(ctx: Context): String? {
        val s = Shell.Stream()
        try {
            val r = s.exec(
                "dumpsys window displays | grep -E 'mFocusedApp|mCurrentFocus' | head -4",
                3000L
            )
            pickPackage(r.output)?.let { return it }
            val a = s.exec(
                "dumpsys activity activities | grep -E 'ResumedActivity|mFocusedApp' | head -4",
                3000L
            )
            return pickPackage(a.output)
        } catch (_: Throwable) {
            return null
        } finally {
            try {
                s.close()
            } catch (_: Throwable) {
            }
        }
    }

    private fun pickPackage(output: String): String? {
        if (output.isBlank()) return null
        val lines = output.lines()
        val appLine = lines.firstOrNull { it.contains("mFocusedApp") || it.contains("ResumedActivity") }
        val focusLine = lines.firstOrNull { it.contains("mCurrentFocus") }
        return extractPackage(appLine) ?: extractPackage(focusLine)
    }

    private fun extractPackage(line: String?): String? {
        if (line.isNullOrBlank()) return null
        return try {
            Regex(PKG_REGEX).find(line)?.groupValues?.get(1)
        } catch (_: Throwable) {
            null
        }
    }
}
