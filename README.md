# Vortex GPU Driver (v0.4: overlay per proses + cek driver)

Fase 1 hanya membaca: deteksi root, GPU, driver, devfreq. Belum ada penulisan ke sistem.

## Tab "Per game" (v0.3)
- Package: `com.gpudm` (app lama `com.gpudm.manager` tidak tertimpa; copot manual bila perlu).
- Driver kustom di-bind-mount ke namespace mount proses game saja lewat watcher root.
  `/vendor` di disk tidak diubah; bind hilang saat game ditutup/reboot.
- Gunakan tombol **Luncurkan** di profil agar proses baru ditangkap watcher sebelum memuat GPU.
- Log watcher memuat: BIND, AKTIF / TIDAK AKTIF (verifikasi inode di /proc/PID/maps), TERLAMBAT, AUTO-ROLLBACK.
- Mode aman: matikan watcher dan cegah start saat boot. Manual dari terminal root: `touch /data/adb/vortex/safe_mode`.

## v0.4: uji main game (mis. Roblox)
1. Tab **Per game** -> **Diagnosa root**. Pastikan baris OVERLAY per proses / BIND per proses `[OK]` dan "terisolasi" `[OK]`.
2. **Driver uji** (salinan stok) atau **Impor driver** -> **Tambah game** (Roblox) -> pilih driver -> **Terapkan**.
3. Tekan **Luncurkan** pada profil Roblox. Notifikasi "Driver KUSTOM aktif" muncul saat game memuat GPU.
4. Setelah masuk game, kembali ke Vortex -> **Cek driver**: KUSTOM / BAWAAN berdasarkan inode di /proc/PID/maps.
