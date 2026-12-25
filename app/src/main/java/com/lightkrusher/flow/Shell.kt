package com.lightkrusher.flow

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku
import java.util.concurrent.TimeUnit

/**
 * Shizuku bridge for LIGHT-Flow.
 *
 * All privileged work runs through Shizuku's ADB-shell process (uid 2000 when
 * Shizuku is started over ADB, or uid 0 with root). No root required.
 */
object Shell {
    data class Result(val ok: Boolean, val exit: Int, val output: String, val timedOut: Boolean = false)

    fun ping(): Boolean = try {
        Shizuku.pingBinder()
    } catch (t: Throwable) {
        false
    }

    fun granted(): Boolean = try {
        ping() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (t: Throwable) {
        false
    }

    fun isRoot(): Boolean = try {
        ping() && Shizuku.getUid() == 0
    } catch (t: Throwable) {
        false
    }

    fun exec(cmd: String, timeoutMs: Long = 15000L): Result {
        if (!granted()) {
            return Result(false, -1, "Shizuku belum aktif atau izin belum diberikan")
        }
        return try {
            val stringArray = emptyArray<String>()::class.java
            val method = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                stringArray,
                stringArray,
                String::class.java
            )
            method.isAccessible = true
            val process = method.invoke(
                null,
                arrayOf("/system/bin/sh", "-c", "$cmd 2>&1"),
                null,
                null
            ) as Process
            collect(process, timeoutMs)
        } catch (t: Throwable) {
            Result(false, -1, t.message ?: t.javaClass.simpleName)
        }
    }

    private fun collect(process: Process, timeoutMs: Long): Result {
        val sb = StringBuilder()
        val reader = Thread {
            try {
                process.inputStream.bufferedReader().use { r ->
                    val buf = CharArray(4096)
                    while (true) {
                        val n = r.read(buf)
                        if (n < 0) break
                        if (n > 0) {
                            synchronized(sb) { sb.append(buf, 0, n) }
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }
        reader.isDaemon = true
        reader.start()

        val finished = try {
            process.waitFor(timeoutMs.coerceAtLeast(1000L), TimeUnit.MILLISECONDS)
        } catch (t: Throwable) {
            false
        }
        if (!finished) {
            try {
                process.destroy()
            } catch (_: Throwable) {
            }
        }
        try {
            reader.join(700L)
        } catch (_: Throwable) {
        }
        val exit = if (finished) {
            try {
                process.exitValue()
            } catch (t: Throwable) {
                -1
            }
        } else {
            -1
        }
        val output = synchronized(sb) { sb.toString() }.trim()
        return Result(finished && exit == 0, exit, output, !finished)
    }
}
