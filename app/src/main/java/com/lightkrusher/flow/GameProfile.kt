package com.lightkrusher.flow

/** Per-game Auto Mode profile: mode is "smooth" or "extreme". */
data class GameProfile(val mode: String, val downscale: Int) {
    val isExtreme: Boolean get() = mode == "extreme"

    fun encode(): String = "$mode|$downscale"

    companion object {
        fun decode(raw: String?): GameProfile? {
            if (raw.isNullOrBlank()) return null
            val parts = raw.split('|')
            if (parts.size != 2) return null
            val mode = parts[0].trim().lowercase()
            if (mode != "smooth" && mode != "extreme") return null
            val down = parts[1].trim().toIntOrNull() ?: return null
            if (down !in FlowEngine.DOWNSCALE_OPTIONS) return null
            return GameProfile(mode, down)
        }
    }
}

/** Summary of the last game session collected by the FPS overlay. */
data class SessionSummary(
    val pkg: String,
    val startedAt: Long,
    val durationSec: Int,
    val avgFps: Int,
    val minFps: Int,
    val maxTempTenths: Int,
    val batteryStart: Int,
    val batteryEnd: Int,
    val samples: Int
) {
    fun encode(): String =
        "$pkg|$startedAt|$durationSec|$avgFps|$minFps|$maxTempTenths|$batteryStart|$batteryEnd|$samples"

    companion object {
        fun decode(raw: String?): SessionSummary? {
            if (raw.isNullOrBlank()) return null
            val p = raw.split('|')
            if (p.size != 9) return null
            val pkg = p[0].trim()
            if (pkg.isEmpty()) return null
            return SessionSummary(
                pkg = pkg,
                startedAt = p[1].toLongOrNull() ?: return null,
                durationSec = p[2].toIntOrNull() ?: 0,
                avgFps = p[3].toIntOrNull() ?: 0,
                minFps = p[4].toIntOrNull() ?: 0,
                maxTempTenths = p[5].toIntOrNull() ?: 0,
                batteryStart = p[6].toIntOrNull() ?: -1,
                batteryEnd = p[7].toIntOrNull() ?: -1,
                samples = p[8].toIntOrNull() ?: 0
            )
        }
    }
}
