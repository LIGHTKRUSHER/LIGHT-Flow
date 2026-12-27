package com.lightkrusher.flow

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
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
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Real game FPS + battery temperature + CPU overlay (Overlay 2.0).
 * - Only visible while a checked game is in the foreground.
 * - Real presented frames from SurfaceFlinger latency (fallback gfxinfo framestats).
 * - 4 corner positions; compact [FPS | temp] or full [FPS | temp | CPU].
 * - Collects a session summary (avg/min FPS, max temp, battery drop) per game.
 */
class FpsOverlayService : Service() {

    companion object {
        const val CHANNEL_ID = "flow_overlay"
        const val NOTIF_ID = 2202
        const val ACTION_SESSION = "com.lightkrusher.flow.SESSION_SAVED"
        private const val TAG = "FlowFps"
        private const val ONE_SECOND_NS = 1_000_000_000L
        private val HEX_PREFIX = Regex("^[0-9a-f]{5,} ")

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
    private var usageAccessReady = false

    private var layerPkg: String? = null
    private var layerName: String? = null
    private var layerZeroTicks = 0
    private var loggedPkg: String? = null
    private var loggedFps: Int? = null

    private var appliedCorner = -1

    // CPU usage from /proc/stat deltas
    private var prevCpuTotal = -1L
    private var prevCpuIdle = -1L
    private var lastCpu: Int? = null

    // Session accumulator (saved when leaving a checked game)
    private var sessionPkg: String? = null
    private var sessionStartedAt = 0L
    private var sessionSamples = 0
    private var sessionFpsSum = 0L
    private var sessionMinFps = Int.MAX_VALUE
    private var sessionMaxTempTenths = -1
    private var sessionBatteryStart = -1

    private data class BatteryInfo(val tempC: Float?, val level: Int)

    private fun readBatteryInfo(): BatteryInfo = try {
        val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val t = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        val temp = if (t == Int.MIN_VALUE) null else t / 10.0f
        val lvl = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        BatteryInfo(temp, lvl)
    } catch (_: Throwable) {
        BatteryInfo(null, -1)
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            val started = SystemClock.uptimeMillis()
            try {
                val appCtx = applicationContext
                if (!usageAccessReady && Shell.granted()) {
                    usageAccessReady = Foreground.ensureUsageAccess(appCtx)
                }
                val prefs = Prefs(appCtx)
                val fg = Foreground.currentPackage(appCtx)
                val selected = fg != null && Games.isSelected(appCtx, prefs, fg)
                if (!selected || !Settings.canDrawOverlays(appCtx)) {
                    if (sessionPkg != null) finishSession()
                    prevCpuTotal = -1L
                    prevCpuIdle = -1L
                    lastCpu = null
                    main.post { setPillVisible(false) }
                } else {
                    val game = fg!!
                    if (sessionPkg != game) {
                        if (sessionPkg != null) finishSession()
                        startSession(game)
                    }
                    val battery = readBatteryInfo()
                    val fps = measureFps(game)
                    val cpu = readCpuPercent()
                    accumulateSession(fps, battery)
                    if (game != loggedPkg || fps != loggedFps) {
                        loggedPkg = game
                        loggedFps = fps
                        Log.d(TAG, "pkg=$game fps=$fps layer=$layerName cpu=$cpu")
                    }
                    main.post { updatePill(fps, battery.tempC, cpu) }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "tick failed", t)
                main.post { setPillVisible(false) }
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
                "Overlay FPS asli, suhu, dan CPU di game terpilih",
                "Real FPS, temperature, and CPU overlay inside checked games"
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
            "Overlay FPS/suhu/CPU aktif — muncul cuma di game yang dicentang (tembus sentuhan)",
            "FPS/temp/CPU overlay active — only shows inside checked games (touch-through)"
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
                visibility = View.GONE
            }
            val lp = buildLayoutParams(Prefs(this))
            windowManager.addView(tv, lp)
            pill = tv
            appliedCorner = Prefs(this).overlayCorner
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun buildLayoutParams(prefs: Prefs): WindowManager.LayoutParams {
        val statusBarId = resources.getIdentifier("status_bar_height", "dimen", "android")
        val statusBarH = if (statusBarId > 0) resources.getDimensionPixelSize(statusBarId) else dp(24)
        val navBarId = resources.getIdentifier("navigation_bar_height", "dimen", "android")
        val navBarH = if (navBarId > 0) resources.getDimensionPixelSize(navBarId) else dp(16)
        val corner = prefs.overlayCorner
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
        )
        lp.gravity = when (corner) {
            0 -> Gravity.TOP or Gravity.END
            1 -> Gravity.TOP or Gravity.START
            2 -> Gravity.BOTTOM or Gravity.END
            else -> Gravity.BOTTOM or Gravity.START
        }
        lp.x = dp(6)
        lp.y = when (corner) {
            0, 1 -> statusBarH + dp(2)
            else -> navBarH + dp(8)
        }
        return lp
    }

    private fun setPillVisible(visible: Boolean) {
        val tv = pill ?: return
        val want = if (visible) View.VISIBLE else View.GONE
        if (tv.visibility != want) tv.visibility = want
    }

    private fun updatePill(fps: Int?, temp: Float?, cpu: Int?) {
        val tv = pill ?: return
        val prefs = Prefs(this)
        val corner = prefs.overlayCorner
        if (corner != appliedCorner) {
            appliedCorner = corner
            try {
                windowManager.updateViewLayout(tv, buildLayoutParams(prefs))
            } catch (_: Throwable) {
            }
        }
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
        if (prefs.overlayShowCpu) {
            sb.append(" | CPU ")
            sb.append(cpu?.let { "$it%" } ?: "--%")
        }
        sb.append("]")
        tv.text = sb
        setPillVisible(true)
    }

    // ---------------------------------------------------------------- session summary

    private fun startSession(game: String) {
        sessionPkg = game
        sessionStartedAt = System.currentTimeMillis()
        sessionSamples = 0
        sessionFpsSum = 0L
        sessionMinFps = Int.MAX_VALUE
        sessionMaxTempTenths = -1
        sessionBatteryStart = readBatteryInfo().level
    }

    private fun accumulateSession(fps: Int?, battery: BatteryInfo) {
        if (sessionPkg == null) return
        if (fps != null) {
            sessionSamples++
            sessionFpsSum += fps
            if (fps < sessionMinFps) sessionMinFps = fps
        }
        val t = battery.tempC
        if (t != null) {
            val tenths = (t * 10f).roundToInt()
            if (tenths > sessionMaxTempTenths) sessionMaxTempTenths = tenths
        }
    }

    private fun finishSession() {
        val pkg = sessionPkg ?: return
        val samples = sessionSamples
        if (samples > 0) {
            val endedAt = System.currentTimeMillis()
            val durationSec = ((endedAt - sessionStartedAt) / 1000L).toInt().coerceAtLeast(1)
            val endLevel = readBatteryInfo().level
            val summary = SessionSummary(
                pkg = pkg,
                startedAt = sessionStartedAt,
                durationSec = durationSec,
                avgFps = (sessionFpsSum / samples).toInt(),
                minFps = if (sessionMinFps == Int.MAX_VALUE) 0 else sessionMinFps,
                maxTempTenths = sessionMaxTempTenths.coerceAtLeast(0),
                batteryStart = sessionBatteryStart,
                batteryEnd = endLevel,
                samples = samples
            )
            try {
                Prefs(applicationContext).lastSession = summary.encode()
                Log.d(TAG, "session saved ${summary.encode()}")
            } catch (_: Throwable) {
            }
        }
        sessionPkg = null
        sessionSamples = 0
    }

    // ---------------------------------------------------------------- measurement

    private fun shell(): Shell.Stream {
        val existing = stream
        if (existing != null) return existing
        val s = Shell.Stream()
        stream = s
        return s
    }

    private fun readCpuPercent(): Int? {
        return try {
            val r = shell().exec("head -1 /proc/stat", 2000L)
            if (!r.ok) return lastCpu
            val parts = r.output.lines().firstOrNull()?.trim()?.split(Regex("\\s+")) ?: return lastCpu
            if (parts.size < 5 || parts[0] != "cpu") return lastCpu
            var total = 0L
            var idle = 0L
            val upto = minOf(parts.size, 9)
            for (i in 1 until upto) {
                val v = parts[i].toLongOrNull() ?: continue
                total += v
                if (i == 4 || i == 5) idle += v
            }
            if (total <= 0L) return lastCpu
            val pTotal = prevCpuTotal
            val pIdle = prevCpuIdle
            prevCpuTotal = total
            prevCpuIdle = idle
            if (pTotal < 0L || total <= pTotal) return lastCpu
            val dTotal = total - pTotal
            val dIdle = (idle - pIdle).coerceAtLeast(0L)
            val pct = ((dTotal - dIdle) * 100.0 / dTotal).roundToInt().coerceIn(0, 100)
            lastCpu = pct
            pct
        } catch (_: Throwable) {
            lastCpu
        }
    }

    private fun measureFps(pkg: String): Int? {
        val s = shell()
        if (layerPkg == pkg) {
            val cached = layerName
            if (cached != null) {
                val r = s.exec("dumpsys SurfaceFlinger --latency ${shQuote(cached)}", 3000L)
                val count = if (r.ok) parseLatency(r.output, System.nanoTime()) else null
                if (count != null && count > 0) {
                    layerZeroTicks = 0
                    return count
                }
                if (count != null && count == 0) {
                    layerZeroTicks++
                    if (layerZeroTicks < 2) return 0
                }
                layerName = null
                layerZeroTicks = 0
            }
        } else {
            layerPkg = pkg
            layerName = null
            layerZeroTicks = 0
        }
        val list = s.exec(
            "dumpsys SurfaceFlinger --list | grep -F -- ${shQuote(pkg)}",
            3000L
        )
        var zeroFallback: Int? = null
        if (list.ok) {
            for (layer in rankLayers(list.output, pkg).take(4)) {
                val latency = s.exec("dumpsys SurfaceFlinger --latency ${shQuote(layer)}", 3000L)
                if (!latency.ok) continue
                val count = parseLatency(latency.output, System.nanoTime()) ?: continue
                if (count > 0) {
                    layerPkg = pkg
                    layerName = layer
                    layerZeroTicks = 0
                    return count
                }
                if (zeroFallback == null) zeroFallback = 0
            }
        }
        val gfx = s.exec("dumpsys gfxinfo $pkg framestats", 3500L)
        if (gfx.ok) {
            val g = parseGfxInfo(gfx.output, System.nanoTime())
            if (g != null && g > 0) return g
            if (g != null && zeroFallback == null) zeroFallback = g
        }
        return zeroFallback
    }

    /**
     * Order candidate layers by how likely they carry presented frame timestamps.
     * Plain `<pkg>/<activity>#0` and SurfaceView layers first; InputSink/ActivityRecord
     * helper layers and hex-prefixed duplicates have no usable frame stats.
     */
    private fun rankLayers(output: String, pkg: String): List<String> {
        val plain = Regex("^" + Regex.escape(pkg) + "/[^\\s]+#\\d+$")
        val usable = output.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filterNot { line ->
                line.contains("ActivityRecordInputSink") ||
                    line.startsWith("ActivityRecord{") ||
                    line.startsWith("Surface(name=") ||
                    line.startsWith("WindowToken{")
            }
            .distinct()
        return usable
            .map { line ->
                val lower = line.lowercase(Locale.US)
                val score = when {
                    plain.matches(line) -> 100
                    lower.contains("surfaceview") && !lower.contains("blast") -> 95
                    lower.contains("surfaceview") -> 85
                    lower.contains("blast") && !lower.contains("consumer") -> 70
                    !HEX_PREFIX.containsMatchIn(line) -> 60
                    else -> 10
                }
                line to score
            }
            .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first.length })
            .map { it.first }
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
        finishSession()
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
