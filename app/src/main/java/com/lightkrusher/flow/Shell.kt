package com.lightkrusher.flow

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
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

    private fun newProcess(cmd: Array<String>): Process {
        val stringArray = emptyArray<String>()::class.java
        val method = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            stringArray,
            stringArray,
            String::class.java
        )
        method.isAccessible = true
        return method.invoke(null, cmd, null, null) as Process
    }

    fun exec(cmd: String, timeoutMs: Long = 15000L): Result {
        if (!granted()) {
            return Result(false, -1, L.t(
                "Shizuku belum aktif atau izin belum diberikan",
                "Shizuku is not running or permission not granted"
            ))
        }
        return try {
            val process = newProcess(arrayOf("/system/bin/sh", "-c", "$cmd 2>&1"))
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

        // NOTE: ShizukuRemoteProcess overrides waitFor() but NOT
        // Process.waitFor(timeout, TimeUnit). The JDK default polls
        // exitValue(), and Shizuku's binder wraps IllegalThreadStateException
        // differently, so the default method throws and every command was
        // misreported as "Timeout" (and killed right away) even when it ran.
        // Call the blocking waitFor() on a helper thread and join with timeout.
        var exit = -1
        val done = CountDownLatch(1)
        val waiter = Thread {
            try {
                exit = process.waitFor()
            } catch (_: Throwable) {
            } finally {
                done.countDown()
            }
        }
        waiter.isDaemon = true
        waiter.start()

        val finished = try {
            done.await(timeoutMs.coerceAtLeast(1000L), TimeUnit.MILLISECONDS)
        } catch (_: Throwable) {
            false
        }
        if (!finished) {
            try {
                process.destroy()
            } catch (_: Throwable) {
            }
            try {
                done.await(500L, TimeUnit.MILLISECONDS)
            } catch (_: Throwable) {
            }
        }
        try {
            reader.join(if (finished) 1500L else 300L)
        } catch (_: Throwable) {
        }
        val output = synchronized(sb) { sb.toString() }.trim()
        return Result(finished && exit == 0, if (finished) exit else -1, output, !finished)
    }

    /**
     * Persistent interactive `/system/bin/sh` over one Shizuku process.
     * Used by the FPS overlay so monitoring doesn't spawn 3 processes every second.
     */
    class Stream {
        private var process: Process? = null
        private var writer: BufferedWriter? = null
        private var queue: LinkedBlockingQueue<String>? = null
        private var seq = 0

        private fun ensure() {
            val existing = process
            if (existing != null) {
                try {
                    if (existing.isAlive) return
                } catch (_: Throwable) {
                }
            }
            close()
            if (!granted()) throw IllegalStateException(L.t(
                "Shizuku belum aktif atau izin belum diberikan",
                "Shizuku is not running or permission not granted"
            ))
            val p = newProcess(arrayOf("/system/bin/sh"))
            val q = LinkedBlockingQueue<String>()
            process = p
            queue = q
            writer = BufferedWriter(OutputStreamWriter(p.outputStream, Charsets.UTF_8))
            val reader = Thread {
                val r = try {
                    BufferedReader(InputStreamReader(p.inputStream, Charsets.UTF_8))
                } catch (_: Throwable) {
                    null
                }
                if (r != null) {
                    try {
                        while (true) {
                            val line = r.readLine() ?: break
                            q.offer(line)
                        }
                    } catch (_: Throwable) {
                    } finally {
                        try {
                            r.close()
                        } catch (_: Throwable) {
                        }
                    }
                }
                q.offer(EOF)
            }
            reader.isDaemon = true
            reader.name = "flow-shell-reader"
            reader.start()
        }

        @Synchronized
        fun exec(cmd: String, timeoutMs: Long = 4000L): Result {
            if (!granted()) {
                close()
                return Result(false, -1, L.t(
                    "Shizuku belum aktif atau izin belum diberikan",
                    "Shizuku is not running or permission not granted"
                ))
            }
            return try {
                ensure()
                val q = queue ?: throw IllegalStateException("stream not ready")
                val w = writer ?: throw IllegalStateException("stream not ready")
                q.clear()
                val marker = "__FLOW_STREAM_${System.nanoTime()}_${seq++}__"
                w.write("{ ")
                w.write(cmd)
                w.write(" ; } 2>&1\n")
                w.write("printf '%s %s\\n' '$marker' \"$?\"\n")
                w.flush()

                val sb = StringBuilder()
                var exit = -1
                val deadline = System.currentTimeMillis() + timeoutMs.coerceAtLeast(500L)
                while (true) {
                    val remain = deadline - System.currentTimeMillis()
                    if (remain <= 0L) {
                        close()
                        return Result(false, -1, sb.toString().trim(), true)
                    }
                    val line = q.poll(remain, TimeUnit.MILLISECONDS)
                    if (line == null) {
                        close()
                        return Result(false, -1, sb.toString().trim(), true)
                    }
                    if (line == EOF) {
                        close()
                        return Result(false, -1, sb.toString().trim(), false)
                    }
                    if (line.startsWith("$marker ")) {
                        exit = line.substring(marker.length + 1).trim().toIntOrNull() ?: -1
                        break
                    }
                    if (sb.isNotEmpty()) sb.append('\n')
                    sb.append(line)
                }
                Result(exit == 0, exit, sb.toString().trim(), false)
            } catch (t: Throwable) {
                close()
                Result(false, -1, t.message ?: t.javaClass.simpleName)
            }
        }

        @Synchronized
        fun close() {
            val p = process
            process = null
            try {
                writer?.close()
            } catch (_: Throwable) {
            }
            writer = null
            queue = null
            if (p != null) {
                try {
                    p.destroy()
                } catch (_: Throwable) {
                }
            }
        }

        companion object {
            private const val EOF = "__FLOW_STREAM_EOF__"
        }
    }
}
