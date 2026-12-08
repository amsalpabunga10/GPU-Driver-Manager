package com.gpudm.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

fun verdictInfo(v: String?): Pair<String, Color> = when (v) {
    "KUSTOM" -> "Memakai driver KUSTOM" to IosGreen
    "BAWAAN" -> "Memakai driver bawaan" to IosOrange
    "MOUNT_GAGAL" -> "Mount tidak terpasang (lihat log)" to IosRed
    "BELUM_DIMUAT" -> "GPU belum dimuat game" to IosGray
    "VULKAN_BELUM_INIT" -> "Vulkan belum diinisialisasi" to IosGray
    "GLES_SAJA" -> "Game memakai OpenGL ES" to IosOrange
    "TIDAK_JALAN" -> "Game belum berjalan" to IosGray
    "BELUM_DITERAPKAN" -> "Belum diterapkan" to IosGray
    "TIDAK_DIKENAL" -> "Driver tidak dikenali" to IosRed
    null -> "Belum dicek" to IosGray
    else -> (v ?: "?") to IosGray
}

@Composable
fun DriversScreen(pg: PerGameViewModel) {
    val drivers by pg.drivers.collectAsState()
    val profiles by pg.profiles.collectAsState()
    val apps by pg.apps.collectAsState()
    val status by pg.status.collectAsState()
    val service by pg.service.collectAsState()
    val log by pg.log.collectAsState()
    val autoDisabled by pg.autoDisabled.collectAsState()
    val activePkgs by pg.activePkgs.collectAsState()
    val safeMode by pg.safeMode.collectAsState()
    val busy by pg.busy.collectAsState()
    val dirty by pg.dirty.collectAsState()
    val method by pg.method.collectAsState()
    val boot by pg.bootModule.collectAsState()
    val verdicts by pg.verdicts.collectAsState()
    val verifyText by pg.verifyText.collectAsState()
    val livePkg by pg.livePkg.collectAsState()
    val caps by pg.caps.collectAsState()
    val clipboard = LocalClipboardManager.current

    var dlg by remember { mutableStateOf<DialogSpec?>(null) }
    var showPicker by remember { mutableStateOf(false) }
    var confirmApply by remember { mutableStateOf(false) }
    var confirmRevert by remember { mutableStateOf(false) }
    var warnPending by remember { mutableStateOf<Pair<String, String>?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pg.importDriver(uri)
    }
    LaunchedEffect(Unit) { pg.refreshStatus() }
    DisposableEffect(Unit) { onDispose { pg.setLive(null) } }

    val angleOn = caps["angle"].let { it != null && it != "tidak ada" }

    IosScreen {
        item { LargeTitle("Driver Custom", "Driver diunggah, pengaturan per aplikasi, diagnosis real-time") }

        // ---- 1. Driver diunggah ----
        item {
            IosSection(
                "Driver yang diunggah",
                "Bisa .zip (mis. PanVK) atau .so. Hanya Vulkan HAL (HMI) yang bisa dipasang lewat jalur sistem."
            ) {
                if (drivers.isEmpty()) IosRow("Belum ada driver", "Unggah dulu untuk bisa dipilih per aplikasi")
                drivers.forEachIndexed { i, d ->
                    if (i > 0) IosDivider()
                    val users = profiles.filter { it.driverId == d.id }.joinToString { it.label }
                    IosRow(
                        d.name,
                        subtitle = d.kindLabel + "\n" + d.summary +
                            (if (d.desc.isNotBlank()) "\n" + d.desc else "") +
                            (if (d.hasWarn) "\nBERISIKO: buktikan lewat uji main" else "") +
                            "\nDipakai: " + users.ifBlank { "belum ada game" },
                        trailing = { TextButton(onClick = { pg.deleteDriver(d.id) }, enabled = !busy) { Text("Hapus", color = IosRed) } }
                    )
                }
                IosDivider()
                IosAction("Unggah driver...", enabled = !busy) { importLauncher.launch(arrayOf("*/*")) }
            }
        }

        // ---- 2. Per aplikasi ----
        item {
            IosSection(
                "Pengaturan per aplikasi",
                "Pilih driver untuk tiap game lalu tekan Terapkan. Aplikasi yang tidak diatur tetap memakai driver bawaan."
            ) {
                IosAction("Tambah game/aplikasi...") { pg.loadApps(); showPicker = true }
            }
        }
        items(profiles, key = { it.pkg }) { p ->
            val d = drivers.firstOrNull { it.id == p.driverId }
            val applied = p.pkg in activePkgs
            val (vLabel, vColor) = verdictInfo(verdicts[p.pkg])
            IosSection(
                header = "${p.label}  (${p.pkg})",
                footer = when {
                    autoDisabled.contains(p.pkg) -> "Dinonaktifkan otomatis karena crash beruntun. Terapkan ulang untuk mencoba lagi."
                    d != null && p.enabled && !applied -> "Belum diterapkan: tekan Terapkan di bagian bawah."
                    p.forceVulkan && !angleOn -> "ANGLE tidak ditemukan di sistem ini, jadi Paksa Vulkan kemungkinan tidak berefek."
                    else -> null
                }
            ) {
                IosRow("Driver", value = d?.name ?: "Stok (bawaan)", onClick = {
                    dlg = DialogSpec(
                        "Driver untuk ${p.label}",
                        listOf("" to "Stok (bawaan sistem)") + drivers.map { it.id to (it.name + " | " + it.kindLabel + if (it.hasWarn) " (berisiko)" else "") },
                        p.driverId ?: ""
                    ) { v ->
                        val picked = drivers.firstOrNull { it.id == v }
                        if (v.isEmpty()) pg.setDriver(p.pkg, null)
                        else if (picked != null && picked.hasWarn) warnPending = p.pkg to picked.id
                        else pg.setDriver(p.pkg, v)
                    }
                })
                IosDivider()
                IosSwitchRow(
                    "Paksa Vulkan (ANGLE)",
                    "Jika game memakai OpenGL ES, jalankan lewat Vulkan dari driver yang dipilih",
                    checked = p.forceVulkan
                ) { pg.setForceVulkan(p.pkg, it) }
                IosDivider()
                IosSwitchRow("Aktif", checked = p.enabled) { pg.setEnabled(p.pkg, it) }
                IosDivider()
                IosRow("Status", value = if (applied) "aktif di watcher" else "belum diterapkan", dot = if (applied) IosGreen else IosGray)
                IosDivider()
                IosRow("Hasil diagnosis", value = vLabel, dot = vColor)
                IosDivider()
                IosAction("Luncurkan (hentikan paksa lalu buka)", enabled = !busy) { pg.launch(p.pkg) }
                IosDivider()
                IosAction("Cek driver sekarang") { pg.verify(p.pkg) }
                IosDivider()
                IosAction(
                    if (livePkg == p.pkg) "Hentikan pantau langsung" else "Pantau langsung (real-time)"
                ) { pg.setLive(if (livePkg == p.pkg) null else p.pkg) }
                IosDivider()
                IosAction("Hapus profil", destructive = true, enabled = !busy) { pg.removeProfile(p.pkg) }
            }
        }

        // ---- 3. Terapkan ----
        item {
            IosSection(
                "Terapkan",
                "Backup driver asli dibuat otomatis. /vendor tidak diubah. Tanpa soft reboot. Profil yang crash 3x beruntun dinonaktifkan otomatis."
            ) {
                if (dirty) { IosRow("Ada perubahan belum diterapkan", dot = IosOrange); IosDivider() }
                IosAction("Terapkan", enabled = !busy) { confirmApply = true }
                IosDivider()
                IosAction("Pulihkan ke stok", destructive = true, enabled = !busy) { confirmRevert = true }
                IosDivider()
                IosSwitchRow(
                    "Metode: Overlay FS", "Mati = Bind. Driver Vulkan-saja selalu butuh overlay.",
                    checked = method == "overlay"
                ) { pg.setMethod(if (it) "overlay" else "bind") }
                IosDivider()
                IosSwitchRow(
                    "Jalan otomatis saat boot",
                    if (boot) "Memasang modul kecil di /data/adb/modules" else "Mati: tidak ada yang dipasang di /data/adb/modules",
                    checked = boot
                ) { pg.setBootModule(it) }
                IosDivider()
                IosSwitchRow("Mode aman", "Matikan watcher & cegah start saat boot", checked = safeMode, enabled = !busy) { pg.safeMode(it) }
            }
        }

        // ---- 4. Diagnosis real-time ----
        item {
            IosSection("Diagnosis real-time", "Pilih game lalu aktifkan Pantau langsung di kartunya. Diperbarui tiap ~2 detik.") {
                val lp = livePkg
                if (lp == null) {
                    IosRow("Tidak ada game dipantau", dot = IosGray)
                } else {
                    val (vl, vc) = verdictInfo(verdicts[lp])
                    IosRow(lp, value = vl, dot = vc)
                    IosDivider()
                    MonoBlock(verifyText.ifBlank { "memuat..." }, 10.sp)
                }
                if (status.isNotBlank()) {
                    IosDivider()
                    IosRow("Hasil terakhir")
                    MonoBlock(status, 10.sp)
                    IosAction("Salin hasil terakhir") { clipboard.setText(AnnotatedString(status)) }
                }
            }
        }

        // ---- 5. Log ----
        item {
            IosSection("Log watcher") {
                MonoBlock(log.ifBlank { "..." }, 10.sp)
                IosDivider()
                IosAction("Salin log & status") { clipboard.setText(AnnotatedString(service + "\n\n" + log)) }
                IosDivider()
                IosAction("Segarkan") { pg.refreshStatus() }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    dlg?.let { ChoiceDialog(it) { dlg = null } }
    if (showPicker) AppPickerDialog(apps, onPick = { pg.addProfile(it); showPicker = false }, onDismiss = { showPicker = false })

    if (confirmApply) {
        AlertDialog(
            onDismissRequest = { confirmApply = false },
            title = { Text("Terapkan profil?") },
            text = {
                Text(
                    "Dibuat: backup driver asli, salinan driver di /data/adb/vortex, dan watcher yang me-mount driver " +
                        "hanya ke proses game terpilih. Partisi /vendor tidak diubah."
                )
            },
            confirmButton = { TextButton(onClick = { confirmApply = false; pg.apply() }) { Text("Terapkan") } },
            dismissButton = { TextButton(onClick = { confirmApply = false }) { Text("Batal") } }
        )
    }
    if (confirmRevert) {
        AlertDialog(
            onDismissRequest = { confirmRevert = false },
            title = { Text("Pulihkan ke stok?") },
            text = {
                Text(
                    "Watcher dihentikan, profil dan salinan driver dihapus, modul boot dinonaktifkan, pengaturan ANGLE dikembalikan. " +
                        "Game yang sedang berjalan tetap memakai driver kustom sampai ditutup."
                )
            },
            confirmButton = { TextButton(onClick = { confirmRevert = false; pg.revert() }) { Text("Pulihkan") } },
            dismissButton = { TextButton(onClick = { confirmRevert = false }) { Text("Batal") } }
        )
    }
    warnPending?.let { (pkg, id) ->
        AlertDialog(
            onDismissRequest = { warnPending = null },
            title = { Text("Driver berstatus BERISIKO") },
            text = { Text("Pemeriksaan statis tidak bisa memastikan driver ini cocok dengan kernel. Tetap dipakai untuk game ini?") },
            confirmButton = { TextButton(onClick = { pg.setDriver(pkg, id); warnPending = null }) { Text("Tetap pakai") } },
            dismissButton = { TextButton(onClick = { warnPending = null }) { Text("Batal") } }
        )
    }
}

@Composable
private fun AppPickerDialog(
    apps: List<PerGameViewModel.AppEntry>,
    onPick: (PerGameViewModel.AppEntry) -> Unit,
    onDismiss: () -> Unit
) {
    var q by remember { mutableStateOf("") }
    val filtered = remember(apps, q) {
        apps.filter { q.isBlank() || it.label.contains(q, true) || it.pkg.contains(q, true) }.take(200)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pilih game/aplikasi") },
        text = {
            Column {
                OutlinedTextField(value = q, onValueChange = { q = it }, singleLine = true, label = { Text("Cari") })
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.height(320.dp)) {
                    items(filtered, key = { it.pkg }) { a ->
                        TextButton(onClick = { onPick(a) }, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(a.label)
                                Text(a.pkg, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Tutup") } }
    )
}
