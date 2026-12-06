# Vortex GPU Driver (v0.3: dasbor, analisis driver, driver per game)

Fase 1 hanya membaca: deteksi root, GPU, driver, devfreq. Belum ada penulisan ke sistem.

## Tab "Per game" (v0.3)
- Package: `com.gpudm` (app lama `com.gpudm.manager` tidak tertimpa; copot manual bila perlu).
- Driver kustom di-bind-mount ke namespace mount proses game saja lewat watcher root.
  `/vendor` di disk tidak diubah; bind hilang saat game ditutup/reboot.
- Gunakan tombol **Luncurkan** di profil agar proses baru ditangkap watcher sebelum memuat GPU.
- Log watcher memuat: BIND, AKTIF / TIDAK AKTIF (verifikasi inode di /proc/PID/maps), TERLAMBAT, AUTO-ROLLBACK.
- Mode aman: matikan watcher dan cegah start saat boot. Manual dari terminal root: `touch /data/adb/vortex/safe_mode`.
