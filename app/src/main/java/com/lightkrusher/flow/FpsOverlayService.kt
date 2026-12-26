package com.lightkrusher.flow

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Real game FPS + battery temperature overlay.
 * Uses a persistent Shizuku shell stream on a single worker thread, updates once per second,
 * and the pill is fully touch-through (FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE).
 */
class FpsOverlayService : Service() {

    companion object {
        const val CHANNEL_ID = "flow_overlay"
        const val NOTIF_ID = 2202
        private const val ONE_SECOND_NS = 1_000_000_000L

        fun start(ctx: Context) {
            try {
                val i = Intent(ctx, FpsOverlayService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ContextCompat.startForegroundService(ctx, i)
                } else {
                    ctx.startService(i)
                }
            } catch (_: Throwable) {
            }
        }

        fun stop(ctx: Context) {
            try {
                ctx.stopService(Intent(ctx, FpsOverlayService::class.java))
            } catch (_: Throwable) {
            }
        }
    }

    private lateinit var windowManager: WindowManager
    private var pill: TextView? = null
    private var workerThread: HandlerThread? = null
    private var worker: Handler? = null
    private val main = Handler(Looper.getMainLooper())
    private var stream: Shell.Stream? = null
    private var running = false
    private var lastFps: Int? = null
    private var lastTemp: Float? = null

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            val started = SystemClock.uptimeMillis()
            try {
                val temp = readBatteryTempC(applicationContext)
                val pkg = detectForegroundPackage()
                val fps = if (pkg != null) measureFps(pkg) else null
                main.post { updatePill(fps, temp) }
            } catch (_: Throwable) {
                main.post { updatePill(null, readBatteryTempC(applicationContext)) }
            }
            if (!running) return
            val elapsed = SystemClock.uptimeMillis() - started
            worker?.postDelayed(this, (1000L - elapsed).coerceAtLeast(150L))
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        try {
            ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(), fgsType())
        } catch (_: Throwable) {
            stopSelf()
            return
        }
        val prefs = Prefs(this)
        if (!prefs.overlayEnabled || !Settings.canDrawOverlays(this)) {
            prefs.overlayEnabled = false
            stopSelf()
            return
        }
        if (!addOverlay()) {
            prefs.overlayEnabled = false
            stopSelf()
            return
        }
        running = true
        val ht = HandlerThread("flow-fps-monitor").apply { start() }
        workerThread = ht
        val h = Handler(ht.looper)
        worker = h
        h.post(tick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Prefs(this).overlayEnabled || !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun fgsType(): Int =
        if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ch = NotificationChannel(
            CHANNEL_ID,
            L.t("Monitor FPS LIGHT-Flow", "LIGHT-Flow FPS Monitor"),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = L.t(
                "Overlay FPS asli & suhu baterai",
                "Real FPS and battery temperature overlay"
            )
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(): Notification {
        val launch = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pending = PendingIntent.getActivity(this, 2202, launch, flags)
        val text = L.t(
            "Overlay real FPS & suhu aktif (tembus sentuhan)",
            "Real FPS & temp overlay active (touch-through)"
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(color(R.color.flow_cyan))
            .setContentTitle(L.t("Monitor FPS LIGHT-Flow", "LIGHT-Flow FPS Monitor"))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(pending)
            .build()
    }

    private fun addOverlay(): Boolean {
        return try {
            windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val tv = TextView(this).apply {
                typeface = Typeface.MONOSPACE
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTextColor(Color.WHITE)
                includeFontPadding = false
                setPadding(dp(8), dp(3), dp(8), dp(3))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.argb(128, 0, 0, 0))
                }
                text = "[-- FPS | --°C]"
            }
            val statusBarId = resources.getIdentifier("status_bar_height", "dimen", "android")
            val statusBarH = if (statusBarId > 0) resources.getDimensionPixelSize(statusBarId) else dp(24)
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = dp(6)
                y = statusBarH + dp(2)
            }
            windowManager.addView(tv, lp)
            pill = tv
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun updatePill(fps: Int?, temp: Float?) {
        lastFps = fps
        lastTemp = temp
        val tv = pill ?: return
        val fpsText = fps?.toString() ?: "--"
        val fpsColor = when {
            fps == null -> Color.WHITE
            fps >= 55 -> color(R.color.flow_green_soft)
            fps >= 40 -> color(R.color.flow_amber)
            else -> color(R.color.flow_red)
        }
        val tempText = temp?.let { String.format(Locale.US, "%.0f°C", it) } ?: "--°C"
        val sb = SpannableStringBuilder()
        sb.append("[")
        val start = sb.length
        sb.append(fpsText)
        sb.setSpan(
            ForegroundColorSpan(fpsColor),
            start,
            sb.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        sb.append(" FPS | ")
        sb.append(tempText)
        sb.append("]")
        tv.text = sb
    }

    // ---------------------------------------------------------------- FPS measurement

    private fun shell(): Shell.Stream {
        val existing = stream
        if (existing != null) return existing
        val s = Shell.Stream()
        stream = s
        return s
    }

    private fun detectForegroundPackage(): String? {
        if (!Shell.granted()) return null
        val r = shell().exec(
            "dumpsys window windows | grep -E 'mCurrentFocus|mFocusedApp'",
            3000L
        )
        val text = r.output
        if (text.isBlank()) return null
        val lines = text.lines()
        val current = lines.firstOrNull { it.contains("mCurrentFocus") }
        val focused = lines.firstOrNull { it.contains("mFocusedApp") }
        return extractPackage(current) ?: extractPackage(focused)
    }

    private fun extractPackage(line: String?): String? {
        if (line.isNullOrBlank()) return null
        val m = Regex("([A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+)/[A-Za-z0-9_.$]+")
            .find(line) ?: return null
        return m.groupValues[1]
    }

    private fun measureFps(pkg: String): Int? {
        val s = shell()
        val list = s.exec("dumpsys SurfaceFlinger --list | grep -F -- $pkg", 3000L)
        val layer = chooseLayer(list.output)
        if (layer != null) {
            val latency = s.exec("dumpsys SurfaceFlinger --latency ${shQuote(layer)}", 3000L)
            if (latency.ok) {
                val count = parseLatency(latency.output, System.nanoTime())
                if (count != null) return count
            }
        }
        val gfx = s.exec("dumpsys gfxinfo $pkg framestats", 3500L)
        if (gfx.ok) {
            return parseGfxInfo(gfx.output, System.nanoTime())
        }
        return null
    }

    private fun chooseLayer(output: String): String? {
        val lines = output.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        return lines.firstOrNull { it.contains("SurfaceView", ignoreCase = true) }
            ?: lines.firstOrNull { it.contains("BLAST", ignoreCase = true) }
            ?: lines.first()
    }

    private fun parseLatency(output: String, nowNs: Long): Int? {
        val cutoff = nowNs - ONE_SECOND_NS
        var validRows = 0
        var count = 0
        for (line in output.lines()) {
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size < 2) continue
            val ts = parts[1].toLongOrNull() ?: continue
            if (ts == 0L || ts == Long.MAX_VALUE || ts < 0L) continue
            validRows++
            if (ts in cutoff..nowNs) count++
        }
        return if (validRows > 0) count else null
    }

    private fun parseGfxInfo(output: String, nowNs: Long): Int? {
        val lines = output.lines()
        val start = lines.indexOfFirst { it.trim() == "---PROFILEDATA---" }
        if (start < 0 || start + 2 >= lines.size) return null
        var i = start + 1
        while (i < lines.size && lines[i].isBlank()) i++
        if (i >= lines.size) return null
        val header = lines[i].split(',').map { it.trim() }
        var col = header.indexOf("FrameCompleted")
        if (col < 0) col = header.indexOf("IntendedVsync")
        if (col < 0) return null
        i++
        val cutoff = nowNs - ONE_SECOND_NS
        var validRows = 0
        var count = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            i++
            if (line == "---PROFILEDATA---") break
            if (line.isEmpty()) continue
            val cols = line.split(',')
            if (col >= cols.size) continue
            val ts = cols[col].trim().toLongOrNull() ?: continue
            if (ts == 0L || ts == Long.MAX_VALUE || ts < 0L) continue
            validRows++
            if (ts in cutoff..nowNs) count++
        }
        return if (validRows > 0) count else null
    }

    private fun shQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    override fun onDestroy() {
        running = false
        worker?.removeCallbacksAndMessages(null)
        try {
            stream?.close()
        } catch (_: Throwable) {
        }
        stream = null
        workerThread?.quitSafely()
        workerThread = null
        worker = null
        try {
            pill?.let { windowManager.removeView(it) }
        } catch (_: Throwable) {
        }
        pill = null
        try {
            stopForeground(Service.STOP_FOREGROUND_REMOVE)
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
