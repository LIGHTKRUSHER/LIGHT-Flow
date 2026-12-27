package com.lightkrusher.flow

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.annotation.RequiresApi
import java.util.concurrent.Executors

private object TileRunner {
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "flow-tile").apply { isDaemon = true }
    }

    fun run(service: TileService, action: () -> Unit) {
        executor.execute {
            try {
                action()
            } catch (_: Throwable) {
            } finally {
                Handler(Looper.getMainLooper()).post {
                    try {
                        service.qsTile?.updateTile()
                    } catch (_: Throwable) {
                    }
                }
            }
        }
    }
}

private fun TileService.appCtx(): Context = applicationContext

private fun TileService.toastTile(msg: String) {
    Handler(Looper.getMainLooper()).post {
        try {
            Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
        } catch (_: Throwable) {
        }
    }
}

/** Quick Settings tile: toggle SMOOTH 60 on/off. */
@RequiresApi(24)
class SmoothTileService : TileService() {
    override fun onStartListening() {
        refresh()
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val prefs = Prefs(this)
        tile.label = "SMOOTH 60"
        tile.state = if (prefs.smoothActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = if (prefs.smoothActive) L.t("Aktif", "Active") else L.t("Mati", "Off")
        }
        try {
            tile.updateTile()
        } catch (_: Throwable) {
        }
    }

    override fun onClick() {
        unlockAndRun {
            val ctx = appCtx()
            val prefs = Prefs(ctx)
            val turnOn = !prefs.smoothActive
            TileRunner.run(this) {
                if (!Shell.granted()) {
                    toastTile(L.t("Aktifkan Shizuku dulu", "Enable Shizuku first"))
                    return@run
                }
                if (turnOn) {
                    val games = Games.selectedGames(ctx, prefs)
                    FlowEngine.applySmooth(ctx, games)
                } else {
                    FlowEngine.restoreDefaults(ctx, emptyList())
                }
                Handler(Looper.getMainLooper()).post { refresh() }
            }
        }
    }
}

/** Quick Settings tile: Restore Defaults. */
@RequiresApi(24)
class RestoreTileService : TileService() {
    override fun onStartListening() {
        val tile = qsTile ?: return
        tile.label = L.t("Restore Defaults", "Restore Defaults")
        tile.state = Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = "LIGHT-Flow"
        try {
            tile.updateTile()
        } catch (_: Throwable) {
        }
    }

    override fun onClick() {
        unlockAndRun {
            val ctx = appCtx()
            TileRunner.run(this) {
                if (!Shell.granted()) {
                    toastTile(L.t("Aktifkan Shizuku dulu", "Enable Shizuku first"))
                    return@run
                }
                Prefs(ctx).autoModeEnabled = false
                AutoModeService.disable(ctx)
                FlowEngine.restoreDefaults(ctx, emptyList())
            }
        }
    }
}

/** Quick Settings tile: toggle the real FPS/temp/CPU overlay. */
@RequiresApi(24)
class OverlayTileService : TileService() {
    override fun onStartListening() {
        refresh()
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val prefs = Prefs(this)
        tile.label = L.t("Overlay FPS", "FPS Overlay")
        tile.state = if (prefs.overlayEnabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = if (prefs.overlayEnabled) L.t("FPS · suhu · CPU", "FPS · temp · CPU") else L.t("Mati", "Off")
        }
        try {
            tile.updateTile()
        } catch (_: Throwable) {
        }
    }

    override fun onClick() {
        unlockAndRun {
            val ctx = appCtx()
            val prefs = Prefs(ctx)
            val turnOn = !prefs.overlayEnabled
            if (turnOn && !Settings.canDrawOverlays(ctx)) {
                toastTile(L.t(
                    "Buka LIGHT-Flow dulu buat kasih izin overlay",
                    "Open LIGHT-Flow first to grant overlay permission"
                ))
                return@unlockAndRun
            }
            if (turnOn && Shell.granted()) {
                TileRunner.run(this) { Foreground.ensureUsageAccess(ctx) }
            }
            prefs.overlayEnabled = turnOn
            if (turnOn) FpsOverlayService.start(ctx) else FpsOverlayService.stop(ctx)
            toastTile(
                if (turnOn) L.t("Overlay FPS aktif", "FPS overlay enabled")
                else L.t("Overlay FPS nonaktif", "FPS overlay disabled")
            )
            refresh()
        }
    }
}
