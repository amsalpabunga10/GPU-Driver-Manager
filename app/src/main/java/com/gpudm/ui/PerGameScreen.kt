package com.gpudm.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpudm.store.DriverPkg
import com.gpudm.store.Profile

@Composable
fun PerGameScreen(vm: PerGameViewModel) {
    val drivers by vm.drivers.collectAsState()
    val profiles by vm.profiles.collectAsState()
    val apps by vm.apps.collectAsState()
    val status by vm.status.collectAsState()
    val service by vm.service.collectAsState()
    val log by vm.log.collectAsState()
    val autoDisabled by vm.autoDisabled.collectAsState()
    val activePkgs by vm.activePkgs.collectAsState()
    val safeMode by vm.safeMode.collectAsState()
    val busy by vm.busy.collectAsState()
    val dirty by vm.dirty.collectAsState()
    val method by vm.method.collectAsState()
    val bootModule by vm.bootModule.collectAsState()
    val verdicts by vm.verdicts.collectAsState()
    val clipboard = LocalClipboardManager.current

    var showPicker by remember { mutableStateOf(false) }
    var confirmApply by remember { mutableStateOf(false) }
    var confirmRevert by remember { mutableStateOf(false) }
    var pickFor by remember { mutableStateOf<String?>(null) }              // pkg yang sedang memilih driver
    var warnPending by remember { mutableStateOf<Pair<String, String>?>(null) } // pkg -> driverId

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importDriver(uri)
    }
    LaunchedEffect(Unit) { vm.refreshStatus() }

    LazyColumn(
        Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Spacer(Modifier.height(8.dp))
            Text("Driver per Game", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Tidak mengubah sistem. Driver kustom hanya terlihat oleh proses game yang kamu pilih, " +
                    "dan hilang saat game ditutup atau HP reboot.",
                style = MaterialTheme.typography.bodySmall
            )
        }

        // ---- 1. Pustaka driver ----
        item {
            Text("1. Driver yang sudah diunggah", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { importLauncher.launch(arrayOf("*/*")) }, enabled = !busy) { Text("Unggah driver") }
                OutlinedButton(onClick = { vm.createTestDriver() }, enabled = !busy) { Text("Driver uji") }
            }
            Text(
                "Bisa .zip (mis. PanVK) atau .so. Driver uji = salinan driver stok, hanya untuk membuktikan jalurnya jalan.",
                style = MaterialTheme.typography.bodySmall
            )
        }
        if (drivers.isEmpty()) {
            item { Text("Belum ada driver diunggah.", style = MaterialTheme.typography.bodyMedium) }
        }
        items(drivers, key = { it.id }) { d ->
            val users = profiles.filter { it.driverId == d.id }.joinToString { it.label }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(d.name, style = MaterialTheme.typography.titleSmall)
                    Text(d.kindLabel, fontSize = 12.sp)
                    Text(d.summary, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    if (d.desc.isNotBlank()) Text(d.desc, fontSize = 11.sp)
                    if (d.hasWarn) Text("BERISIKO: pemeriksaan statis tidak bisa memastikan kecocokan; buktikan lewat uji main.", fontSize = 11.sp)
                    Text("Dipakai: ${users.ifBlank { "belum ada game" }}", fontSize = 11.sp)
                    TextButton(onClick = { vm.deleteDriver(d.id) }, enabled = !busy) { Text("Hapus") }
                }
            }
        }

        // ---- 2. Profil game ----
        item {
            Spacer(Modifier.height(4.dp))
            Text("2. Game & driver yang dipakai", style = MaterialTheme.typography.titleMedium)
            Button(onClick = { vm.loadApps(); showPicker = true }) { Text("Tambah game/aplikasi") }
        }
        items(profiles, key = { it.pkg }) { p ->
            ProfileCard(
                p = p,
                driver = drivers.firstOrNull { it.id == p.driverId },
                applied = p.pkg in activePkgs,
                autoDisabled = p.pkg in autoDisabled,
                verdict = verdicts[p.pkg],
                busy = busy,
                onChoose = { pickFor = p.pkg },
                onEnabled = { vm.setEnabled(p.pkg, it) },
                onLaunch = { vm.launch(p.pkg) },
                onVerify = { vm.verify(p.pkg) },
                onRemove = { vm.removeProfile(p.pkg) }
            )
        }

        // ---- 3. Terapkan & layanan ----
        item {
            Spacer(Modifier.height(4.dp))
            Text("3. Terapkan", style = MaterialTheme.typography.titleMedium)
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(service.ifBlank { "..." }, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    if (dirty) {
                        Spacer(Modifier.height(6.dp))
                        Text("Ada perubahan yang belum diterapkan.", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { confirmApply = true }, enabled = !busy) { Text("Terapkan") }
                        OutlinedButton(onClick = { confirmRevert = true }, enabled = !busy) { Text("Pulihkan") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Metode: " + (if (method == "overlay") "Overlay FS" else "Bind"),
                            modifier = Modifier.padding(top = 12.dp)
                        )
                        Switch(checked = method == "overlay", onCheckedChange = { vm.setMethod(if (it) "overlay" else "bind") })
                    }
                    Text(
                        "Overlay per proses tanpa soft reboot. Driver Vulkan-saja (PanVK) selalu butuh overlay " +
                            "(bind tidak bisa menimpa symlink).",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Jalan otomatis saat boot", modifier = Modifier.padding(top = 12.dp))
                        Switch(checked = bootModule, onCheckedChange = { vm.setBootModule(it) })
                    }
                    Text(
                        if (bootModule) "Akan memasang modul kecil di /data/adb/modules (tanpa overlay sistem)."
                        else "Mati: tidak ada yang dipasang di /data/adb/modules. Setelah reboot, tekan Terapkan lagi.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { vm.diagnose() }, enabled = !busy) { Text("Diagnosa root") }
                        TextButton(onClick = { vm.safeMode(!safeMode) }, enabled = !busy) {
                            Text(if (safeMode) "Matikan mode aman" else "Mode aman")
                        }
                        TextButton(onClick = { vm.refreshStatus() }, enabled = !busy) { Text("Segarkan") }
                    }
                }
            }
        }

        if (status.isNotBlank()) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Hasil terakhir", style = MaterialTheme.typography.titleSmall)
                        Text(status, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                        TextButton(onClick = { clipboard.setText(AnnotatedString(status)) }) { Text("Salin") }
                    }
                }
            }
        }

        // ---- Log ----
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("Log watcher", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(log.ifBlank { "..." }, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                    TextButton(onClick = { clipboard.setText(AnnotatedString(service + "\n\n" + log)) }) { Text("Salin") }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showPicker) AppPickerDialog(apps, onPick = { vm.addProfile(it); showPicker = false }, onDismiss = { showPicker = false })

    pickFor?.let { pkg ->
        val prof = profiles.firstOrNull { it.pkg == pkg }
        DriverPickerDialog(
            title = prof?.label ?: pkg,
            drivers = drivers,
            currentId = prof?.driverId,
            onPick = { id ->
                pickFor = null
                val d = drivers.firstOrNull { it.id == id }
                if (d != null && d.hasWarn) warnPending = pkg to d.id else vm.setDriver(pkg, id)
            },
            onDismiss = { pickFor = null }
        )
    }

    if (confirmApply) {
        AlertDialog(
            onDismissRequest = { confirmApply = false },
            title = { Text("Terapkan profil?") },
            text = {
                Text(
                    "Dibuat: backup driver asli, salinan driver di /data/adb/vortex, dan watcher yang me-mount driver " +
                        "hanya ke proses game terpilih. Partisi /vendor tidak diubah. Profil yang crash 3x beruntun " +
                        "dinonaktifkan otomatis. Mode aman mematikan semuanya."
                )
            },
            confirmButton = { TextButton(onClick = { confirmApply = false; vm.apply() }) { Text("Terapkan") } },
            dismissButton = { TextButton(onClick = { confirmApply = false }) { Text("Batal") } }
        )
    }
    if (confirmRevert) {
        AlertDialog(
            onDismissRequest = { confirmRevert = false },
            title = { Text("Pulihkan ke stok?") },
            text = {
                Text(
                    "Watcher dihentikan, profil dan salinan driver dihapus, modul boot (kalau ada) dinonaktifkan. " +
                        "Game yang sedang berjalan tetap memakai driver kustom sampai ditutup."
                )
            },
            confirmButton = { TextButton(onClick = { confirmRevert = false; vm.revert() }) { Text("Pulihkan") } },
            dismissButton = { TextButton(onClick = { confirmRevert = false }) { Text("Batal") } }
        )
    }
    warnPending?.let { (pkg, id) ->
        AlertDialog(
            onDismissRequest = { warnPending = null },
            title = { Text("Driver berstatus BERISIKO") },
            text = { Text("Pemeriksaan statis tidak bisa memastikan driver ini cocok dengan kernel. Tetap dipakai untuk game ini?") },
            confirmButton = { TextButton(onClick = { vm.setDriver(pkg, id); warnPending = null }) { Text("Tetap pakai") } },
            dismissButton = { TextButton(onClick = { warnPending = null }) { Text("Batal") } }
        )
    }
}

@Composable
private fun ProfileCard(
    p: Profile,
    driver: DriverPkg?,
    applied: Boolean,
    autoDisabled: Boolean,
    verdict: String?,
    busy: Boolean,
    onChoose: () -> Unit,
    onEnabled: (Boolean) -> Unit,
    onLaunch: () -> Unit,
    onVerify: () -> Unit,
    onRemove: () -> Unit
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(p.label, style = MaterialTheme.typography.titleSmall)
            Text(p.pkg, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            Spacer(Modifier.height(4.dp))
            Text("Driver: ${driver?.name ?: "Stok (bawaan)"}", fontSize = 13.sp)
            if (driver != null) Text(driver.kindLabel, fontSize = 11.sp)
            if (driver != null && p.enabled && !applied) {
                Text("Belum diterapkan: tekan Terapkan di bagian 3.", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            if (driver != null && applied) Text("Aktif di watcher.", fontSize = 11.sp)
            if (autoDisabled) Text("Dinonaktifkan otomatis (crash beruntun). Terapkan ulang untuk mencoba lagi.", fontSize = 11.sp)
            if (verdict != null) {
                val label = when (verdict) {
                    "KUSTOM" -> "HASIL: game MEMAKAI DRIVER KUSTOM"
                    "BAWAAN" -> "HASIL: game memakai driver BAWAAN"
                    "BELUM_DIMUAT" -> "HASIL: game belum memuat GPU (tunggu sampai masuk game, lalu cek lagi)"
                    "VULKAN_BELUM_INIT" -> "HASIL: Vulkan belum diinisialisasi game (cek lagi setelah masuk game)"
                    "GLES_SAJA" -> "HASIL: game memakai OpenGL ES, bukan Vulkan (driver Vulkan kustom tidak terpakai)"
                    "TIDAK_JALAN" -> "HASIL: game belum berjalan"
                    "BELUM_DITERAPKAN" -> "HASIL: profil belum diterapkan"
                    "TIDAK_DIKENAL" -> "HASIL: driver yang dimuat tidak dikenali (lihat detail)"
                    else -> "HASIL: $verdict"
                }
                Spacer(Modifier.height(4.dp))
                Text(label, style = MaterialTheme.typography.titleSmall)
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onChoose) { Text("Pilih driver") }
                Switch(checked = p.enabled, onCheckedChange = onEnabled)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onLaunch, enabled = !busy) { Text("Luncurkan") }
                TextButton(onClick = onVerify) { Text("Cek driver") }
                TextButton(onClick = onRemove, enabled = !busy) { Text("Hapus") }
            }
        }
    }
}

@Composable
private fun DriverPickerDialog(
    title: String,
    drivers: List<DriverPkg>,
    currentId: String?,
    onPick: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Driver untuk $title") },
        text = {
            LazyColumn(Modifier.height(340.dp)) {
                item {
                    TextButton(onClick = { onPick(null) }, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth()) {
                            Text((if (currentId == null) "● " else "○ ") + "Stok (bawaan sistem)")
                            Text("Tidak ada perubahan untuk game ini", fontSize = 10.sp)
                        }
                    }
                }
                items(drivers, key = { it.id }) { d ->
                    TextButton(onClick = { onPick(d.id) }, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth()) {
                            Text((if (currentId == d.id) "● " else "○ ") + d.name)
                            Text(d.kindLabel + " | " + d.summary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
                if (drivers.isEmpty()) {
                    item { Text("Belum ada driver. Unggah dulu di bagian 1.", fontSize = 12.sp) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Tutup") } }
    )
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
