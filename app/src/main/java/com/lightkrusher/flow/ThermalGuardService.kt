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
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

fun readBatteryTempC(context: Context): Float? {
    return try {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val t = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        if (t == Int.MIN_VALUE) null else t / 10.0f
    } catch (_: Throwable) {
        null
    }
}

/**
 * Smart Thermal Guard: watches battery temperature while SMOOTH 60 is active.
 * Stage 1 (>=42°C): advisory toast.
 * Stage 2 (>=44°C): critical warning + 200ms vibration + `cmd thermalservice reset`.
 * Recovery (<40°C): re-applies `cmd thermalservice override-status 0`.
 */
class ThermalGuardService : Service() {

    companion object {
        const val CHANNEL_ID = "flow_guard"
        const val NOTIF_ID = 2201
        private const val TICK_MS = 10_000L
        private const val COOLDOWN_MS = 3 * 60 * 1000L
        private const val TEMP_WARN = 42.0f
        private const val TEMP_CRITICAL = 44.0f
        private const val TEMP_RECOVER = 40.0f

        fun start(ctx: Context) {
            try {
                val i = Intent(ctx, ThermalGuardService::class.java)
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
                ctx.stopService(Intent(ctx, ThermalGuardService::class.java))
            } catch (_: Throwable) {
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "flow-thermal-guard").apply { isDaemon = true }
    }
    private var lastWarnAt = 0L
    private var lastCriticalAt = 0L
    private var lastTempC: Float? = null
    private var reenablePending = false
    private var running = false

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            try {
                tickOnce()
            } catch (_: Throwable) {
            }
            if (running) handler.postDelayed(this, TICK_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        try {
            ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(null, false), fgsType())
        } catch (_: Throwable) {
            stopSelf()
            return
        }
        running = true
        handler.post(tick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Prefs(this).smoothActive) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            ServiceCompat.startForeground(
                this,
                NOTIF_ID,
                buildNotification(lastTempC, Prefs(this).thermalResetEngaged),
                fgsType()
            )
        } catch (_: Throwable) {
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
            L.t("Penjaga Suhu LIGHT-Flow", "LIGHT-Flow Thermal Guard"),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = L.t(
                "Pemantau suhu baterai saat SMOOTH 60 aktif",
                "Battery temperature monitor while SMOOTH 60 is active"
            )
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(tempC: Float?, engaged: Boolean): Notification {
        val launch = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pending = PendingIntent.getActivity(this, 2201, launch, flags)
        val tempText = tempC?.let { String.format(Locale.US, "%.0f", it) }
        val text = when {
            tempText == null -> L.t("Menunggu suhu baterai…", "Waiting for battery temp…")
            engaged -> L.t(
                "Suhu ${tempText}°C · pengaman termal aktif",
                "Temp ${tempText}°C · thermal guard engaged"
            )
            else -> L.t(
                "Suhu ${tempText}°C · memantau tiap 10 detik",
                "Temp ${tempText}°C · monitoring every 10s"
            )
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(color(R.color.flow_cyan))
            .setContentTitle(L.t("Penjaga Suhu LIGHT-Flow", "LIGHT-Flow Thermal Guard"))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(pending)
            .build()
    }

    private fun tickOnce() {
        val prefs = Prefs(applicationContext)
        if (!prefs.smoothActive) {
            stopSelf()
            return
        }
        val temp = readBatteryTempC(applicationContext)
        lastTempC = temp
        if (temp != null) evaluate(temp, prefs)
        updateNotification(temp, prefs.thermalResetEngaged)
    }

    private fun evaluate(temp: Float, prefs: Prefs) {
        val now = System.currentTimeMillis()
        val engaged = prefs.thermalResetEngaged
        if (temp >= TEMP_CRITICAL) {
            if (!engaged) {
                prefs.thermalResetEngaged = true
                runShellAsync("cmd thermalservice reset")
            }
            if (now - lastCriticalAt >= COOLDOWN_MS) {
                lastCriticalAt = now
                val t = temp.roundToInt()
                showAlert(
                    L.t(
                        "🔥 Suhu Kritis ${t}°C! Pengaman termal diaktifkan otomatis.",
                        "🔥 Critical temp ${t}°C! Thermal guard engaged automatically."
                    )
                )
                vibrate200()
            }
        } else if (temp >= TEMP_WARN) {
            if (now - lastWarnAt >= COOLDOWN_MS) {
                lastWarnAt = now
                val t = temp.roundToInt()
                showAlert(
                    L.t(
                        "⚠️ Suhu HP ${t}°C: Disarankan lepas casing / pakai kipas.",
                        "⚠️ Phone temp ${t}°C: Consider removing the case / using a fan."
                    )
                )
            }
        }
        if (temp < TEMP_RECOVER && prefs.thermalResetEngaged && !reenablePending) {
            reenablePending = true
            worker.execute {
                var ok = false
                try {
                    if (Shell.granted()) {
                        val r = Shell.exec("cmd thermalservice override-status 0", 15000L)
                        ok = r.ok
                    }
                } catch (_: Throwable) {
                } finally {
                    handler.post {
                        reenablePending = false
                        if (ok) {
                            Prefs(applicationContext).thermalResetEngaged = false
                            updateNotification(lastTempC, false)
                        }
                    }
                }
            }
        }
    }

    private fun runShellAsync(cmd: String) {
        worker.execute {
            try {
                if (Shell.granted()) Shell.exec(cmd, 15000L)
            } catch (_: Throwable) {
            }
        }
    }

    private fun showAlert(msg: String) {
        handler.post {
            try {
                Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show()
            } catch (_: Throwable) {
            }
        }
    }

    private fun vibrate200() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.vibrate(
                    VibrationEffect.createOneShot(200L, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                @Suppress("DEPRECATION")
                val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                v?.vibrate(VibrationEffect.createOneShot(200L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                @Suppress("DEPRECATION")
                v?.vibrate(200L)
            }
        } catch (_: Throwable) {
        }
    }

    private fun updateNotification(tempC: Float?, engaged: Boolean) {
        try {
            NotificationManagerCompat.from(this).notify(NOTIF_ID, buildNotification(tempC, engaged))
        } catch (_: Throwable) {
        }
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacksAndMessages(null)
        worker.shutdownNow()
        try {
            stopForeground(Service.STOP_FOREGROUND_REMOVE)
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
