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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
    val safeMode by vm.safeMode.collectAsState()
    val busy by vm.busy.collectAsState()
    val dirty by vm.dirty.collectAsState()
    val method by vm.method.collectAsState()
    val verdicts by vm.verdicts.collectAsState()
    val clipboard = LocalClipboardManager.current

    var showPicker by remember { mutableStateOf(false) }
    var confirmApply by remember { mutableStateOf(false) }
    var confirmRevert by remember { mutableStateOf(false) }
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
                "Driver kustom dipasang ke proses game saja (bind-mount per namespace). " +
                    "Partisi /vendor tidak diubah.",
                style = MaterialTheme.typography.bodySmall
            )
        }

        // ---- Layanan ----
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("Layanan root", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(service.ifBlank { "..." }, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    if (dirty) {
                        Spacer(Modifier.height(6.dp))
                        Text("Ada perubahan profil yang belum diterapkan.", style = MaterialTheme.typography.bodySmall)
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
                        "Overlay per proses: tanpa soft reboot. Bila gagal, otomatis mencoba metode satunya.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        Text(status, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    }
                }
            }
        }

        // ---- Pustaka driver ----
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Pustaka driver", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { importLauncher.launch(arrayOf("*/*")) }, enabled = !busy) { Text("Impor driver") }
                OutlinedButton(onClick = { vm.createTestDriver() }, enabled = !busy) { Text("Driver uji") }
            }
            Text(
                "Driver uji = salinan driver stok (isi sama, file berbeda). Aman untuk membuktikan game benar-benar membaca jalur kustom.",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                "Hanya blob EGL/GLES + Vulkan HAL yang lolos pemeriksaan statis yang disimpan.",
                style = MaterialTheme.typography.bodySmall
            )
        }
        items(drivers, key = { it.id }) { d ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(d.name, style = MaterialTheme.typography.titleSmall)
                    Text(d.summary, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    if (d.hasWarn) Text("BERISIKO: ada pemeriksaan berstatus WARN", fontSize = 11.sp)
                    TextButton(onClick = { vm.deleteDriver(d.id) }, enabled = !busy) { Text("Hapus") }
                }
            }
        }

        // ---- Profil game ----
        item {
            Spacer(Modifier.height(4.dp))
            Text("Profil game", style = MaterialTheme.typography.titleMedium)
            Button(onClick = { vm.loadApps(); showPicker = true }) { Text("Tambah game/aplikasi") }
        }
        items(profiles, key = { it.pkg }) { p ->
            ProfileCard(
                p = p,
                drivers = drivers,
                autoDisabled = p.pkg in autoDisabled,
                verdict = verdicts[p.pkg],
                busy = busy,
                onDriver = { id ->
                    val d = drivers.firstOrNull { it.id == id }
                    if (d != null && d.hasWarn) warnPending = p.pkg to d.id else vm.setDriver(p.pkg, id)
                },
                onEnabled = { vm.setEnabled(p.pkg, it) },
                onLaunch = { vm.launch(p.pkg) },
                onVerify = { vm.verify(p.pkg) },
                onRemove = { vm.removeProfile(p.pkg) }
            )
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

    if (confirmApply) {
        AlertDialog(
            onDismissRequest = { confirmApply = false },
            title = { Text("Terapkan profil?") },
            text = {
                Text(
                    "Akan dibuat: backup driver asli, salinan driver di /data/adb/vortex, modul root " +
                        "(tanpa overlay) dan watcher yang jalan saat boot. Partisi /vendor tidak diubah. " +
                        "Profil yang crash 3x beruntun dinonaktifkan otomatis. Mode aman bisa mematikan semuanya."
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
                    "Watcher dihentikan, profil dan salinan driver dihapus, modul dinonaktifkan. " +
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
    drivers: List<DriverPkg>,
    autoDisabled: Boolean,
    verdict: String?,
    busy: Boolean,
    onDriver: (String?) -> Unit,
    onEnabled: (Boolean) -> Unit,
    onLaunch: () -> Unit,
    onVerify: () -> Unit,
    onRemove: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    val current = drivers.firstOrNull { it.id == p.driverId }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(p.label, style = MaterialTheme.typography.titleSmall)
            Text(p.pkg, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            if (verdict != null) {
                val label = when (verdict) {
                    "KUSTOM" -> "HASIL: game MEMAKAI DRIVER KUSTOM"
                    "BAWAAN" -> "HASIL: game memakai driver BAWAAN"
                    "BELUM_DIMUAT" -> "HASIL: game belum memuat GPU (tunggu sampai masuk game, lalu cek lagi)"
                    "TIDAK_JALAN" -> "HASIL: game belum berjalan"
                    "TIDAK_DIKENAL" -> "HASIL: driver yang dimuat tidak dikenali (lihat detail)"
                    else -> "HASIL: $verdict"
                }
                Text(label, style = MaterialTheme.typography.titleSmall)
            }
            if (autoDisabled) Text("Dinonaktifkan otomatis (crash beruntun). Terapkan ulang untuk mencoba lagi.", fontSize = 11.sp)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.foundation.layout.Box {
                    OutlinedButton(onClick = { menu = true }) { Text(current?.name ?: "Stok (bawaan)") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Stok (bawaan)") }, onClick = { menu = false; onDriver(null) })
                        drivers.forEach { d ->
                            DropdownMenuItem(
                                text = { Text(d.name + if (d.hasWarn) " (berisiko)" else "") },
                                onClick = { menu = false; onDriver(d.id) }
                            )
                        }
                    }
                }
                Switch(checked = p.enabled, onCheckedChange = onEnabled)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onLaunch, enabled = !busy) { Text("Luncurkan") }
                TextButton(onClick = onVerify) { Text("Cek driver") }
                TextButton(onClick = onRemove, enabled = !busy) { Text("Hapus") }
            }
        }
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
