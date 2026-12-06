# Vortex GPU Driver (v0.3: dasbor, analisis driver, driver per game)

Fase 1 hanya membaca: deteksi root, GPU, driver, devfreq. Belum ada penulisan ke sistem.

## Build lewat GitHub
1. Buat repo baru di GitHub, unggah SEMUA isi folder ini (termasuk `.github/`).
2. Tab Actions -> "Build APK" -> Run workflow (atau otomatis saat push ke `main`).
3. Setelah hijau, unduh artifact `GpuDriverManager-debug` -> ekstrak -> pasang APK.
4. Buka app, beri izin root, tekan "Salin laporan", tempel hasilnya ke chat.

## Tab "Per game" (v0.3)
- Package: `com.gpudm` (app lama `com.gpudm.manager` tidak tertimpa; copot manual bila perlu).
- Driver kustom di-bind-mount ke namespace mount proses game saja lewat watcher root.
  `/vendor` di disk tidak diubah; bind hilang saat game ditutup/reboot.
- Gunakan tombol **Luncurkan** di profil agar proses baru ditangkap watcher sebelum memuat GPU.
- Log watcher memuat: BIND, AKTIF / TIDAK AKTIF (verifikasi inode di /proc/PID/maps), TERLAMBAT, AUTO-ROLLBACK.
- Mode aman: matikan watcher dan cegah start saat boot. Manual dari terminal root: `touch /data/adb/vortex/safe_mode`.
