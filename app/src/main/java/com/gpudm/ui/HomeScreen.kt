package com.gpudm.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpudm.R
import com.gpudm.store.UiPrefs

private fun dot(b: Boolean): Color = if (b) IosGreen else IosGray

@Composable
fun HomeScreen(
    dash: DashboardViewModel,
    pg: PerGameViewModel,
    km: KernelViewModel,
    prefs: UiPrefs,
    onPrefs: (UiPrefs) -> Unit
) {
    val report by dash.report.collectAsState()
    val snap by km.snap.collectAsState()
    val live by km.live.collectAsState()
    val interval by km.interval.collectAsState()
    val kmsg by km.msg.collectAsState()
    val kerr by km.error.collectAsState()
    val caps by pg.caps.collectAsState()
    val service by pg.service.collectAsState()
    val activePkgs by pg.activePkgs.collectAsState()
    val safeMode by pg.safeMode.collectAsState()
    val diag by pg.diag.collectAsState()
    val method by pg.method.collectAsState()
    val boot by pg.bootModule.collectAsState()
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var dlg by remember { mutableStateOf<DialogSpec?>(null) }

    LaunchedEffect(Unit) { pg.refreshStatus(); km.setLive(true) }
    DisposableEffect(Unit) { onDispose { km.setLive(false) } }

    val version = remember {
        try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?" } catch (e: Exception) { "?" }
    }
    val watcherOn = service.contains("watcher=berjalan")
    val angleOn = caps["angle"].let { it != null && it != "tidak ada" }
    val soc = snap?.soc.orEmpty()

    IosScreen {
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 20.dp, top = 20.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(painterResource(R.mipmap.ic_launcher_foreground), contentDescription = null, modifier = Modifier.size(72.dp))
                Column {
                    Text("Vortex GPU Manager", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text("Kernel & driver GPU, kontrol real-time", style = MaterialTheme.typography.bodyMedium, color = IosGray)
                }
            }
        }

        // ---- Ringkasan ----
        item {
            IosSection("Perangkat") {
                IosRow("Chipset", value = snap?.vendor ?: "...")
                IosDivider()
                IosRow("Platform", value = listOf(soc["soc.platform"], soc["soc.model"]).filter { !it.isNullOrBlank() }.joinToString(" / ").ifBlank { "-" })
                IosDivider()
                IosRow("Kernel", value = soc["soc.kernel"] ?: "-")
                IosDivider()
                IosRow("GPU (runtime)", value = report?.gl?.renderer ?: "-")
                IosDivider()
                IosRow("Vulkan / OpenGL ES", value = "${report?.vulkanHw ?: "-"} / ${report?.glEsDeclared ?: "-"}")
                IosDivider()
                IosRow(
                    "Root", dot = dot(report?.root?.granted == true),
                    value = report?.root?.let { if (it.granted) it.provider.label else "tidak aktif" } ?: "..."
                )
            }
        }

        // ---- Fitur ----
        item {
            IosSection(
                "Fitur yang digunakan",
                "Titik hijau = aktif/tersedia. Semua perubahan driver hanya berlaku di proses game terpilih."
            ) {
                IosRow("Overlay FS per proses", "Menimpa folder driver hanya di namespace game", dot = dot(caps["overlayfs"] == "ya"),
                    value = when (diag["overlay"]) { true -> "teruji"; else -> "belum diuji" })
                IosDivider()
                IosRow("Mount ke proses lain (nsenter)", dot = dot(caps["nsenter"].let { it != null && it != "tidak ada" }),
                    value = caps["nsenter"] ?: "-")
                IosDivider()
                IosRow("Watcher game", "Menangkap game saat dibuka", dot = dot(watcherOn), value = if (watcherOn) "berjalan" else "berhenti")
                IosDivider()
                IosRow("Profil aktif", dot = dot(activePkgs.isNotEmpty()), value = "${activePkgs.size} game")
                IosDivider()
                IosRow("Paksa Vulkan (ANGLE)", "OpenGL ES -> Vulkan driver pilihan", dot = dot(angleOn),
                    value = if (angleOn) "tersedia" else "tidak ada di sistem")
                IosDivider()
                IosRow("Metode mount", value = if (method == "overlay") "Overlay" else "Bind")
                IosDivider()
                IosRow("Modul boot", dot = dot(boot), value = if (boot) "aktif" else "mati")
                IosDivider()
                IosRow("Mode aman", dot = if (safeMode) IosOrange else IosGray, value = if (safeMode) "aktif" else "nonaktif")
            }
        }

        // ---- Kernel Manager: kontrol live ----
        item {
            IosSection(
                "Kernel Manager",
                "Dibaca langsung dari kernel (sysfs). Node yang tidak ada di HP-mu tidak ditampilkan. " +
                    "Perubahan bersifat sementara sampai reboot. Proteksi termal tidak disentuh."
            ) {
                IosSwitchRow("Pantau langsung", "Perbarui nilai otomatis", checked = live) { km.setLive(it) }
                IosDivider()
                IosRow("Interval", value = "${interval / 1000} dtk", onClick = {
                    dlg = DialogSpec("Interval pembaruan", listOf("1000" to "1 detik", "2000" to "2 detik", "5000" to "5 detik"), interval.toString()) {
                        km.setInterval(it.toInt())
                    }
                })
                if (kerr.isNotBlank()) { IosDivider(); MonoBlock(kerr) }
                val s = snap
                if (s != null) {
                    IosDivider()
                    IosRow("Beban CPU total", value = s.cpuLoad?.let { "$it%" } ?: "mengukur...")
                }
            }
        }

        // ---- CPU ----
        val s = snap
        if (s != null) {
            for (c in s.cpus) {
                item {
                    IosSection("CPU cluster ${c.id} (cpu ${c.cpus})") {
                        IosRow("Frekuensi sekarang", value = "${mhz(c.cur)} MHz", dot = IosGreen)
                        IosDivider()
                        IosRow("Governor", value = c.gov, onClick = if (c.govs.isEmpty()) null else ({
                            dlg = DialogSpec("Governor cluster ${c.id}", c.govs.map { it to it }, c.gov) { km.set("cpu_gov", c.id, it) }
                        }))
                        IosDivider()
                        IosRow("Frekuensi min", value = "${mhz(c.min)} MHz", onClick = if (c.freqs.isEmpty()) null else ({
                            dlg = DialogSpec("Min cluster ${c.id}", c.freqs.map { it.toString() to "${mhz(it)} MHz" }, c.min.toString()) { km.set("cpu_min", c.id, it) }
                        }))
                        IosDivider()
                        IosRow("Frekuensi maks", value = "${mhz(c.max)} MHz", onClick = if (c.freqs.isEmpty()) null else ({
                            dlg = DialogSpec("Maks cluster ${c.id}", c.freqs.map { it.toString() to "${mhz(it)} MHz" }.reversed(), c.max.toString()) { km.set("cpu_max", c.id, it) }
                        }))
                    }
                }
            }
            if (s.cpus.isEmpty()) {
                item { IosSection("CPU") { IosRow("Node cpufreq tidak ditemukan", "Kernel tidak membuka kontrol frekuensi ke root") } }
            }

            // ---- GPU ----
            for (g in s.gpus) {
                item {
                    IosSection("GPU: ${g.name}") {
                        IosRow("Frekuensi sekarang", value = "${mhz(g.cur)} MHz", dot = IosGreen)
                        IosDivider()
                        IosRow("Governor", value = g.gov, onClick = if (g.govs.isEmpty()) null else ({
                            dlg = DialogSpec("Governor GPU", g.govs.map { it to it }, g.gov) { km.set("gpu_gov", g.name, it) }
                        }))
                        IosDivider()
                        IosRow("Frekuensi min", value = "${mhz(g.min)} MHz", onClick = if (g.freqs.isEmpty()) null else ({
                            dlg = DialogSpec("Min GPU", g.freqs.map { it.toString() to "${mhz(it)} MHz" }, g.min.toString()) { km.set("gpu_min", g.name, it) }
                        }))
                        IosDivider()
                        IosRow("Frekuensi maks", value = "${mhz(g.max)} MHz", onClick = if (g.freqs.isEmpty()) null else ({
                            dlg = DialogSpec("Maks GPU", g.freqs.map { it.toString() to "${mhz(it)} MHz" }.reversed(), g.max.toString()) { km.set("gpu_max", g.name, it) }
                        }))
                    }
                }
            }
            if (s.gpuExtra.isNotEmpty()) {
                item {
                    IosSection("GPU: node vendor (baca saja)") {
                        s.gpuExtra.entries.forEachIndexed { i, e ->
                            if (i > 0) IosDivider()
                            IosRow(e.key.substringAfterLast('/'), value = e.value.ifBlank { "-" })
                        }
                    }
                }
            }
            if (s.gpus.isEmpty() && s.gpuExtra.isEmpty()) {
                item { IosSection("GPU") { IosRow("Node GPU tidak ditemukan", "Kernel/vendor ini tidak membuka devfreq GPU") } }
            }

            // ---- Suhu & baterai ----
            item {
                IosSection("Suhu & baterai") {
                    val th = s.thermal.sortedByDescending { it.second }.take(8)
                    if (th.isEmpty()) IosRow("Sensor suhu tidak terbaca")
                    th.forEachIndexed { i, t ->
                        if (i > 0) IosDivider()
                        IosRow(t.first.ifBlank { "zone" }, value = "%.1f °C".format(t.second),
                            dot = if (t.second >= 70) IosRed else if (t.second >= 55) IosOrange else IosGreen)
                    }
                    IosDivider()
                    val b = s.battery
                    IosRow("Baterai", value = listOfNotNull(
                        b["capacity"]?.takeIf { it.isNotBlank() }?.let { "$it%" }, b["status"]?.takeIf { it.isNotBlank() },
                        b["temp"]?.toDoubleOrNull()?.let { "%.1f °C".format(it / 10.0) }
                    ).joinToString(" · ").ifBlank { "-" })
                }
            }

            // ---- Memori, I/O, jaringan ----
            item {
                IosSection("Memori, I/O & jaringan") {
                    val total = s.mem["total"] ?: 0L
                    val avail = s.mem["avail"] ?: 0L
                    IosRow("RAM terpakai", value = if (total > 0) "${(total - avail) / 1024} / ${total / 1024} MB" else "-")
                    IosDivider()
                    IosRow("Swap", value = "${((s.mem["swaptotal"] ?: 0L) - (s.mem["swapfree"] ?: 0L)) / 1024} / ${(s.mem["swaptotal"] ?: 0L) / 1024} MB")
                    IosDivider()
                    IosRow("Swappiness", value = s.swappiness?.toString() ?: "-", onClick = {
                        dlg = DialogSpec("Swappiness", listOf(0, 10, 20, 30, 40, 60, 80, 100).map { it.toString() to it.toString() }, s.swappiness?.toString()) {
                            km.set("swappiness", it)
                        }
                    })
                    s.io.entries.forEach { e ->
                        IosDivider()
                        val toks = e.value.split(' ').filter { it.isNotBlank() }
                        val cur = toks.firstOrNull { it.startsWith("[") }?.trim('[', ']')
                        IosRow("I/O scheduler ${e.key}", value = cur ?: "-", onClick = {
                            dlg = DialogSpec("Scheduler ${e.key}", toks.map { it.trim('[', ']') }.map { it to it }, cur) { km.set("io", e.key, it) }
                        })
                    }
                    if (s.tcpAvail.isNotEmpty()) {
                        IosDivider()
                        IosRow("TCP congestion", value = s.tcpCur, onClick = {
                            dlg = DialogSpec("TCP congestion", s.tcpAvail.map { it to it }, s.tcpCur) { km.set("tcp", it) }
                        })
                    }
                }
            }

            item {
                IosSection("Kontrol", "Kembalikan ke nilai awal bila ada yang terasa salah. Reboot juga memulihkan semuanya.") {
                    IosAction("Kembalikan semua ke nilai awal (${s.origCount} diubah)", enabled = s.origCount > 0) { km.reset() }
                    if (kmsg.isNotBlank()) { IosDivider(); MonoBlock(kmsg) }
                }
            }
        } else {
            item { IosSection("Kernel Manager") { IosRow("Membaca kernel...", "Pastikan izin root diberikan") } }
        }

        // ---- Info GPU Android ----
        item {
            IosSection("Info GPU (Android)") {
                val r = report
                IosRow("Renderer", value = r?.gl?.renderer ?: "-")
                IosDivider()
                IosRow("Vendor", value = r?.gl?.vendor ?: "-")
                IosDivider()
                IosRow("Versi OpenGL ES", value = r?.gl?.version ?: "-")
                IosDivider()
                IosRow("EGL", value = r?.gl?.let { "${it.eglVendor} ${it.eglVersion}" } ?: "-")
                IosDivider()
                IosAction("Segarkan info GPU") { dash.refresh() }
                IosDivider()
                IosAction("Salin laporan sistem", enabled = r != null) { r?.let { clipboard.setText(AnnotatedString(it.toText())) } }
            }
        }

        // ---- Tampilan ----
        item {
            IosSection("Tampilan", "Warna, font, dan bentuk tampilan aplikasi. Tersimpan otomatis.") {
                IosRow("Tema", value = listOf("Otomatis", "Terang", "Gelap")[prefs.mode], onClick = {
                    dlg = DialogSpec("Tema", listOf("0" to "Otomatis", "1" to "Terang", "2" to "Gelap"), prefs.mode.toString()) {
                        onPrefs(prefs.copy(mode = it.toInt()))
                    }
                })
                IosDivider()
                IosRow("Warna aksen", value = AccentPresets.firstOrNull { it.second == prefs.accent }?.first ?: "Kustom", onClick = {
                    dlg = DialogSpec("Warna aksen", AccentPresets.map { it.second.toString() to it.first }, prefs.accent.toString()) {
                        onPrefs(prefs.copy(accent = it.toLong()))
                    }
                })
                IosDivider()
                IosRow("Warna teks", value = TextColorPresets.firstOrNull { it.second == prefs.textColor }?.first ?: "Kustom", onClick = {
                    dlg = DialogSpec("Warna teks", TextColorPresets.map { it.second.toString() to it.first }, prefs.textColor.toString()) {
                        onPrefs(prefs.copy(textColor = it.toLong()))
                    }
                })
                IosDivider()
                IosRow("Font", value = FontNames[prefs.font], onClick = {
                    dlg = DialogSpec("Font", FontNames.mapIndexed { i, n -> i.toString() to n }, prefs.font.toString()) {
                        onPrefs(prefs.copy(font = it.toInt()))
                    }
                })
                IosDivider()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Row { Text("Ukuran font", Modifier.weight(1f)); Text("${(prefs.fontScale * 100).toInt()}%", color = IosGray) }
                    Slider(value = prefs.fontScale, onValueChange = { onPrefs(prefs.copy(fontScale = it)) }, valueRange = 0.8f..1.4f)
                }
                IosDivider()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Row { Text("Kelengkungan sudut", Modifier.weight(1f)); Text("${prefs.radius} dp", color = IosGray) }
                    Slider(value = prefs.radius.toFloat(), onValueChange = { onPrefs(prefs.copy(radius = it.toInt())) }, valueRange = 4f..28f)
                }
                IosDivider()
                IosSwitchRow("Mode ringkas", "Baris lebih rapat", checked = prefs.compact) { onPrefs(prefs.copy(compact = it)) }
                IosDivider()
                IosAction("Kembalikan tampilan bawaan", destructive = true) { onPrefs(UiPrefs()) }
            }
        }

        // ---- Tentang ----
        item {
            IosSection("Info & pengembang") {
                IosRow("Aplikasi", value = "Vortex GPU Manager")
                IosDivider()
                IosRow("Versi", value = version)
                IosDivider()
                IosRow("Pengembang", value = "Novaa")
                IosDivider()
                IosRow("Package", value = ctx.packageName)
            }
        }
        item {
            IosSection("Kegunaan aplikasi") {
                MonoBlock(
                    "Vortex GPU Manager adalah aplikasi root untuk:\n" +
                        "1. Driver Custom: unggah driver GPU (mis. PanVK) lalu pasang per game/aplikasi. " +
                        "Driver hanya terlihat oleh game itu (overlayfs/bind per proses), /vendor tidak diubah.\n" +
                        "2. Paksa Vulkan: game OpenGL ES dijalankan lewat Vulkan dari driver pilihan (butuh ANGLE di sistem).\n" +
                        "3. Diagnosis real-time: membuktikan game memakai driver kustom atau bawaan.\n" +
                        "4. Kernel Manager: pantau & atur CPU/GPU/memori/I-O/jaringan di semua chipset " +
                        "(Snapdragon, Exynos, MediaTek, Unisoc, dll) selama kernel membuka kontrolnya.\n" +
                        "5. Testing: checklist, uji mount, analisis driver, verifikasi backup stok.",
                    size = 12.sp
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    dlg?.let { ChoiceDialog(it) { dlg = null } }
}
