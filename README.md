# Vortex GPU Manager (v0.6) by Novaa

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

## v0.4: uji main game (mis. Roblox)
1. Tab **Per game** -> **Diagnosa root**. Pastikan baris OVERLAY per proses / BIND per proses `[OK]` dan "terisolasi" `[OK]`.
2. **Driver uji** (salinan stok) atau **Impor driver** -> **Tambah game** (Roblox) -> pilih driver -> **Terapkan**.
3. Tekan **Luncurkan** pada profil Roblox. Notifikasi "Driver KUSTOM aktif" muncul saat game memuat GPU.
4. Setelah masuk game, kembali ke Vortex -> **Cek driver**: KUSTOM / BAWAAN berdasarkan inode di /proc/PID/maps.

## v0.5: PanVK dan driver Vulkan-saja
- Zip PanVK (mis. `libvulkan_panfrost.so` + `meta.json`) diterima bila mengekspor `HMI` (HAL Vulkan Android).
- Ditimpa: semua `vulkan.*.so` di `/vendor/lib64/hw` (dan `lib/hw`) pada proses game saja, lewat overlayfs.
  EGL/GLES tetap memakai driver stok.
- Modul boot sekarang opsional (default mati); tanpa itu tidak ada yang dipasang di /data/adb/modules.

## v0.6: Vortex GPU Manager
- Perbaikan utama: `nsenter` menelan opsi `-t` milik `mount`; sekarang memakai `nsenter ... -- mount ...`.
- 3 halaman: Beranda (info, fitur aktif, Kernel Manager, tampilan, tentang), Driver Custom, Testing.
- Kernel Manager generik via sysfs (CPU/GPU/memori/I-O/TCP); perubahan sementara, bisa dikembalikan.
- Paksa Vulkan per game lewat ANGLE (butuh ANGLE terpasang di sistem).
