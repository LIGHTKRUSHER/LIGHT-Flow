package com.lightkrusher.flow

import android.content.Context

/**
 * Local state for LIGHT-Flow. Switches mirror what the app has applied so the
 * UI always shows the current tuning state of the device.
 */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("light_flow", Context.MODE_PRIVATE)

    var refreshTarget: Int
        get() = sp.getInt("refresh_target", 0) // 0 = Auto
        set(v) = sp.edit().putInt("refresh_target", v).apply()

    var animFast: Boolean
        get() = sp.getBoolean("anim_fast", false)
        set(v) = sp.edit().putBoolean("anim_fast", v).apply()

    var blurOff: Boolean
        get() = sp.getBoolean("blur_off", false)
        set(v) = sp.edit().putBoolean("blur_off", v).apply()

    var scanOff: Boolean
        get() = sp.getBoolean("scan_off", false)
        set(v) = sp.edit().putBoolean("scan_off", v).apply()

    var fixedPerf: Boolean
        get() = sp.getBoolean("fixed_perf", false)
        set(v) = sp.edit().putBoolean("fixed_perf", v).apply()

    var fixedPerfApplied: Boolean
        get() = sp.getBoolean("fixed_perf_applied", false)
        set(v) = sp.edit().putBoolean("fixed_perf_applied", v).apply()

    /** 0 = off, otherwise percent (50..90) mapped to 0.50..0.90 */
    var gameDownscale: Int
        get() = sp.getInt("game_downscale", 0)
        set(v) = sp.edit().putInt("game_downscale", v).apply()

    var customGames: Set<String>
        get() = sp.getStringSet("custom_games", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("custom_games", HashSet(v)).apply()

    /** null means "all installed games enabled" */
    fun enabledGames(): Set<String>? = sp.getStringSet("games_enabled", null)?.toSet()

    fun saveEnabledGames(v: Set<String>) {
        sp.edit().putStringSet("games_enabled", HashSet(v)).apply()
    }

    /** Snapshot of original system settings taken before the first change. */
    var backup: String?
        get() = sp.getString("backup_settings", null)
        set(v) = sp.edit().putString("backup_settings", v).apply()

    var lastTitle: String
        get() = sp.getString("last_title", "") ?: ""
        set(v) = sp.edit().putString("last_title", v).apply()

    var lastBody: String
        get() = sp.getString("last_body", "") ?: ""
        set(v) = sp.edit().putString("last_body", v).apply()

    var lastOk: Int
        get() = sp.getInt("last_ok", 0)
        set(v) = sp.edit().putInt("last_ok", v).apply()

    var lastFail: Int
        get() = sp.getInt("last_fail", 0)
        set(v) = sp.edit().putInt("last_fail", v).apply()

    var lastSkipped: Int
        get() = sp.getInt("last_skipped", 0)
        set(v) = sp.edit().putInt("last_skipped", v).apply()

    var lastTime: Long
        get() = sp.getLong("last_time", 0L)
        set(v) = sp.edit().putLong("last_time", v).apply()

    var smoothActive: Boolean
        get() = sp.getBoolean("smooth_active", false)
        set(v) = sp.edit().putBoolean("smooth_active", v).apply()

    var thermalResetEngaged: Boolean
        get() = sp.getBoolean("thermal_reset_engaged", false)
        set(v) = sp.edit().putBoolean("thermal_reset_engaged", v).apply()

    var frozenApps: Set<String>
        get() = sp.getStringSet("frozen_apps", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("frozen_apps", HashSet(v)).apply()

    var activeGames: Set<String>
        get() = sp.getStringSet("active_games", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("active_games", HashSet(v)).apply()

    var overlayEnabled: Boolean
        get() = sp.getBoolean("overlay_enabled", false)
        set(v) = sp.edit().putBoolean("overlay_enabled", v).apply()

    // ---- app update state ----

    var fcmToken: String
        get() = sp.getString("fcm_token", "") ?: ""
        set(value) = sp.edit().putString("fcm_token", value).apply()

    var fcmPermissionAsked: Boolean
        get() = sp.getBoolean("fcm_permission_asked", false)
        set(value) = sp.edit().putBoolean("fcm_permission_asked", value).apply()

    var skippedUpdateVersion: String?
        get() = sp.getString("skipped_update_version", null)
        set(v) = sp.edit().putString("skipped_update_version", v).apply()

    var updateDownloadId: Long
        get() = sp.getLong("update_download_id", -1L)
        set(v) = sp.edit().putLong("update_download_id", v).apply()

    var updateDownloadVersion: String
        get() = sp.getString("update_download_version", "") ?: ""
        set(v) = sp.edit().putString("update_download_version", v).apply()

    var updateDownloadFile: String
        get() = sp.getString("update_download_file", "") ?: ""
        set(v) = sp.edit().putString("update_download_file", v).apply()

    var updateReadyPending: Boolean
        get() = sp.getBoolean("update_ready_pending", false)
        set(v) = sp.edit().putBoolean("update_ready_pending", v).apply()

    // ---- v1.1.0: Auto Mode, Overlay 2.0, session summary ----

    var autoModeEnabled: Boolean
        get() = sp.getBoolean("auto_mode_enabled", false)
        set(v) = sp.edit().putBoolean("auto_mode_enabled", v).apply()

    /** 0 = top-right, 1 = top-left, 2 = bottom-right, 3 = bottom-left. */
    var overlayCorner: Int
        get() = sp.getInt("overlay_corner", 0).coerceIn(0, 3)
        set(v) = sp.edit().putInt("overlay_corner", v.coerceIn(0, 3)).apply()

    /** true = [FPS | temp | CPU], false = [FPS | temp]. Default true (CPU shown). */
    var overlayShowCpu: Boolean
        get() = sp.getBoolean("overlay_show_cpu", true)
        set(v) = sp.edit().putBoolean("overlay_show_cpu", v).apply()

    /** Profile for a game; defaults to SMOOTH 60 with the current global downscale. */
    fun gameProfile(pkg: String): GameProfile {
        val raw = sp.getString("game_profile_$pkg", null)
        return GameProfile.decode(raw) ?: GameProfile("smooth", gameDownscale)
    }

    fun saveGameProfile(pkg: String, profile: GameProfile) {
        sp.edit().putString("game_profile_$pkg", profile.encode()).apply()
    }

    var lastSession: String?
        get() = sp.getString("last_session", null)
        set(v) = sp.edit().putString("last_session", v).apply()

    var autoAppliedGame: String?
        get() = sp.getString("auto_applied_game", null)
        set(v) = sp.edit().putString("auto_applied_game", v).apply()

    var autoAppliedProfile: String?
        get() = sp.getString("auto_applied_profile", null)
        set(v) = sp.edit().putString("auto_applied_profile", v).apply()

    /** Manual tuning snapshot saved before Auto Mode applies a profile. */
    var autoPrevState: String?
        get() = sp.getString("auto_prev_state", null)
        set(v) = sp.edit().putString("auto_prev_state", v).apply()
}
