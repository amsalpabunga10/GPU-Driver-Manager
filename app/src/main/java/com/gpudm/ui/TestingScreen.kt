package com.gpudm.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun TestingScreen(pg: PerGameViewModel, ana: AnalyzerViewModel) {
    val drivers by pg.drivers.collectAsState()
    val profiles by pg.profiles.collectAsState()
    val activePkgs by pg.activePkgs.collectAsState()
    val diag by pg.diag.collectAsState()
    val caps by pg.caps.collectAsState()
    val service by pg.service.collectAsState()
    val status by pg.status.collectAsState()
    val busy by pg.busy.collectAsState()
    val results by ana.results.collectAsState()
    val aStatus by ana.status.collectAsState()
    val aBusy by ana.busy.collectAsState()
    val clipboard = LocalClipboardManager.current

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) ana.analyzeUri(uri)
    }
    LaunchedEffect(Unit) { pg.refreshStatus() }

    fun ok(b: Boolean) = if (b) IosGreen else IosGray
    val watcherOn = service.contains("watcher=berjalan")
    val rootOk = service.isNotBlank() && !service.startsWith("root tidak")
    val nsOk = caps["nsenter"].let { it != null && it != "tidak ada" }
    val angleOn = caps["angle"].let { it != null && it != "tidak ada" }

    IosScreen {
        item { LargeTitle("Testing & Fitur", "Siapkan, uji, dan buktikan driver kustom bekerja") }

        item {
            IosSection("Checklist siap uji main", "Semua titik hijau = siap. Lalu buka game lewat tombol Luncurkan di halaman Driver Custom.") {
                IosRow("Root aktif", dot = ok(rootOk))
                IosDivider()
                IosRow("nsenter tersedia", dot = ok(nsOk), value = caps["nsenter"] ?: "-")
                IosDivider()
                IosRow("Overlay per proses teruji", dot = ok(diag["overlay"] == true),
                    value = if (diag["overlay"] == true) "OK" else "jalankan Diagnosa root")
                IosDivider()
                IosRow("Isolasi namespace teruji", dot = ok(diag["isolasi"] == true))
                IosDivider()
                IosRow("Label SELinux (chcon) teruji", dot = ok(diag["chcon"] == true))
                IosDivider()
                IosRow("Driver sudah diunggah", dot = ok(drivers.isNotEmpty()), value = "${drivers.size}")
                IosDivider()
                IosRow("Game sudah memilih driver", dot = ok(profiles.any { it.driverId != null && it.enabled }))
                IosDivider()
                IosRow("Sudah diterapkan", dot = ok(activePkgs.isNotEmpty()), value = "${activePkgs.size} game")
                IosDivider()
                IosRow("Watcher berjalan", dot = ok(watcherOn))
                IosDivider()
                IosRow("ANGLE (Paksa Vulkan) tersedia", dot = ok(angleOn), value = if (angleOn) "ya" else "tidak ada")
            }
        }

        item {
            IosSection("Uji sistem") {
                IosAction("Diagnosa root (uji mount per proses)", enabled = !busy) { pg.diagnose() }
                IosDivider()
                IosAction("Buat driver uji (salinan stok)", enabled = !busy) { pg.createTestDriver() }
                IosDivider()
                IosAction("Verifikasi backup driver stok", enabled = !busy) { pg.verifyBackup() }
                if (status.isNotBlank()) {
                    IosDivider()
                    MonoBlock(status, 10.sp)
                    IosAction("Salin hasil") { clipboard.setText(AnnotatedString(status)) }
                }
            }
        }

        item {
            IosSection("Analisis driver", "Memeriksa ELF, ABI, dependensi, simbol, dan versi. Hanya analisis, tidak memasang apa pun.") {
                IosAction("Pilih file .so / .zip...", enabled = !aBusy) { picker.launch(arrayOf("*/*")) }
                IosDivider()
                IosAction("Analisis driver sistem (referensi)", enabled = !aBusy) { ana.analyzeSystemReference() }
                if (aStatus.isNotBlank()) { IosDivider(); IosRow(aStatus) }
            }
        }
        for (a in results) {
            item { IosSection { MonoBlock(a.toText(), 10.sp) } }
        }
        if (results.isNotEmpty()) {
            item { IosSection { IosAction("Salin semua hasil analisis") { clipboard.setText(AnnotatedString(ana.reportText())) } } }
        }

        item {
            IosSection("Panduan uji (mis. Roblox)") {
                MonoBlock(
                    "1. Halaman Driver Custom: unggah driver (PanVK) dan/atau buat Driver uji.\n" +
                        "2. Tambah game (Roblox), pilih driver. Nyalakan Paksa Vulkan bila game memakai OpenGL ES.\n" +
                        "3. Tekan Terapkan.\n" +
                        "4. Tekan Luncurkan, lalu masuk ke game.\n" +
                        "5. Notifikasi 'Driver KUSTOM aktif' muncul saat game memuat GPU. Atau buka Pantau langsung.\n" +
                        "6. Bila hasilnya bawaan/mount gagal: Salin laporan lengkap di bawah dan kirim.",
                    size = 12.sp
                )
            }
        }

        item {
            IosSection("Laporan") {
                IosAction("Salin laporan lengkap") { clipboard.setText(AnnotatedString(pg.fullReport())) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
