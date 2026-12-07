package com.gpudm.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gpudm.elf.DriverPipeline
import com.gpudm.elf.Level
import com.gpudm.root.RootShell
import com.gpudm.store.DriverFile
import com.gpudm.store.DriverPkg
import com.gpudm.store.Profile
import com.gpudm.store.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.security.MessageDigest
import java.util.UUID

class PerGameViewModel(app: Application) : AndroidViewModel(app) {
    data class AppEntry(val label: String, val pkg: String)

    private val ctx get() = getApplication<Application>()
    private val pkgRe = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")

    private val _drivers = MutableStateFlow(Store.drivers(app))
    val drivers: StateFlow<List<DriverPkg>> = _drivers.asStateFlow()
    private val _profiles = MutableStateFlow(Store.profiles(app))
    val profiles: StateFlow<List<Profile>> = _profiles.asStateFlow()
    private val _apps = MutableStateFlow<List<AppEntry>>(emptyList())
    val apps: StateFlow<List<AppEntry>> = _apps.asStateFlow()
    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status.asStateFlow()
    private val _service = MutableStateFlow("")
    val service: StateFlow<String> = _service.asStateFlow()
    private val _log = MutableStateFlow("")
    val log: StateFlow<String> = _log.asStateFlow()
    private val _autoDisabled = MutableStateFlow<Set<String>>(emptySet())
    val autoDisabled: StateFlow<Set<String>> = _autoDisabled.asStateFlow()
    private val _safeMode = MutableStateFlow(false)
    val safeMode: StateFlow<Boolean> = _safeMode.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()
    private val _dirty = MutableStateFlow(false)
    val dirty: StateFlow<Boolean> = _dirty.asStateFlow()
    private val _method = MutableStateFlow(Store.method(app))
    val method: StateFlow<String> = _method.asStateFlow()
    private val _verdicts = MutableStateFlow<Map<String, String>>(emptyMap())
    val verdicts: StateFlow<Map<String, String>> = _verdicts.asStateFlow()

    // ---------- profil ----------
    fun loadApps() {
        if (_apps.value.isNotEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val pm = ctx.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            _apps.value = pm.queryIntentActivities(intent, 0)
                .map { AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
                .filter { it.pkg != ctx.packageName }
                .distinctBy { it.pkg }
                .sortedBy { it.label.lowercase() }
        }
    }

    fun addProfile(a: AppEntry) {
        if (!pkgRe.matches(a.pkg) || _profiles.value.any { it.pkg == a.pkg }) return
        saveProfiles(_profiles.value + Profile(a.pkg, a.label, null, true))
    }

    fun removeProfile(pkg: String) = saveProfiles(_profiles.value.filter { it.pkg != pkg })

    fun setDriver(pkg: String, driverId: String?) =
        saveProfiles(_profiles.value.map { if (it.pkg == pkg) it.copy(driverId = driverId) else it })

    fun setEnabled(pkg: String, on: Boolean) =
        saveProfiles(_profiles.value.map { if (it.pkg == pkg) it.copy(enabled = on) else it })

    fun setMethod(m: String) {
        Store.setMethod(ctx, m)
        _method.value = m
        _dirty.value = true
    }

    private fun saveProfiles(list: List<Profile>) {
        _profiles.value = list
        Store.saveProfiles(ctx, list)
        _dirty.value = true
    }

    // ---------- pustaka driver ----------
    fun importDriver(uri: Uri) = work("Mengimpor & menganalisis driver...") {
        val staged = DriverPipeline.stage(ctx, uri)
        if (staged.isEmpty()) { _status.value = "Tidak ada file .so di pilihan itu."; return@work }
        saveItems(DriverPipeline.analyze(staged), displayName(uri))
    }

    /** Driver uji = salinan driver stok. Isinya identik, tapi file/inode-nya berbeda, jadi bisa
     *  membuktikan jalur kustom dipakai game tanpa risiko driver asing. */
    fun createTestDriver() = work("Membuat driver uji dari salinan driver stok...") {
        val egl = RootShell.exec("getprop ro.hardware.egl", root = false).out.trim()
        if (!Regex("[A-Za-z0-9_]+").matches(egl)) { _status.value = "ro.hardware.egl tidak terbaca"; return@work }
        val dir = File(ctx.cacheDir, "ref_test").apply { deleteRecursively(); mkdirs() }
        val staged = mutableListOf<DriverPipeline.Staged>()
        for ((bits, src) in listOf(
            64 to "/vendor/lib64/egl/libGLES_$egl.so",
            32 to "/vendor/lib/egl/libGLES_$egl.so"
        )) {
            val dest = File(dir, "stok_$bits.so")
            val r = RootShell.exec(
                "cat '$src' > '${dest.absolutePath}' && chmod 644 '${dest.absolutePath}'",
                root = true, timeoutSec = 60
            )
            if (r.ok && dest.exists() && dest.length() > 0) staged += DriverPipeline.Staged(src, dest)
        }
        if (staged.isEmpty()) { _status.value = "Gagal menyalin driver stok (root ditolak?)"; return@work }
        saveItems(DriverPipeline.analyze(staged), "Driver uji (salinan stok)")
    }

    private fun saveItems(items: List<DriverPipeline.Item>, name: String) {
        val notes = StringBuilder()
        val usable = mutableMapOf<Int, DriverPipeline.Item>()
        for (item in items) {
            val a = item.analysis
            val info = a.info
            if (info == null) { notes.appendLine("- ${item.name}: ${a.error}"); continue }
            if (a.verdictLevel == Level.FAIL) {
                val why = a.checks.firstOrNull { it.level == Level.FAIL }
                notes.appendLine("- ${item.name}: ditolak (${why?.title}: ${why?.detail})")
                continue
            }
            val okRole = "EGL/GLES" in a.roles && a.roles.any { it.startsWith("Vulkan HAL") }
            if (!okRole) {
                notes.appendLine("- ${item.name}: bukan blob EGL/GLES + Vulkan HAL (HMI), tidak bisa dipasang lewat jalur sistem")
                continue
            }
            val cur = usable[info.bits]
            if (cur == null || (item.name.contains("/egl/") && !cur.name.contains("/egl/"))) usable[info.bits] = item
        }
        if (usable.isEmpty()) {
            _status.value = "Tidak ada file yang layak disimpan:\n$notes".trim()
            return
        }
        val id = UUID.randomUUID().toString().take(8)
        val files = usable.map { (bits, item) ->
            val dest = Store.driverFile(ctx, id, bits)
            dest.parentFile?.mkdirs()
            item.file.copyTo(dest, overwrite = true)
            DriverFile(
                bits, sha256(dest), item.analysis.info?.maliVersion,
                if (item.analysis.verdictLevel == Level.WARN) "WARN" else "PASS", item.name
            )
        }
        val pkg = DriverPkg(id, name, files)
        val list = _drivers.value + pkg
        Store.saveDrivers(ctx, list)
        _drivers.value = list
        _status.value = "Tersimpan: ${pkg.name} (${pkg.summary})" +
            (if (pkg.hasWarn) "\nPERINGATAN: ada pemeriksaan berstatus BERISIKO." else "") +
            (if (notes.isNotEmpty()) "\nDilewati:\n$notes" else "")
    }

    fun deleteDriver(id: String) {
        Store.driverDir(ctx, id).deleteRecursively()
        val list = _drivers.value.filter { it.id != id }
        Store.saveDrivers(ctx, list)
        _drivers.value = list
        saveProfiles(_profiles.value.map { if (it.driverId == id) it.copy(driverId = null) else it })
    }

    // ---------- layanan root ----------
    fun refreshStatus() {
        viewModelScope.launch(Dispatchers.IO) { readStatus() }
    }

    fun apply() = work("Menerapkan (salin driver, backup, layer overlay, modul)...") {
        val stage = stageScripts()
        val profs = _profiles.value.filter { it.enabled && it.driverId != null && pkgRe.matches(it.pkg) }
        val drvs = profs.mapNotNull { p -> _drivers.value.firstOrNull { it.id == p.driverId } }.distinctBy { it.id }
        val sb = StringBuilder()
        sb.appendLine("M|${_method.value}")
        for (d in drvs) for (f in d.files) {
            val src = Store.driverFile(ctx, d.id, f.bits)
            if (src.exists() && sha256(src) == f.sha256) sb.appendLine("D|${d.id}|${f.bits}|${src.absolutePath}|${f.sha256}")
        }
        for (p in profs) {
            val d = drvs.firstOrNull { it.id == p.driverId } ?: continue
            for (f in d.files) sb.appendLine("P|${p.pkg}|${f.bits}|${d.id}")
        }
        File(stage, "manifest").writeText(sb.toString())
        val r = RootShell.exec(
            "STAGE='${stage.absolutePath}'; export STAGE; sh \"\$STAGE/vortex_apply.sh\"",
            root = true, timeoutSec = 240
        )
        _status.value = (r.out + (if (r.err.isNotBlank()) "\n${r.err}" else "")).ifBlank { "tidak ada keluaran (root ditolak?)" }
        if (r.ok) _dirty.value = false
        readStatus()
    }

    fun revert() = work("Memulihkan...") { ctl("revert") }
    fun stopWatcher() = work("Menghentikan watcher...") { ctl("stop") }
    fun safeMode(on: Boolean) = work("Mengubah mode aman...") { ctl(if (on) "safe_on" else "safe_off") }

    /** Uji primitif root: nsenter, overlay/bind per proses, isolasi, chcon, notifikasi. */
    fun diagnose() = work("Menjalankan diagnosa root...") {
        val stage = stageScripts()
        val r = RootShell.exec(
            "STAGE='${stage.absolutePath}'; DIAG_PID=${android.os.Process.myPid()}; export STAGE DIAG_PID; " +
                "sh \"\$STAGE/vortex_ctl.sh\" diag",
            root = true, timeoutSec = 120
        )
        _status.value = r.out.lines().filter { !it.startsWith("###") }.joinToString("\n")
            .ifBlank { "tidak ada keluaran (root ditolak?) ${r.err}" }
    }

    /** Apakah game yang sedang berjalan memakai driver kustom atau bawaan? */
    fun verify(pkg: String) {
        if (!pkgRe.matches(pkg)) return
        viewModelScope.launch(Dispatchers.IO) {
            val stage = stageScripts()
            val r = RootShell.exec(
                "STAGE='${stage.absolutePath}'; sh \"\$STAGE/vortex_ctl.sh\" verify '$pkg'",
                root = true, timeoutSec = 60
            )
            val v = r.out.lines().firstOrNull { it.startsWith("VERDICT=") }?.removePrefix("VERDICT=")?.trim()
                ?: "ERR"
            _verdicts.value = _verdicts.value + (pkg to v)
            _status.value = "Cek driver $pkg:\n" + r.out.ifBlank { r.err }
        }
    }

    private fun ctl(cmd: String) {
        val stage = stageScripts()
        val r = RootShell.exec("STAGE='${stage.absolutePath}'; sh \"\$STAGE/vortex_ctl.sh\" $cmd", root = true, timeoutSec = 60)
        _status.value = (r.out + (if (r.err.isNotBlank()) "\n${r.err}" else "")).ifBlank { "tidak ada keluaran (root ditolak?)" }
        readStatus()
    }

    private fun readStatus() {
        val stage = stageScripts()
        val r = RootShell.exec("STAGE='${stage.absolutePath}'; sh \"\$STAGE/vortex_ctl.sh\" status", root = true, timeoutSec = 30)
        if (!r.ok) { _service.value = "root tidak tersedia / status gagal: ${r.err}"; return }
        val sec = linkedMapOf<String, StringBuilder>()
        var cur: StringBuilder? = null
        for (line in r.out.lines()) {
            if (line.startsWith("### ")) cur = StringBuilder().also { sec[line.removePrefix("### ").trim()] = it }
            else cur?.appendLine(line)
        }
        fun s(k: String) = sec[k]?.toString()?.trim().orEmpty()
        _service.value = "${s("service")}\n\nprofil aktif (bits|driver|target):\n${s("profil_aktif").ifBlank { "(kosong)" }}"
        _log.value = s("log").ifBlank { "(belum ada log)" }
        _safeMode.value = s("service").contains("mode_aman=aktif")
        _autoDisabled.value = s("dinonaktifkan_otomatis").lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    /** Hentikan paksa lalu buka game, supaya proses baru ketemu watcher sebelum memuat GPU. */
    fun launch(pkg: String) {
        viewModelScope.launch(Dispatchers.IO) {
            RootShell.exec("am force-stop '$pkg'", root = true, timeoutSec = 10)
            _verdicts.value = _verdicts.value - pkg
            delay(500)
            val i = ctx.packageManager.getLaunchIntentForPackage(pkg)
            if (i == null) { _status.value = "Tidak bisa membuka $pkg"; return@launch }
            ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            delay(8000)
            readStatus()
        }
    }

    // ---------- util ----------
    private fun stageScripts(): File {
        val dir = File(ctx.cacheDir, "vortex_stage").apply { mkdirs() }
        for (n in listOf("vortex_apply.sh", "vortex_ctl.sh", "vortex_watcher.sh", "vortex_service.sh")) {
            ctx.assets.open("scripts/$n").use { i -> File(dir, n).outputStream().use { o -> i.copyTo(o) } }
        }
        File(dir, "module.prop").writeText(
            "id=vortex_gpu_driver\nname=Vortex GPU Driver\nversion=0.4.0\nversionCode=4\nauthor=Vortex\n" +
                "description=Pemantau per-game: overlayfs/bind driver GPU kustom ke namespace proses game. Tidak mengubah /vendor.\n"
        )
        return dir
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i ->
            val b = ByteArray(1 shl 16)
            while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun displayName(uri: Uri): String =
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: "driver"

    private fun work(msg: String, block: suspend () -> Unit) {
        if (_busy.value) return
        _busy.value = true
        _status.value = msg
        viewModelScope.launch(Dispatchers.IO) {
            try { block() } catch (e: Exception) {
                _status.value = "Error: ${e.message ?: e.javaClass.simpleName}"
            } finally { _busy.value = false }
        }
    }
}
