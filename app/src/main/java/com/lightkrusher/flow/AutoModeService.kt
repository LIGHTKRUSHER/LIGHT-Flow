package com.lightkrusher.flow

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * Auto Mode: watches the foreground app through UsageStats (granted via Shizuku).
 * When a checked game opens, its per-game profile is applied automatically; when
 * the user leaves the game, Restore Defaults runs and the manual tuning state is
 * put back. Runs as a lightweight special-use foreground service.
 */
class AutoModeService : Service() {

    companion object {
        const val CHANNEL_ID = "flow_auto"
        const val NOTIF_ID = 2203
        private const val TAG = "FlowAuto"
        private const val ACTION_DISABLE = "com.lightkrusher.flow.ACTION_AUTO_DISABLE"
        private const val POLL_MS = 1200L

        fun start(ctx: Context) {
            try {
                val i = Intent(ctx, AutoModeService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ContextCompat.startForegroundService(ctx, i)
                } else {
                    ctx.startService(i)
                }
            } catch (_: Throwable) {
            }
        }

        /** Turns Auto Mode off, restores any applied profile, and stops the service. */
        fun disable(ctx: Context) {
            try {
                Prefs(ctx).autoModeEnabled = false
                ctx.sendBroadcast(Intent(ACTION_DISABLE).setPackage(ctx.packageName))
            } catch (_: Throwable) {
            }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "flow-auto-mode").apply { isDaemon = true }
    }
    private var running = false
    private var busy = false
    private var lastUsageAttempt = 0L

    private val disableReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ACTION_DISABLE) return
            Prefs(applicationContext).autoModeEnabled = false
            worker.execute {
                try {
                    restoreIfApplied(Prefs(applicationContext))
                } catch (t: Throwable) {
                    Log.w(TAG, "restore on disable failed", t)
                }
                main.post { stopSelf() }
            }
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            if (!busy) {
                busy = true
                worker.execute {
                    try {
                        checkOnce()
                    } catch (t: Throwable) {
                        Log.w(TAG, "auto tick failed", t)
                    } finally {
                        busy = false
                    }
                }
            }
            if (running) main.postDelayed(this, POLL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        try {
            ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(null, null), fgsType())
        } catch (_: Throwable) {
            stopSelf()
            return
        }
        try {
            ContextCompat.registerReceiver(
                this,
                disableReceiver,
                IntentFilter(ACTION_DISABLE),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        } catch (_: Throwable) {
        }
        running = true
        main.post(tick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISABLE || !Prefs(this).autoModeEnabled) {
            Prefs(this).autoModeEnabled = false
            worker.execute {
                try {
                    restoreIfApplied(Prefs(applicationContext))
                } catch (t: Throwable) {
                    Log.w(TAG, "restore on stop failed", t)
                }
                main.post { stopSelf() }
            }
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
            L.t("Auto Mode LIGHT-Flow", "LIGHT-Flow Auto Mode"),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = L.t(
                "Profil game diterapkan otomatis saat game tercentang dibuka",
                "Applies game profiles automatically when a checked game opens"
            )
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(game: String?, activeText: String?): Notification {
        val launch = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pending = PendingIntent.getActivity(this, 2203, launch, piFlags)
        val stop = PendingIntent.getService(
            this,
            2204,
            Intent(this, AutoModeService::class.java).setAction(ACTION_DISABLE),
            piFlags
        )
        val title = L.t("Auto Mode LIGHT-Flow", "LIGHT-Flow Auto Mode")
        val text = activeText ?: L.t(
            "Standby — buka game yang dicentang, profilnya diterapin otomatis.",
            "Standby — open a checked game and its profile applies automatically."
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(color(R.color.flow_cyan))
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(pending)
            .addAction(0, L.t("Matikan Auto Mode", "Turn off Auto Mode"), stop)
            .build()
    }

    private fun updateNotification(game: String?, activeText: String?) {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, buildNotification(game, activeText))
        } catch (_: Throwable) {
        }
    }

    private fun checkOnce() {
        val ctx = applicationContext
        val prefs = Prefs(ctx)
        if (!prefs.autoModeEnabled) {
            restoreIfApplied(prefs)
            main.post { stopSelf() }
            return
        }
        if (!Shell.granted()) {
            updateNotification(null, L.t(
                "Shizuku belum aktif — Auto Mode nunggu Shizuku.",
                "Shizuku isn't running — Auto Mode is waiting for Shizuku."
            ))
            return
        }
        if (!Foreground.hasUsageAccess(ctx)) {
            val now = System.currentTimeMillis()
            if (now - lastUsageAttempt > 60_000L) {
                lastUsageAttempt = now
                Foreground.ensureUsageAccess(ctx)
            }
        }
        val fg = Foreground.currentPackage(ctx)
        val selected = fg != null && Games.isSelected(ctx, prefs, fg)
        val appliedPkg = prefs.autoAppliedGame
        if (selected && fg != null) {
            val game = Games.installedGames(ctx, prefs.customGames).firstOrNull { it.pkg == fg }
            if (game == null) {
                if (appliedPkg != null) restoreApplied(prefs)
                return
            }
            val profile = prefs.gameProfile(game.pkg)
            if (appliedPkg == game.pkg && prefs.autoAppliedProfile == profile.encode()) {
                updateNotification(game.name, activeText(game.name, profile))
                return
            }
            if (appliedPkg != null) restoreApplied(prefs)
            applyProfile(prefs, game, profile)
        } else {
            if (appliedPkg != null) restoreApplied(prefs)
            updateNotification(null, null)
        }
    }

    private fun activeText(gameName: String, profile: GameProfile): String {
        val mode = if (profile.isExtreme) "EXTREME 60" else "SMOOTH 60"
        val ds = if (profile.downscale > 0) " · ${FlowEngine.ratioString(profile.downscale)}x" else ""
        return L.t(
            "Aktif · $gameName · $mode$ds",
            "Active · $gameName · $mode$ds"
        )
    }

    private fun snapshotManual(prefs: Prefs): String {
        val o = JSONObject()
        o.put("refreshTarget", prefs.refreshTarget)
        o.put("animFast", prefs.animFast)
        o.put("blurOff", prefs.blurOff)
        o.put("scanOff", prefs.scanOff)
        o.put("fixedPerf", prefs.fixedPerf)
        o.put("gameDownscale", prefs.gameDownscale)
        o.put("smoothActive", prefs.smoothActive)
        return o.toString()
    }

    private fun applyProfile(prefs: Prefs, game: GameInfo, profile: GameProfile) {
        prefs.autoPrevState = snapshotManual(prefs)
        prefs.autoAppliedGame = game.pkg
        prefs.autoAppliedProfile = profile.encode()
        updateNotification(game.name, activeText(game.name, profile))
        try {
            val report = FlowEngine.applyAutoProfile(applicationContext, game, profile)
            Log.d(TAG, "applied ${game.pkg} ${profile.encode()} ok=${report.okCount} fail=${report.failCount} skip=${report.skippedCount}")
        } catch (t: Throwable) {
            Log.w(TAG, "apply failed", t)
        }
    }

    private fun restoreIfApplied(prefs: Prefs) {
        if (prefs.autoAppliedGame != null || prefs.autoPrevState != null) {
            restoreApplied(prefs)
            updateNotification(null, null)
        }
    }

    private fun restoreApplied(prefs: Prefs) {
        val game = prefs.autoAppliedGame
        val snapshot = prefs.autoPrevState
        if (game == null && snapshot == null) return
        val autoStillOn = prefs.autoModeEnabled
        try {
            // Never touch `cmd game downscale` here: the game process may still be alive and
            // ColorOS kills it on any downscale override change. Profile downscales stay as
            // pre-applied while Auto Mode is on; they are reset when Auto Mode is switched off.
            val report = FlowEngine.restoreDefaults(applicationContext, emptyList(), skipGameDownscale = true)
            Log.d(TAG, "restored ${game ?: "-"} ok=${report.okCount} fail=${report.failCount} skip=${report.skippedCount}")
        } catch (t: Throwable) {
            Log.w(TAG, "restore failed", t)
        }
        // Put the user's manual state back (it was only borrowed for the game session).
        try {
            if (!snapshot.isNullOrBlank()) {
                val o = JSONObject(snapshot)
                prefs.refreshTarget = o.optInt("refreshTarget", 0)
                prefs.animFast = o.optBoolean("animFast", false)
                prefs.blurOff = o.optBoolean("blurOff", false)
                prefs.scanOff = o.optBoolean("scanOff", false)
                prefs.fixedPerf = o.optBoolean("fixedPerf", false)
                prefs.gameDownscale = o.optInt("gameDownscale", 0)
                val selected = Games.selectedGames(applicationContext, prefs)
                if (o.optBoolean("smoothActive", false)) {
                    FlowEngine.applySmooth(applicationContext, selected, skipDownscale = true)
                    Log.d(TAG, "manual SMOOTH 60 re-applied after game session")
                } else {
                    if (prefs.animFast) FlowEngine.applyToggle(applicationContext, "anim_fast", true)
                    if (prefs.blurOff) FlowEngine.applyToggle(applicationContext, "blur_off", true)
                    if (prefs.scanOff) FlowEngine.applyToggle(applicationContext, "scan_off", true)
                    if (prefs.fixedPerf) FlowEngine.applyToggle(applicationContext, "fixed_perf", true)
                    if (prefs.refreshTarget > 0) FlowEngine.setRefresh(applicationContext, prefs.refreshTarget)
                    Log.d(TAG, "manual toggles re-applied after game session")
                }
                if (!autoStillOn && selected.isNotEmpty()) {
                    val report = FlowEngine.restoreManualDownscale(applicationContext, selected, prefs.gameDownscale)
                    Log.d(TAG, "manual downscale restored ok=${report.okCount} skip=${report.skippedCount}")
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "snapshot restore failed", t)
        }
        prefs.autoAppliedGame = null
        prefs.autoAppliedProfile = null
        prefs.autoPrevState = null
    }

    override fun onDestroy() {
        running = false
        main.removeCallbacksAndMessages(null)
        try {
            unregisterReceiver(disableReceiver)
        } catch (_: Throwable) {
        }
        worker.shutdownNow()
        try {
            stopForeground(Service.STOP_FOREGROUND_REMOVE)
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
