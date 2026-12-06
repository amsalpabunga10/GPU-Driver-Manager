package com.gpudm.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gpudm.elf.Analysis
import com.gpudm.elf.CompatEngine
import com.gpudm.elf.DriverPipeline
import com.gpudm.root.RootShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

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
        val files = DriverPipeline.stage(ctx, uri)
        if (files.isEmpty()) {
            _status.value = "Tidak ada file .so ditemukan."
            return@launchWork
        }
        show(DriverPipeline.analyze(files).map { it.analysis })
    }

    /** Menjalankan pemeriksaan yang sama pada driver bawaan sistem (kalibrasi mesin). */
    fun analyzeSystemReference() = launchWork("Menyalin driver sistem (root)...") {
        val dir = File(ctx.cacheDir, "ref").apply { deleteRecursively(); mkdirs() }
        val staged = mutableListOf<DriverPipeline.Staged>()
        val errors = mutableListOf<Analysis>()
        for ((src, tag) in listOf(
            "/vendor/lib64/egl/libGLES_mali.so" to "64",
            "/vendor/lib/egl/libGLES_mali.so" to "32"
        )) {
            val dest = File(dir, "libGLES_mali_$tag.so")
            val r = RootShell.exec(
                "cat '$src' > '${dest.absolutePath}' && chmod 644 '${dest.absolutePath}'",
                root = true, timeoutSec = 60
            )
            if (r.ok && dest.exists()) staged += DriverPipeline.Staged("SISTEM: $src", dest)
            else errors += CompatEngine.failed("SISTEM: $src", r.err.ifBlank { "gagal menyalin (root ditolak?)" })
        }
        show(errors + DriverPipeline.analyze(staged).map { it.analysis })
    }

    private fun show(list: List<Analysis>) {
        _results.value = list
        _status.value = "Selesai: ${list.size} file dianalisis (kernel: ${DriverPipeline.readKbase().ifBlank { "?" }})"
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
}
