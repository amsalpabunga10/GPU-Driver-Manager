package com.gpudm.root

import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Menjalankan skrip lewat `su` (root) atau `sh` (biasa). Skrip dikirim lewat stdin. */
object RootShell {
    data class Result(val code: Int, val out: String, val err: String) {
        val ok: Boolean get() = code == 0
    }

    fun exec(script: String, root: Boolean = true, timeoutSec: Long = 20): Result {
        return try {
            val p = ProcessBuilder(if (root) "su" else "sh").start()
            var out = ""
            var err = ""
            val tOut = thread { out = p.inputStream.bufferedReader().readText() }
            val tErr = thread { err = p.errorStream.bufferedReader().readText() }
            p.outputStream.bufferedWriter().use {
                it.write(script)
                it.write("\nexit\n")
            }
            if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) {
                p.destroyForcibly()
                return Result(-1, out.trim(), "timeout")
            }
            tOut.join(2000)
            tErr.join(2000)
            Result(p.exitValue(), out.trim(), err.trim())
        } catch (e: Exception) {
            Result(-1, "", e.message ?: e.javaClass.simpleName)
        }
    }
}
