package com.lightkrusher.flow

import android.content.Context

data class GameInfo(val pkg: String, val name: String, val tag: String = "")

object Games {
    const val CODM = "com.activision.callofduty.shooter"

    /** Popular games first; any other installed game can be added manually. */
    val CATALOG = listOf(
        GameInfo(CODM, "Call of Duty: Mobile", "CODM"),
        GameInfo("com.garena.game.codm", "Call of Duty: Mobile (Garena)", "CODM"),
        GameInfo("com.vng.codmvn", "Call of Duty: Mobile (VNG)", "CODM"),
        GameInfo("com.activision.callofduty.warzone", "Call of Duty: Warzone", "CODM"),
        GameInfo("com.tencent.tmgp.cod", "Call of Duty Mobile (CN)", "CODM"),
        GameInfo("com.tencent.ig", "PUBG Mobile", "PUBG"),
        GameInfo("com.pubg.imobile", "PUBG Mobile (KR)", "PUBG"),
        GameInfo("com.tencent.tmgp.pubgmhd", "PUBG Mobile (CN)", "PUBG"),
        GameInfo("com.mobile.legends", "Mobile Legends: Bang Bang", "MLBB"),
        GameInfo("com.dts.freefireth", "Free Fire", "FF"),
        GameInfo("com.dts.freefiremax", "Free Fire MAX", "FF"),
        GameInfo("com.miHoYo.GenshinImpact", "Genshin Impact"),
        GameInfo("com.HoYoverse.hkrpgoversea", "Honkai: Star Rail"),
        GameInfo("jp.konami.pesam", "eFootball"),
        GameInfo("com.ea.gp.fifamobile", "EA SPORTS FC Mobile"),
        GameInfo("com.roblox.client", "Roblox"),
        GameInfo("com.supercell.brawlstars", "Brawl Stars"),
        GameInfo("com.supercell.clashofclans", "Clash of Clans"),
        GameInfo("com.supercell.clashroyale", "Clash Royale"),
        GameInfo("com.mojang.minecraftpe", "Minecraft"),
        GameInfo("com.innersloth.spacemafia", "Among Us"),
        GameInfo("com.axlebolt.standoff2", "Standoff 2"),
        GameInfo("com.gameloft.android.ANMP.GloftA9HM", "Asphalt 9"),
        GameInfo("com.kiloo.subwaysurf", "Subway Surfers"),
        GameInfo("com.miniclip.eightballpool", "8 Ball Pool"),
        GameInfo("com.epicgames.fortnite", "Fortnite")
    )

    fun isInstalled(ctx: Context, pkg: String): Boolean = try {
        ctx.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (t: Throwable) {
        false
    }

    fun appLabel(ctx: Context, pkg: String): String = try {
        val ai = ctx.packageManager.getApplicationInfo(pkg, 0)
        ctx.packageManager.getApplicationLabel(ai).toString()
    } catch (t: Throwable) {
        pkg
    }

    /** Installed games filtered by the per-game checkboxes in the Game tab. */
    fun selectedGames(ctx: Context, prefs: Prefs): List<GameInfo> {
        val installed = installedGames(ctx, prefs.customGames)
        val enabled = prefs.enabledGames() ?: return installed
        return installed.filter { enabled.contains(it.pkg) }
    }

    /** True when pkg is a checked game (used by Auto Mode and the overlay). */
    fun isSelected(ctx: Context, prefs: Prefs, pkg: String): Boolean {
        val enabled = prefs.enabledGames()
        if (enabled != null && !enabled.contains(pkg)) return false
        if (!isInstalled(ctx, pkg)) return false
        return CATALOG.any { it.pkg == pkg } || prefs.customGames.contains(pkg)
    }

    /** Installed catalog games (catalog order) + installed custom packages. */
    fun installedGames(ctx: Context, custom: Set<String>): List<GameInfo> {
        val out = ArrayList<GameInfo>()
        val seen = HashSet<String>()
        for (g in CATALOG) {
            if (isInstalled(ctx, g.pkg) && seen.add(g.pkg)) out.add(g)
        }
        for (p in custom) {
            if (!seen.add(p)) continue
            if (!isInstalled(ctx, p)) continue
            out.add(GameInfo(p, appLabel(ctx, p), "Manual"))
        }
        return out
    }
}
