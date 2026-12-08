package com.gpudm.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gpudm.root.RootShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

data class CpuCluster(
    val id: String, val cpus: String, val gov: String, val cur: Long, val min: Long, val max: Long,
    val hwMin: Long, val hwMax: Long, val govs: List<String>, val freqs: List<Long>
)

data class GpuNode(
    val name: String, val gov: String, val cur: Long, val min: Long, val max: Long,
    val govs: List<String>, val freqs: List<Long>
)

data class KernelSnap(
    val soc: Map<String, String>,
    val vendor: String,
    val cpus: List<CpuCluster>,
    val gpus: List<GpuNode>,
    val gpuExtra: Map<String, String>,
    val thermal: List<Pair<String, Double>>,
    val battery: Map<String, String>,
    val mem: Map<String, Long>,
    val swappiness: Int?,
    val io: Map<String, String>,
    val tcpCur: String,
    val tcpAvail: List<String>,
    val cpuLoad: Int?,
    val origCount: Int
)

/** Konversi angka frekuensi mentah (kHz untuk CPU, Hz untuk devfreq) ke MHz. */
fun mhz(v: Long): Long = when {
    v >= 100_000_000L -> v / 1_000_000L
    v >= 10_000L -> v / 1000L
    else -> v
}

fun socVendor(soc: Map<String, String>): String {
    val man = soc["soc.manufacturer"].orEmpty().lowercase()
    val plat = soc["soc.platform"].orEmpty().lowercase()
    val hw = soc["soc.hardware"].orEmpty().lowercase()
    val all = "$man $plat $hw"
    return when {
        "qualcomm" in all || hw.startsWith("qcom") ||
            Regex("^(msm|sdm|sm\\d|kona|lahaina|taro|kalama|pineapple|lito|bengal|holi|trinket|atoll)").containsMatchIn(plat) ->
            "Qualcomm Snapdragon"
        "mediatek" in all || plat.startsWith("mt") -> "MediaTek"
        "samsung" in all || "exynos" in all || plat.startsWith("exynos") || plat.startsWith("universal") || plat.startsWith("s5e") ->
            "Samsung Exynos"
        "unisoc" in all || "spreadtrum" in all || plat.startsWith("ums") || plat.startsWith("sc") || plat.startsWith("sp") ->
            "Unisoc"
        "google" in all || plat.startsWith("gs") || "zuma" in plat -> "Google Tensor"
        "hisilicon" in all || plat.startsWith("kirin") -> "HiSilicon Kirin"
        else -> man.ifBlank { "Tidak dikenali" }
    }
}

class KernelViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    private val _snap = MutableStateFlow<KernelSnap?>(null)
    val snap: StateFlow<KernelSnap?> = _snap.asStateFlow()
    private val _msg = MutableStateFlow("")
    val msg: StateFlow<String> = _msg.asStateFlow()
    private val _live = MutableStateFlow(false)
    val live: StateFlow<Boolean> = _live.asStateFlow()
    private val _interval = MutableStateFlow(2000)
    val interval: StateFlow<Int> = _interval.asStateFlow()
    private val _error = MutableStateFlow("")
    val error: StateFlow<String> = _error.asStateFlow()

    private var job: Job? = null
    private var prevStat: List<Long>? = null
    private val safe = Regex("[A-Za-z0-9_.@-]+")

    fun setInterval(ms: Int) { _interval.value = ms }

    fun setLive(on: Boolean) {
        _live.value = on
        job?.cancel()
        if (!on) return
        job = viewModelScope.launch(Dispatchers.IO) {
            while (isActive) {
                refreshOnce()
                delay(_interval.value.toLong())
            }
        }
    }

    fun refreshNow() { viewModelScope.launch(Dispatchers.IO) { refreshOnce() } }

    private fun script(): File {
        val dir = File(ctx.cacheDir, "vortex_stage").apply { mkdirs() }
        val f = File(dir, "vortex_kernel.sh")
        ctx.assets.open("scripts/vortex_kernel.sh").use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        return f
    }

    private fun refreshOnce() {
        val r = RootShell.exec("sh '${script().absolutePath}' snapshot", root = true, timeoutSec = 15)
        if (!r.ok && r.out.isBlank()) { _error.value = "Root tidak tersedia / gagal membaca: ${r.err}"; return }
        _error.value = ""
        _snap.value = parse(r.out)
    }

    fun set(what: String, a: String, b: String = "x") {
        if (!safe.matches(what) || !safe.matches(a) || !safe.matches(b)) { _msg.value = "Nilai tidak valid"; return }
        viewModelScope.launch(Dispatchers.IO) {
            val r = RootShell.exec("sh '${script().absolutePath}' set $what $a $b", root = true, timeoutSec = 20)
            _msg.value = r.out.ifBlank { r.err.ifBlank { "tidak ada keluaran" } }
            refreshOnce()
        }
    }

    fun reset() {
        viewModelScope.launch(Dispatchers.IO) {
            val r = RootShell.exec("sh '${script().absolutePath}' reset", root = true, timeoutSec = 30)
            _msg.value = r.out.ifBlank { r.err.ifBlank { "tidak ada keluaran" } }
            refreshOnce()
        }
    }

    private fun parse(text: String): KernelSnap {
        val kv = LinkedHashMap<String, String>()
        for (line in text.lines()) {
            val i = line.indexOf('=')
            if (i > 0) kv[line.substring(0, i)] = line.substring(i + 1).trim()
        }
        fun num(k: String): Long = kv[k]?.toLongOrNull() ?: 0L
        fun list(k: String): List<String> = kv[k].orEmpty().split(' ').filter { it.isNotBlank() }

        val soc = kv.filterKeys { it.startsWith("soc.") }

        val cpuIds = kv.keys.filter { it.startsWith("cpu.") && it.endsWith(".gov") }
            .map { it.removePrefix("cpu.").removeSuffix(".gov") }
            .sortedBy { it.toIntOrNull() ?: 0 }
        val cpus = cpuIds.map { id ->
            val p = "cpu.$id."
            CpuCluster(
                id, kv[p + "cpus"].orEmpty(), kv[p + "gov"].orEmpty(), num(p + "cur"), num(p + "min"), num(p + "max"),
                num(p + "hwmin"), num(p + "hwmax"), list(p + "govs"),
                list(p + "freqs").mapNotNull { it.toLongOrNull() }.sorted()
            )
        }

        val gpuNames = kv.keys.filter { it.startsWith("gpu.") && it.endsWith(".gov") }
            .map { it.removePrefix("gpu.").removeSuffix(".gov") }
        val gpus = gpuNames.map { n ->
            val p = "gpu.$n."
            GpuNode(
                n, kv[p + "gov"].orEmpty(), num(p + "cur"), num(p + "min"), num(p + "max"), list(p + "govs"),
                list(p + "freqs").mapNotNull { it.toLongOrNull() }.sorted()
            )
        }
        val gpuExtra = kv.filterKeys { it.startsWith("gpuextra.") }.mapKeys { it.key.removePrefix("gpuextra.") }

        val thermal = kv.filterKeys { it.startsWith("thermal.") }.values.mapNotNull { v ->
            val type = v.substringBefore('|')
            val raw = v.substringAfter('|', "").toDoubleOrNull() ?: return@mapNotNull null
            val c = if (kotlin.math.abs(raw) >= 1000) raw / 1000.0 else raw
            if (c < -40 || c > 150) null else type to c
        }

        val battery = kv.filterKeys { it.startsWith("bat.") }.mapKeys { it.key.removePrefix("bat.") }
        val mem = kv.filterKeys { it.startsWith("mem.") }.mapKeys { it.key.removePrefix("mem.") }
            .mapNotNull { (k, v) -> v.toLongOrNull()?.let { k to it } }.toMap()
        val io = kv.filterKeys { it.startsWith("io.") }.mapKeys { it.key.removePrefix("io.") }

        var load: Int? = null
        val st = kv["stat"].orEmpty().split(' ').mapNotNull { it.toLongOrNull() }
        if (st.size >= 4) {
            val prev = prevStat
            if (prev != null && prev.size == st.size) {
                val dTotal = st.sum() - prev.sum()
                val dIdle = (st[3] + st.getOrElse(4) { 0L }) - (prev[3] + prev.getOrElse(4) { 0L })
                if (dTotal > 0) load = (100 * (dTotal - dIdle) / dTotal).toInt().coerceIn(0, 100)
            }
            prevStat = st
        }

        return KernelSnap(
            soc = soc, vendor = socVendor(soc), cpus = cpus, gpus = gpus, gpuExtra = gpuExtra, thermal = thermal,
            battery = battery, mem = mem, swappiness = kv["vm.swappiness"]?.toIntOrNull(), io = io,
            tcpCur = kv["tcp.cur"].orEmpty(), tcpAvail = list("tcp.avail"), cpuLoad = load,
            origCount = kv["orig.count"]?.toIntOrNull() ?: 0
        )
    }
}
