package com.gpudm.ui

import android.app.Application
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gpudm.elf.Analysis
import com.gpudm.elf.CompatEngine
import com.gpudm.elf.ElfFormatException
import com.gpudm.elf.ElfInspector
import com.gpudm.root.RootShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.zip.ZipFile

class AnalyzerViewModel(app: Application) : AndroidViewModel(app) {
    private val _results = MutableStateFlow<List<Analysis>>(emptyList())
    val results: StateFlow<List<Analysis>> = _results.asStateFlow()
    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val ctx get() = getApplication<Application>()

    fun reportText(): String = _results.value.joinToString("\n\n") { it.toText() }

    fun analyzeUri(uri: Uri) = launchWork("Menyalin & menganalisis...") {
        val files = stage(uri)
        if (files.isEmpty()) {
            _status.value = "Tidak ada file .so ditemukan."
            return@launchWork
        }
        analyzeAll(files)
    }

    /** Menjalankan pemeriksaan yang sama pada driver bawaan sistem (kalibrasi mesin). */
    fun analyzeSystemReference() = launchWork("Menyalin driver sistem (root)...") {
        val dir = File(ctx.cacheDir, "ref").apply { deleteRecursively(); mkdirs() }
        val list = mutableListOf<Pair<String, File>>()
        val errors = mutableListOf<Analysis>()
        for ((src, tag) in listOf(
            "/vendor/lib64/egl/libGLES_mali.so" to "64",
            "/vendor/lib/egl/libGLES_mali.so" to "32"
        )) {
            val dest = File(dir, "libGLES_mali_$tag.so")
            val r = RootShell.exec("cat '$src' > '${dest.absolutePath}' && chmod 644 '${dest.absolutePath}'", root = true, timeoutSec = 60)
            if (r.ok && dest.exists()) list += "SISTEM: $src" to dest
            else errors += CompatEngine.failed("SISTEM: $src", r.err.ifBlank { "gagal menyalin (root ditolak?)" })
        }
        analyzeAll(list, errors)
    }

    private fun launchWork(msg: String, block: suspend () -> Unit) {
        if (_busy.value) return
        _busy.value = true
        _status.value = msg
        viewModelScope.launch(Dispatchers.IO) {
            try {
                block()
            } catch (e: Exception) {
                _status.value = "Error: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                _busy.value = false
            }
        }
    }

    private fun analyzeAll(files: List<Pair<String, File>>, pre: List<Analysis> = emptyList()) {
        val kbase = readKbase()
        val abis = Build.SUPPORTED_ABIS.toList()
        val out = pre.toMutableList()
        for ((name, f) in files) {
            out += try {
                val info = ElfInspector.inspect(f)
                val deps = checkDeps(info.needed, info.bits)
                CompatEngine.evaluate(name, info, kbase, abis, deps)
            } catch (e: ElfFormatException) {
                CompatEngine.failed(name, e.message ?: "format ELF tidak valid")
            }
        }
        _results.value = out
        _status.value = "Selesai: ${out.size} file dianalisis (kernel: ${kbase.ifBlank { "?" }})"
    }

    private fun readKbase(): String {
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

    /** Salin file pilihan ke cache; kalau zip, ekstrak hanya entri .so (maks 20, nama aman). */
    private fun stage(uri: Uri): List<Pair<String, File>> {
        val dir = File(ctx.cacheDir, "cand").apply { deleteRecursively(); mkdirs() }
        val raw = File(dir, "input.bin")
        val input = ctx.contentResolver.openInputStream(uri) ?: error("tidak bisa membuka file")
        input.use { i -> raw.outputStream().use { o -> i.copyTo(o) } }

        val magic = ByteArray(4)
        raw.inputStream().use { it.read(magic) }
        val isZip = magic[0] == 0x50.toByte() && magic[1] == 0x4B.toByte()
        if (!isZip) return listOf("file pilihan" to raw)

        val out = mutableListOf<Pair<String, File>>()
        ZipFile(raw).use { z ->
            for (e in z.entries()) {
                if (e.isDirectory) continue
                val base = e.name.substringAfterLast('/')
                if (!(base.endsWith(".so") || base.contains(".so."))) continue
                if (e.size > 300L * 1024 * 1024 || out.size >= 20) continue
                val safeBase = base.replace(Regex("[^A-Za-z0-9._+-]"), "_")
                val dest = File(dir, "${out.size}_$safeBase")
                z.getInputStream(e).use { i -> dest.outputStream().use { o -> i.copyTo(o) } }
                out += e.name to dest
            }
        }
        raw.delete()
        return out
    }
}
