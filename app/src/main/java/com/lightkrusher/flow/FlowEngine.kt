package com.lightkrusher.flow

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.os.BatteryManager
import java.util.Locale
import kotlin.math.roundToInt

data class CmdResult(
    val label: String,
    val cmd: String,
    val ok: Boolean,
    val output: String,
    val skipped: Boolean = false
)

data class RunReport(val title: String, val results: List<CmdResult>) {
    val okCount: Int get() = results.count { it.ok && !it.skipped }
    val failCount: Int get() = results.count { !it.ok && !it.skipped }
    val skippedCount: Int get() = results.count { it.skipped }
}

data class DeviceState(
    val settings: Map<String, String>,
    val modes: List<Int>,
    val activeHz: Int?,
    val gameCaps: Set<String>,
    val fixedPerfSupported: Boolean,
    val freeRamMb: Long,
    val totalRamMb: Long,
    val batteryTempC: Float?,
    val batteryLevel: Int?
)

/**
 * Builds and runs the actual smoothness tweaks through Shizuku's shell.
 * Every change is backed up first so "Restore Defaults" can undo it.
 */
object FlowEngine {
    const val PRESET_REFRESH = 60

    private fun tt(id: String, en: String): String = L.t(id, en)

    val STATE_KEYS = listOf(
        "global" to "window_animation_scale",
        "global" to "transition_animation_scale",
        "global" to "animator_duration_scale",
        "global" to "disable_window_blur",
        "global" to "wifi_scan_always_enabled",
        "global" to "ble_scan_always_enabled",
        "global" to "low_power",
        "system" to "min_refresh_rate",
        "system" to "peak_refresh_rate"
    )

    private val ANIM_KEYS: List<Pair<String, String>>
        get() = listOf(
            "window_animation_scale" to tt("Animasi jendela 0.5x", "Window animation 0.5x"),
            "transition_animation_scale" to tt("Animasi transisi 0.5x", "Transition animation 0.5x"),
            "animator_duration_scale" to tt("Animasi durasi 0.5x", "Animator duration 0.5x")
        )

    // Android 12 `cmd game downscale` accepts 0.3..0.9 (AOSP compat downscale).
    val DOWNSCALE_OPTIONS = listOf(0, 90, 80, 70, 60, 50, 45, 40, 35, 30)

    // ------------------------------------------------------------------ helpers

    private fun shQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    fun ratioString(percent: Int): String =
        String.format(Locale.US, "%.2f", percent / 100.0).trimEnd('0').trimEnd('.')

    private fun readSettings(keys: List<Pair<String, String>>): Map<String, String> {
        if (!Shell.granted()) return emptyMap()
        val script = keys.joinToString("; ") { (t, k) ->
            "printf '%s\\n' '${t}|${k}='\"\$(settings get $t $k 2>/dev/null)\""
        }
        val r = Shell.exec(script, 20000L)
        val map = HashMap<String, String>()
        for (line in r.output.lines()) {
            val i = line.indexOf('=')
            if (i <= 0) continue
            val key = line.substring(0, i).trim()
            if (!key.contains('|')) continue
            map[key] = line.substring(i + 1).trim()
        }
        return map
    }

    private fun parseBackup(raw: String?): Map<String, String> {
        val map = HashMap<String, String>()
        if (raw.isNullOrBlank()) return map
        for (line in raw.lines()) {
            val i = line.indexOf('=')
            if (i <= 0) continue
            map[line.substring(0, i).trim()] = line.substring(i + 1).trim()
        }
        return map
    }

    fun ensureBackup(ctx: Context) {
        val prefs = Prefs(ctx)
        if (prefs.backup != null) return
        val vals = readSettings(STATE_KEYS)
        if (vals.isEmpty()) return
        prefs.backup = vals.entries.joinToString("\n") { "${it.key}=${it.value}" }
    }

    private fun describe(r: Shell.Result): String {
        val out = r.output.replace(Regex("\\s+"), " ").trim()
        return when {
            r.timedOut -> tt("Timeout — proses dihentikan", "Timeout — process stopped") + if (out.isEmpty()) "" else " · ${out.take(160)}"
            r.ok && out.isEmpty() -> "OK"
            out.isEmpty() -> tt("Gagal (exit ${r.exit})", "Failed (exit ${r.exit})")
            else -> out.take(300)
        }
    }

    private fun runStep(label: String, cmd: String, timeoutMs: Long = 20000L, onProgress: (String) -> Unit): CmdResult {
        onProgress(label)
        return try {
            val r = Shell.exec(cmd, timeoutMs)
            CmdResult(label, cmd, r.ok, describe(r))
        } catch (t: Throwable) {
            CmdResult(label, cmd, false, t.message ?: t.javaClass.simpleName)
        }
    }

    private fun describeSkipped(r: Shell.Result): String {
        val out = r.output.replace(Regex("\\s+"), " ").trim()
        return if (out.isEmpty()) {
            tt("Dilewati (nggak didukung / dibatasi ROM)", "Skipped (unsupported / restricted by ROM)")
        } else {
            tt("Dilewati: ", "Skipped: ") + out.take(240)
        }
    }

    /** Optional tuning command: failures (e.g. SELinux-restricted debug.* props) are logged as skipped, never fatal. */
    private fun runSoftStep(
        label: String,
        cmd: String,
        onProgress: (String) -> Unit,
        timeoutMs: Long = 20000L
    ): CmdResult {
        onProgress(label)
        return try {
            val r = Shell.exec(cmd, timeoutMs)
            if (r.ok) CmdResult(label, cmd, true, describe(r))
            else CmdResult(label, cmd, false, describeSkipped(r), skipped = true)
        } catch (t: Throwable) {
            CmdResult(label, cmd, false, t.message ?: t.javaClass.simpleName, skipped = true)
        }
    }

    private fun isPackageInstalled(ctx: Context, pkg: String): Boolean = try {
        ctx.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (_: Throwable) {
        false
    }

    private fun thirdPartyPackages(ctx: Context, exclude: Set<String>): List<String> {
        val out = ArrayList<String>()
        try {
            val apps = ctx.packageManager.getInstalledApplications(0)
            for (ai in apps) {
                val pkg = ai.packageName
                if (pkg.isBlank() || exclude.contains(pkg)) continue
                if ((ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0) continue
                if ((ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0) continue
                out.add(pkg)
            }
        } catch (_: Throwable) {
        }
        out.sort()
        return out
    }

    private fun put(table: String, key: String, value: String): String = "settings put $table $key $value"

    private fun restoreValueCmd(ctx: Context, table: String, key: String, fallback: String?): Pair<String, String> {
        val map = parseBackup(Prefs(ctx).backup)
        val v = map["$table|$key"]
        val label = tt("Kembalikan $table/$key", "Restore $table/$key")
        return when {
            v == null && fallback != null -> label to "settings put $table $key ${shQuote(fallback)}"
            v == null -> label to "settings delete $table $key"
            v.isBlank() || v == "null" -> label to "settings delete $table $key"
            else -> label to "settings put $table $key ${shQuote(v)}"
        }
    }

    /** Parses the subcommands supported by `cmd game` on this ROM. */
    fun gameCapabilities(): Set<String> {
        val r = Shell.exec("cmd game help", 12000L)
        val text = r.output
        if (text.isBlank()) return emptySet()
        val caps = HashSet<String>()
        // Help entries look like "  mode [...]", "  downscale [...]", "  fps [...]".
        val re = Regex("(?m)^\\s*([a-z][a-z0-9-]*)\\b(?=\\s|$)")
        for (m in re.findAll(text)) {
            val token = m.groupValues[1]
            if (token != "game") caps.add(token)
        }
        if (caps.isEmpty()) {
            // Some vendor builds print subcommands inline, e.g. "usage: game [mode|downscale]".
            for (k in listOf("mode", "fps", "downscale")) {
                if (Regex("(?<![A-Za-z0-9_-])$k(?![A-Za-z0-9_-])").containsMatchIn(text)) {
                    caps.add(k)
                }
            }
        }
        return caps
    }

    // ------------------------------------------------------------------ game section

    private fun currentForeground(ctx: Context): String? = try {
        Foreground.currentPackage(ctx)
    } catch (_: Throwable) {
        null
    }

    private fun gameSteps(
        games: List<GameInfo>,
        caps: Set<String>,
        downscale: Int,
        onProgress: (String) -> Unit,
        skipDownscale: Boolean = false,
        onScreenPkg: String? = null
    ): List<CmdResult> {
        val out = ArrayList<CmdResult>()
        if (games.isEmpty()) {
            out.add(CmdResult("Game Boost", "-", false, tt("Belum ada game terpilih / terpasang", "No game selected / installed"), skipped = true))
            return out
        }
        if (!caps.contains("mode")) {
            out.add(
                CmdResult(
                    "Game Mode performance",
                    "cmd game mode performance",
                    false,
                    tt("cmd game mode tidak tersedia di ROM ini", "cmd game mode is not available on this ROM"),
                    skipped = true
                )
            )
        }
        if (downscale > 0 && !caps.contains("downscale")) {
            out.add(
                CmdResult(
                    "OS Downscale",
                    "cmd game downscale",
                    false,
                    tt("cmd game downscale tidak tersedia di ROM ini", "cmd game downscale is not available on this ROM"),
                    skipped = true
                )
            )
        }
        for (g in games) {
            if (caps.contains("mode")) {
                out.add(runStep("Game Mode performance · ${g.name}", "cmd game mode performance ${g.pkg}", 20000L, onProgress))
            }
            if (caps.contains("fps")) {
                out.add(runStep("FPS override 60 · ${g.name}", "cmd game fps 60 ${g.pkg}", 20000L, onProgress))
            }
            if (downscale > 0 && caps.contains("downscale")) {
                val cmd = "cmd game downscale ${ratioString(downscale)} ${g.pkg}"
                val label = "OS Downscale ${ratioString(downscale)}x · ${g.name}"
                if (skipDownscale || onScreenPkg == g.pkg) {
                    if (!skipDownscale && onScreenPkg == g.pkg) {
                        out.add(
                            CmdResult(
                                label,
                                cmd,
                                false,
                                tt(
                                    "Game lagi di layar — downscale dilewati biar game nggak ditutup sistem",
                                    "Game is on screen — downscale skipped so the system doesn't close it"
                                ),
                                skipped = true
                            )
                        )
                    }
                } else {
                    out.add(runStep(label, cmd, 20000L, onProgress))
                }
            }
            out.add(
                runStep(
                    tt("Prioritas aktif · ${g.name}", "Active priority · ${g.name}"),
                    "am set-standby-bucket ${g.pkg} active",
                    15000L,
                    onProgress
                )
            )
            out.add(runStep("Doze whitelist · ${g.name}", "cmd deviceidle whitelist +${g.pkg}", 15000L, onProgress))
        }
        return out
    }

    // ------------------------------------------------------------------ actions

    private fun surfacePacingSteps(onProgress: (String) -> Unit): List<CmdResult> {
        val out = ArrayList<CmdResult>()
        val soft = listOf(
            tt("SurfaceFlinger latch unsignaled", "SurfaceFlinger latch unsignaled") to
                "setprop debug.sf.latch_unsignaled 1",
            tt("SurfaceFlinger disable backpressure", "SurfaceFlinger disable backpressure") to
                "setprop debug.sf.disable_backpressure 1",
            tt("SurfaceFlinger enable HWC VDS", "SurfaceFlinger enable HWC VDS") to
                "setprop debug.sf.enable_hwc_vds 1",
            tt("HWUI renderer OpenGL", "HWUI renderer OpenGL") to
                "setprop debug.hwui.renderer opengl",
            tt("Thermal service override status 0", "Thermal service override status 0") to
                "cmd thermalservice override-status 0",
            tt("Master sync otomatis OFF", "Master sync auto OFF") to
                "cmd content set-master-sync-automatically false"
        )
        for ((label, cmd) in soft) {
            out.add(runSoftStep(label, cmd, onProgress))
        }
        out.add(
            runStep(
                tt("Matikan heads-up notifikasi", "Disable heads-up notifications"),
                "settings put global heads_up_notifications_enabled 0",
                15000L,
                onProgress
            )
        )
        return out
    }

    private fun softFreezeSteps(
        ctx: Context,
        games: List<GameInfo>,
        onProgress: (String) -> Unit
    ): List<CmdResult> {
        val out = ArrayList<CmdResult>()
        val exclude = HashSet<String>()
        exclude.add(ctx.packageName)
        exclude.add("com.lightkrusher.flow")
        exclude.add("moe.shizuku.privileged.api")
        exclude.add("moe.shizuku.manager")
        for (g in games) exclude.add(g.pkg)
        val prefs = Prefs(ctx)
        val frozen = LinkedHashSet<String>()
        for (pkg in thirdPartyPackages(ctx, exclude)) {
            val r = runStep(
                tt("Soft-freeze latar · $pkg", "Soft-freeze background · $pkg"),
                "am set-standby-bucket $pkg restricted",
                15000L,
                onProgress
            )
            out.add(r)
            if (r.ok) frozen.add(pkg)
        }
        prefs.frozenApps = frozen
        return out
    }

    /** One-tap SMOOTH 60 preset. Updates prefs to match the applied state. */
    fun applySmooth(
        ctx: Context,
        games: List<GameInfo>,
        onProgress: (String) -> Unit = {},
        skipDownscale: Boolean = false
    ): RunReport {
        val prefs = Prefs(ctx)
        ensureBackup(ctx)
        prefs.refreshTarget = PRESET_REFRESH
        prefs.animFast = true
        prefs.blurOff = true
        prefs.scanOff = true
        prefs.smoothActive = true
        prefs.thermalResetEngaged = false
        prefs.frozenApps = emptySet()
        ThermalGuardService.start(ctx)

        val caps = gameCapabilities()
        val steps = ArrayList<Pair<String, String>>()
        val hz = "$PRESET_REFRESH.0"
        steps.add(tt("Kunci layar ${PRESET_REFRESH}Hz (min)", "Lock screen ${PRESET_REFRESH}Hz (min)") to put("system", "min_refresh_rate", hz))
        steps.add(tt("Kunci layar ${PRESET_REFRESH}Hz (peak)", "Lock screen ${PRESET_REFRESH}Hz (peak)") to put("system", "peak_refresh_rate", hz))
        for ((k, label) in ANIM_KEYS) {
            steps.add(label to put("global", k, "0.5"))
        }
        steps.add(tt("Matikan blur jendela", "Disable window blur") to put("global", "disable_window_blur", "1"))
        steps.add(tt("Kurangi scan Wi-Fi", "Reduce Wi-Fi scanning") to put("global", "wifi_scan_always_enabled", "0"))
        steps.add(tt("Kurangi scan Bluetooth", "Reduce Bluetooth scanning") to put("global", "ble_scan_always_enabled", "0"))
        steps.add(tt("Matikan hemat baterai", "Turn off battery saver") to put("global", "low_power", "0"))
        steps.add(
            tt("Matikan adaptive power saver", "Disable adaptive power saver") to
                "cmd power set-adaptive-power-saver-enabled false"
        )
        if (prefs.fixedPerf) {
            prefs.fixedPerfApplied = true
            steps.add("Fixed Performance Mode" to "cmd power set-fixed-performance-mode-enabled true")
        }

        val results = ArrayList<CmdResult>()
        for ((label, cmd) in steps) {
            results.add(runStep(label, cmd, 20000L, onProgress))
        }
        results.addAll(surfacePacingSteps(onProgress))
        results.addAll(gameSteps(games, caps, prefs.gameDownscale, onProgress, skipDownscale, currentForeground(ctx)))
        prefs.activeGames = prefs.activeGames + games.map { it.pkg }
        results.addAll(softFreezeSteps(ctx, games, onProgress))
        return RunReport(tt("SMOOTH 60 diterapkan", "SMOOTH 60 applied"), results)
    }

    /** Most aggressive preset: forces Fixed Performance Mode ON and downscale 0.3x. */
    fun applyExtreme(ctx: Context, games: List<GameInfo>, onProgress: (String) -> Unit = {}): RunReport {
        val prefs = Prefs(ctx)
        prefs.fixedPerf = true
        prefs.gameDownscale = 30
        val report = applySmooth(ctx, games, onProgress)
        return report.copy(title = tt("EXTREME 60 diterapkan", "EXTREME 60 applied"))
    }

    /** Single-game profile applied/restored by Auto Mode. Does not overwrite the manual global toggles. */
    fun applyAutoProfile(
        ctx: Context,
        game: GameInfo,
        profile: GameProfile,
        onProgress: (String) -> Unit = {}
    ): RunReport {
        val prefs = Prefs(ctx)
        ensureBackup(ctx)
        prefs.refreshTarget = PRESET_REFRESH
        prefs.animFast = true
        prefs.blurOff = true
        prefs.scanOff = true
        prefs.smoothActive = true
        prefs.thermalResetEngaged = false
        prefs.fixedPerfApplied = profile.isExtreme
        prefs.frozenApps = emptySet()
        prefs.activeGames = setOf(game.pkg)
        ThermalGuardService.start(ctx)

        val caps = gameCapabilities()
        val steps = ArrayList<Pair<String, String>>()
        val hz = "$PRESET_REFRESH.0"
        steps.add(tt("Kunci layar ${PRESET_REFRESH}Hz (min)", "Lock screen ${PRESET_REFRESH}Hz (min)") to put("system", "min_refresh_rate", hz))
        steps.add(tt("Kunci layar ${PRESET_REFRESH}Hz (peak)", "Lock screen ${PRESET_REFRESH}Hz (peak)") to put("system", "peak_refresh_rate", hz))
        for ((k, label) in ANIM_KEYS) {
            steps.add(label to put("global", k, "0.5"))
        }
        steps.add(tt("Matikan blur jendela", "Disable window blur") to put("global", "disable_window_blur", "1"))
        steps.add(tt("Kurangi scan Wi-Fi", "Reduce Wi-Fi scanning") to put("global", "wifi_scan_always_enabled", "0"))
        steps.add(tt("Kurangi scan Bluetooth", "Reduce Bluetooth scanning") to put("global", "ble_scan_always_enabled", "0"))
        steps.add(tt("Matikan hemat baterai", "Turn off battery saver") to put("global", "low_power", "0"))
        steps.add(
            tt("Matikan adaptive power saver", "Disable adaptive power saver") to
                "cmd power set-adaptive-power-saver-enabled false"
        )
        if (profile.isExtreme) {
            steps.add("Fixed Performance Mode" to "cmd power set-fixed-performance-mode-enabled true")
        }

        val results = ArrayList<CmdResult>()
        for ((label, cmd) in steps) {
            results.add(runStep(label, cmd, 20000L, onProgress))
        }
        results.addAll(surfacePacingSteps(onProgress))
        // Never run `cmd game downscale` here: the game is already on screen and ColorOS
        // kills a running app when its downscale override changes. The profile's downscale
        // is pre-applied before launch by applyAutoDownscales().
        results.addAll(gameSteps(listOf(game), caps, profile.downscale, onProgress, skipDownscale = true))
        results.addAll(softFreezeSteps(ctx, listOf(game), onProgress))
        val title = L.t(
            "Auto Mode · ${game.name} · ${if (profile.isExtreme) "EXTREME" else "SMOOTH"} 60",
            "Auto Mode · ${game.name} · ${if (profile.isExtreme) "EXTREME" else "SMOOTH"} 60"
        )
        return RunReport(title, results)
    }

    fun applyGameMode(ctx: Context, games: List<GameInfo>, onProgress: (String) -> Unit = {}): RunReport {
        val caps = gameCapabilities()
        val prefs = Prefs(ctx)
        val results = gameSteps(games, caps, prefs.gameDownscale, onProgress, onScreenPkg = currentForeground(ctx))
        prefs.activeGames = prefs.activeGames + games.map { it.pkg }
        return RunReport(tt("Game Mode diterapkan", "Game Mode applied"), results)
    }

    fun setRefresh(ctx: Context, hz: Int, onProgress: (String) -> Unit = {}): RunReport {
        val prefs = Prefs(ctx)
        ensureBackup(ctx)
        prefs.refreshTarget = hz
        val results = ArrayList<CmdResult>()
        if (hz <= 0) {
            results.add(runStep("Refresh rate Auto (min)", "settings delete system min_refresh_rate", 20000L, onProgress))
            results.add(runStep("Refresh rate Auto (peak)", "settings delete system peak_refresh_rate", 20000L, onProgress))
        } else {
            val value = "$hz.0"
            results.add(runStep(tt("Kunci layar ${hz}Hz (min)", "Lock screen ${hz}Hz (min)"), put("system", "min_refresh_rate", value), 20000L, onProgress))
            results.add(runStep(tt("Kunci layar ${hz}Hz (peak)", "Lock screen ${hz}Hz (peak)"), put("system", "peak_refresh_rate", value), 20000L, onProgress))
        }
        return RunReport(if (hz <= 0) "Refresh rate: Auto" else "Refresh rate: ${hz}Hz", results)
    }

    fun applyToggle(ctx: Context, key: String, on: Boolean, onProgress: (String) -> Unit = {}): RunReport {
        val prefs = Prefs(ctx)
        ensureBackup(ctx)
        val steps = ArrayList<Pair<String, String>>()
        val title: String
        when (key) {
            "anim_fast" -> {
                prefs.animFast = on
                title = tt("Animasi cepat ${if (on) "ON" else "OFF"}", "Fast animations ${if (on) "ON" else "OFF"}")
                for ((k, _) in ANIM_KEYS) {
                    if (on) {
                        val label = when (k) {
                            "window_animation_scale" -> tt("Animasi jendela 0.5x", "Window animation 0.5x")
                            "transition_animation_scale" -> tt("Animasi transisi 0.5x", "Transition animation 0.5x")
                            else -> tt("Animasi durasi 0.5x", "Animator duration 0.5x")
                        }
                        steps.add(label to put("global", k, "0.5"))
                    } else {
                        steps.add(restoreValueCmd(ctx, "global", k, "1.0"))
                    }
                }
            }
            "blur_off" -> {
                prefs.blurOff = on
                title = tt("Blur jendela ${if (on) "OFF" else "ON"}", "Window blur ${if (on) "OFF" else "ON"}")
                if (on) steps.add(tt("Matikan blur jendela", "Disable window blur") to put("global", "disable_window_blur", "1"))
                else steps.add(restoreValueCmd(ctx, "global", "disable_window_blur", "0"))
            }
            "scan_off" -> {
                prefs.scanOff = on
                title = tt("Scan Wi-Fi/Bluetooth ${if (on) "OFF" else "ON"}", "Wi-Fi/Bluetooth scan ${if (on) "OFF" else "ON"}")
                if (on) {
                    steps.add(tt("Kurangi scan Wi-Fi", "Reduce Wi-Fi scanning") to put("global", "wifi_scan_always_enabled", "0"))
                    steps.add(tt("Kurangi scan Bluetooth", "Reduce Bluetooth scanning") to put("global", "ble_scan_always_enabled", "0"))
                } else {
                    steps.add(restoreValueCmd(ctx, "global", "wifi_scan_always_enabled", null))
                    steps.add(restoreValueCmd(ctx, "global", "ble_scan_always_enabled", null))
                }
            }
            "fixed_perf" -> {
                prefs.fixedPerf = on
                prefs.fixedPerfApplied = on
                title = "Fixed Performance Mode ${if (on) "ON" else "OFF"}"
                steps.add("Fixed Performance Mode ${if (on) "ON" else "OFF"}" to "cmd power set-fixed-performance-mode-enabled $on")
            }
            else -> return RunReport(tt("Fine tune", "Fine tune"), emptyList())
        }
        val results = ArrayList<CmdResult>()
        for ((label, cmd) in steps) {
            results.add(runStep(label, cmd, 20000L, onProgress))
        }
        return RunReport(title, results)
    }

    fun setGameDownscale(ctx: Context, games: List<GameInfo>, percent: Int, onProgress: (String) -> Unit = {}): RunReport {
        val prefs = Prefs(ctx)
        prefs.gameDownscale = percent
        val caps = gameCapabilities()
        val results = ArrayList<CmdResult>()
        val title = if (percent <= 0) "OS Downscale: Off" else "OS Downscale: ${ratioString(percent)}x"
        if (games.isEmpty()) {
            results.add(CmdResult("OS Downscale", "-", false, tt("Belum ada game terpilih / terpasang", "No game selected / installed"), skipped = true))
            return RunReport(title, results)
        }
        if (!caps.contains("downscale")) {
            results.add(
                CmdResult(
                    "OS Downscale",
                    "cmd game downscale",
                    false,
                    tt("cmd game downscale tidak tersedia di ROM ini", "cmd game downscale is not available on this ROM"),
                    skipped = true
                )
            )
            return RunReport(title, results)
        }
        for (g in games) {
            if (percent <= 0) {
                results.add(runStep("OS Downscale off · ${g.name}", "cmd game downscale disable ${g.pkg}", 20000L, onProgress))
            } else {
                results.add(
                    runStep(
                        "OS Downscale ${ratioString(percent)}x · ${g.name}",
                        "cmd game downscale ${ratioString(percent)} ${g.pkg}",
                        20000L,
                        onProgress
                    )
                )
            }
        }
        return RunReport(title, results)
    }

    /**
     * Pre-applies each selected game's Auto Mode profile downscale. Must only run while
     * the game is off screen: ColorOS kills a running app when its downscale override
     * changes (`PlatformCompat overrides`), so a game that is currently on screen is
     * skipped here (`cmd game downscale` is never called mid-game).
     */
    fun applyAutoDownscales(ctx: Context, onProgress: (String) -> Unit = {}): RunReport {
        val prefs = Prefs(ctx)
        val caps = gameCapabilities()
        val selected = Games.selectedGames(ctx, prefs)
        val results = ArrayList<CmdResult>()
        val title = tt("Downscale Auto Mode", "Auto Mode downscale")
        if (!caps.contains("downscale")) {
            results.add(
                CmdResult(
                    title,
                    "cmd game downscale",
                    false,
                    tt("cmd game downscale tidak tersedia di ROM ini", "cmd game downscale is not available on this ROM"),
                    skipped = true
                )
            )
            return RunReport(title, results)
        }
        val onScreen = Foreground.currentPackage(ctx)
        for (g in selected) {
            val p = prefs.gameProfile(g.pkg)
            val cmd = if (p.downscale <= 0) {
                "cmd game downscale disable ${g.pkg}"
            } else {
                "cmd game downscale ${ratioString(p.downscale)} ${g.pkg}"
            }
            val label = if (p.downscale <= 0) {
                "OS Downscale Auto off · ${g.name}"
            } else {
                "OS Downscale Auto ${ratioString(p.downscale)}x · ${g.name}"
            }
            if (onScreen == g.pkg) {
                val name = L.t(
                    "Game masih di layar — downscale dilewati biar game nggak ditutup sistem",
                    "Game is still on screen — downscale skipped so the system doesn't close it"
                )
                results.add(CmdResult(label, cmd, false, name, skipped = true))
            } else {
                results.add(runStep(label, cmd, 20000L, onProgress))
            }
        }
        return RunReport(title, results)
    }

    /** Restores the manual global downscale (or disables it) without killing the game on screen. */
    fun restoreManualDownscale(
        ctx: Context,
        games: List<GameInfo>,
        percent: Int,
        onProgress: (String) -> Unit = {}
    ): RunReport {
        val caps = gameCapabilities()
        val results = ArrayList<CmdResult>()
        val title = if (percent <= 0) "OS Downscale: Off" else "OS Downscale: ${ratioString(percent)}x"
        if (games.isEmpty() || !caps.contains("downscale")) return RunReport(title, results)
        val onScreen = Foreground.currentPackage(ctx)
        for (g in games) {
            val cmd = if (percent <= 0) {
                "cmd game downscale disable ${g.pkg}"
            } else {
                "cmd game downscale ${ratioString(percent)} ${g.pkg}"
            }
            val label = if (percent <= 0) {
                "OS Downscale off · ${g.name}"
            } else {
                "OS Downscale ${ratioString(percent)}x · ${g.name}"
            }
            if (onScreen == g.pkg) {
                val name = L.t(
                    "Game masih di layar — downscale manual dilewati biar game nggak ditutup sistem",
                    "Game is still on screen — manual downscale skipped so the system doesn't close it"
                )
                results.add(CmdResult(label, cmd, false, name, skipped = true))
            } else {
                results.add(runStep(label, cmd, 20000L, onProgress))
            }
        }
        return RunReport(title, results)
    }

    fun compileGames(ctx: Context, games: List<GameInfo>, onProgress: (String) -> Unit = {}): RunReport {
        if (games.isEmpty()) {
            return RunReport(
                "Compile AOT",
                listOf(CmdResult("AOT compile", "cmd package compile", false, tt("Belum ada game terpilih / terpasang", "No game selected / installed"), skipped = true))
            )
        }
        val results = ArrayList<CmdResult>()
        for (g in games) {
            results.add(
                runStep(
                    tt("AOT compile · ${g.name} (bisa 1–3 menit)", "AOT compile · ${g.name} (takes 1–3 min)"),
                    "cmd package compile -m speed -f ${g.pkg}",
                    420000L,
                    onProgress
                )
            )
        }
        return RunReport(tt("Compile AOT selesai", "AOT compile finished"), results)
    }

    fun restoreDefaults(
        ctx: Context,
        games: List<GameInfo>,
        onProgress: (String) -> Unit = {},
        skipGameDownscale: Boolean = false
    ): RunReport {
        val prefs = Prefs(ctx)
        prefs.smoothActive = false
        prefs.thermalResetEngaged = false
        ThermalGuardService.stop(ctx)
        val backup = parseBackup(prefs.backup)
        val cmds = ArrayList<Pair<String, String>>()

        // Module 1: Surface pacing / anti-stutter / background disturbance switches.
        cmds.add(tt("SurfaceFlinger latch unsignaled off", "SurfaceFlinger latch unsignaled off") to
            "setprop debug.sf.latch_unsignaled 0")
        cmds.add(tt("SurfaceFlinger backpressure off", "SurfaceFlinger backpressure off") to
            "setprop debug.sf.disable_backpressure 0")
        cmds.add(tt("SurfaceFlinger HWC VDS off", "SurfaceFlinger HWC VDS off") to
            "setprop debug.sf.enable_hwc_vds 0")
        cmds.add(tt("HWUI renderer default", "HWUI renderer default") to
            "setprop debug.hwui.renderer ''")
        cmds.add(tt("Thermal service reset", "Thermal service reset") to
            "cmd thermalservice reset")
        cmds.add(tt("Master sync otomatis ON", "Master sync auto ON") to
            "cmd content set-master-sync-automatically true")
        cmds.add(tt("Nyalakan heads-up notifikasi", "Enable heads-up notifications") to
            "settings put global heads_up_notifications_enabled 1")

        for ((t, k) in STATE_KEYS) {
            val key = "$t|$k"
            if (backup.isEmpty()) {
                cmds.add(tt("Reset $t/$k", "Reset $t/$k") to "settings delete $t $k")
            } else {
                val v = backup[key]
                cmds.add(
                    tt("Kembalikan $t/$k", "Restore $t/$k") to if (v.isNullOrBlank() || v == "null") {
                        "settings delete $t $k"
                    } else {
                        "settings put $t $k ${shQuote(v)}"
                    }
                )
            }
        }

        val caps = gameCapabilities()
        val restoreGames = LinkedHashSet<String>()
        val names = HashMap<String, String>()
        for (g in games) {
            restoreGames.add(g.pkg)
            names[g.pkg] = g.name
        }
        for (pkg in prefs.activeGames) restoreGames.add(pkg)
        val fgPkg = if (caps.contains("downscale") && !skipGameDownscale) currentForeground(ctx) else null
        for (pkg in restoreGames) {
            if (!isPackageInstalled(ctx, pkg)) continue
            val name = names[pkg] ?: pkg
            if (caps.contains("mode")) {
                cmds.add(tt("Game Mode standar · $name", "Game Mode standard · $name") to "cmd game mode standard $pkg")
            }
            if (caps.contains("downscale") && !skipGameDownscale && fgPkg != pkg) {
                cmds.add(tt("OS Downscale nonaktif · $name", "OS Downscale off · $name") to "cmd game downscale disable $pkg")
            }
            cmds.add(tt("Bucket standby working_set · $name", "Standby bucket working_set · $name") to
                "am set-standby-bucket $pkg working_set")
            cmds.add(tt("Lepas Doze whitelist · $name", "Remove Doze whitelist · $name") to
                "cmd deviceidle whitelist -$pkg")
        }
        for (pkg in prefs.frozenApps) {
            if (pkg in restoreGames) continue
            if (!isPackageInstalled(ctx, pkg)) continue
            cmds.add(tt("Bucket standby working_set · $pkg", "Standby bucket working_set · $pkg") to
                "am set-standby-bucket $pkg working_set")
        }
        if (prefs.fixedPerfApplied || prefs.fixedPerf) {
            cmds.add(tt("Matikan Fixed Performance Mode", "Fixed Performance Mode off") to "cmd power set-fixed-performance-mode-enabled false")
        }
        cmds.add(tt("Adaptive power saver ke default", "Adaptive power saver default") to "cmd power set-adaptive-power-saver-enabled true")

        val results = ArrayList<CmdResult>()
        for ((label, cmd) in cmds) {
            val soft = cmd.startsWith("setprop debug.") ||
                cmd.startsWith("cmd thermalservice") ||
                cmd.startsWith("cmd content set-master-sync")
            if (soft) {
                results.add(runSoftStep(label, cmd, onProgress, 25000L))
            } else {
                results.add(runStep(label, cmd, 25000L, onProgress))
            }
        }

        prefs.refreshTarget = 0
        prefs.animFast = false
        prefs.blurOff = false
        prefs.scanOff = false
        prefs.fixedPerf = false
        prefs.fixedPerfApplied = false
        prefs.gameDownscale = 0
        prefs.frozenApps = emptySet()
        prefs.activeGames = emptySet()
        return RunReport("Restore Defaults", results)
    }

    // ------------------------------------------------------------------ state

    fun readState(ctx: Context): DeviceState {
        val settings = readSettings(STATE_KEYS)
        val displayOut = Shell.exec(
            "dumpsys display | grep -E 'mSupportedModes|mSupportedRefreshRates|mActiveModeId|fps=|refreshRate=' | head -40",
            20000L
        ).output
        val modes = parseModes(displayOut)
        val activeHz = parseActiveHz(displayOut)
        val caps = gameCapabilities()
        val powerHelp = Shell.exec("cmd power help", 12000L).output
        val fixedPerfSupported = powerHelp.contains("set-fixed-performance-mode-enabled")

        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val mi = ActivityManager.MemoryInfo()
        if (am != null) am.getMemoryInfo(mi)
        val freeMb = mi.availMem / (1024L * 1024L)
        val totalMb = mi.totalMem / (1024L * 1024L)

        var temp: Float? = null
        var level: Int? = null
        try {
            val intent = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (intent != null) {
                val t = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                if (t != Int.MIN_VALUE) temp = t / 10f
                val l = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                if (l >= 0) level = l
            }
        } catch (_: Throwable) {
        }

        return DeviceState(settings, modes, activeHz, caps, fixedPerfSupported, freeMb, totalMb, temp, level)
    }

    private fun parseModes(out: String): List<Int> {
        val set = sortedSetOf<Int>()
        Regex("(?:fps|refreshRate)=([0-9]+(?:\\.[0-9]+)?)").findAll(out).forEach {
            it.groupValues[1].toFloatOrNull()?.roundToInt()?.let { hz -> set.add(hz) }
        }
        Regex("mSupportedRefreshRates=\\[([^\\]]*)]").find(out)?.groupValues?.get(1)?.split(',')?.forEach {
            it.trim().toFloatOrNull()?.roundToInt()?.let { hz -> set.add(hz) }
        }
        return set.filter { it in 20..240 }
    }

    private fun parseActiveHz(out: String): Int? {
        val ids = HashMap<Int, Int>()
        val rec = Regex("id=(\\d+)[^}]*?(?:fps|refreshRate)=([0-9]+(?:\\.[0-9]+)?)")
        rec.findAll(out).forEach { m ->
            val id = m.groupValues[1].toIntOrNull() ?: return@forEach
            val hz = m.groupValues[2].toFloatOrNull()?.roundToInt() ?: return@forEach
            ids[id] = hz
        }
        val active = Regex("mActiveModeId=(\\d+)").find(out)?.groupValues?.get(1)?.toIntOrNull()
        return active?.let { ids[it] }
    }
}
