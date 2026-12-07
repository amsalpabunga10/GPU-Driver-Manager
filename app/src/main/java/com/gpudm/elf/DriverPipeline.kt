package com.gpudm.elf

import android.content.Context
import android.net.Uri
import android.os.Build
import com.gpudm.root.RootShell
import java.io.File
import java.util.zip.ZipFile

/** Alur bersama: salin/ekstrak file pilihan, analisis ELF, pemeriksaan kompatibilitas. */
object DriverPipeline {
    data class Staged(val name: String, val file: File)
    data class Item(val name: String, val file: File, val analysis: Analysis)

    /** Salin file pilihan ke cache; kalau zip, ekstrak hanya entri .so (maks 20, nama aman). */
    fun stage(ctx: Context, uri: Uri): List<Staged> {
        val dir = File(ctx.cacheDir, "cand").apply { deleteRecursively(); mkdirs() }
        val raw = File(dir, "input.bin")
        val input = ctx.contentResolver.openInputStream(uri) ?: error("tidak bisa membuka file")
        input.use { i -> raw.outputStream().use { o -> i.copyTo(o) } }

        val magic = ByteArray(4)
        raw.inputStream().use { it.read(magic) }
        val isZip = magic[0] == 0x50.toByte() && magic[1] == 0x4B.toByte()
        if (!isZip) return listOf(Staged("file pilihan", raw))

        val out = mutableListOf<Staged>()
        ZipFile(raw).use { z ->
            for (e in z.entries()) {
                if (e.isDirectory) continue
                val base = e.name.substringAfterLast('/')
                if (base == "meta.json" && e.size < 64 * 1024) {
                    z.getInputStream(e).use { i -> File(dir, "meta.json").outputStream().use { o -> i.copyTo(o) } }
                    continue
                }
                if (!(base.endsWith(".so") || base.contains(".so."))) continue
                if (e.size > 300L * 1024 * 1024 || out.size >= 20) continue
                val safeBase = base.replace(Regex("[^A-Za-z0-9._+-]"), "_")
                val dest = File(dir, "${out.size}_$safeBase")
                z.getInputStream(e).use { i -> dest.outputStream().use { o -> i.copyTo(o) } }
                out += Staged(e.name, dest)
            }
        }
        raw.delete()
        return out
    }

    fun analyze(files: List<Staged>): List<Item> {
        val kbase = readKbase()
        val abis = Build.SUPPORTED_ABIS.toList()
        return files.map { s ->
            val a = try {
                val info = ElfInspector.inspect(s.file)
                CompatEngine.evaluate(s.name, info, kbase, abis, checkDeps(info.needed, info.bits))
            } catch (e: ElfFormatException) {
                CompatEngine.failed(s.name, e.message ?: "format ELF tidak valid")
            }
            Item(s.name, s.file, a)
        }
    }

    fun readKbase(): String {
        val cmd = "cat /sys/module/mali_kbase/version"
        var r = RootShell.exec(cmd, root = true)
        if (!r.ok) r = RootShell.exec(cmd, root = false)
        return if (r.ok) r.out else ""
    }

    /** Cek keberadaan library NEEDED di path sistem lewat satu skrip shell. */
    private fun checkDeps(needed: List<String>, bits: Int): Map<String, Boolean>? {
        val safe = needed.filter { CompatEngine.SAFE_NAME.matches(it) }
        if (safe.isEmpty()) return emptyMap()
        val script = buildString {
            append("L=${if (bits == 64) "lib64" else "lib"}\n")
            for (n in safe) {
                append("f=0; for d in /vendor/\$L /system/\$L /system_ext/\$L /odm/\$L /apex/*/\$L /apex/*/\$L/bionic; do ")
                append("[ -e \"\$d/$n\" ] && f=1 && break; done; echo \"$n=\$f\"\n")
            }
        }
        var r = RootShell.exec(script, root = true)
        if (!r.ok) r = RootShell.exec(script, root = false)
        if (!r.ok) return null
        return r.out.lines().mapNotNull { l ->
            val i = l.lastIndexOf('=')
            if (i > 0) l.substring(0, i) to (l.substring(i + 1).trim() == "1") else null
        }.toMap()
    }
}
