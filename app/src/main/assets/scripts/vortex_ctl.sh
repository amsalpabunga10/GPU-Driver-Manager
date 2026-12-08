#!/system/bin/sh
# Vortex GPU Driver - kontrol: status | stop | revert | safe_on | safe_off | diag | verify <paket>
BASE="${VORTEX_BASE:-/data/adb/vortex}"
MOD="${VORTEX_MOD:-/data/adb/modules/vortex_gpu_driver}"

watcher_pid() {
  p=$(cat "$BASE/watcher.pid" 2>/dev/null)
  [ -n "$p" ] || return 1
  [ -d "/proc/$p" ] || return 1
  tr '\0' ' ' < "/proc/$p/cmdline" 2>/dev/null | grep -q watcher.sh || return 1
  echo "$p"
}

stop_watcher() {
  mkdir -p "$BASE"
  touch "$BASE/stop"
  wp=$(watcher_pid) && kill "$wp" 2>/dev/null
}

find_ns() {
  NS=""
  if command -v nsenter >/dev/null 2>&1; then NS="nsenter"; return 0; fi
  for b in /data/adb/ksu/bin/busybox /data/adb/magisk/busybox /data/adb/ap/bin/busybox; do
    if [ -x "$b" ] && "$b" --list 2>/dev/null | grep -qx nsenter; then NS="$b nsenter"; return 0; fi
  done
  return 1
}

d_ok() { echo "[OK] $*"; }
d_no() { echo "[GAGAL] $*"; }
d_in() { echo "[INFO] $*"; }

do_diag() {
  echo "### diag"
  d_in "uid=$(id -u) selinux=$(getenforce 2>/dev/null) domain=$(cat /proc/self/attr/current 2>/dev/null)"
  d_in "kernel=$(uname -r) android=$(getprop ro.build.version.release) sdk=$(getprop ro.build.version.sdk)"
  d_in "ro.hardware.egl=$(getprop ro.hardware.egl) ro.hardware.vulkan=$(getprop ro.hardware.vulkan)"
  if grep -qw overlay /proc/filesystems; then d_ok "kernel mendukung overlayfs"; else d_no "overlayfs tidak ada di /proc/filesystems"; fi
  for t in mount umount logcat pidof chcon sha256sum stat; do
    if tp=$(command -v $t); then d_ok "$t: $tp"; else d_no "$t tidak ditemukan"; fi
  done
  if find_ns; then d_ok "nsenter: $NS"; else d_no "nsenter tidak ditemukan (butuh toybox nsenter atau busybox)"; return 0; fi

  [ -n "$DIAG_PID" ] || { d_no "DIAG_PID kosong"; return 0; }
  mine=$(readlink "/proc/$DIAG_PID/ns/mnt" 2>/dev/null)
  if [ -z "$mine" ] || [ "$mine" = "$(readlink /proc/1/ns/mnt)" ]; then
    d_no "proses uji tidak punya namespace privat; uji mount dibatalkan demi keamanan"; return 0
  fi
  for z in $(pidof zygote64 zygote 2>/dev/null); do
    if [ "$mine" = "$(readlink "/proc/$z/ns/mnt")" ]; then d_no "namespace proses uji = zygote; dibatalkan"; return 0; fi
  done
  d_ok "proses uji (pid $DIAG_PID) punya namespace mount privat"

  T="$BASE/diag"; rm -rf "$T"; mkdir -p "$T/low" "$T/top"
  echo stock > "$T/low/f"; echo custom > "$T/top/f"

  # --- overlay per proses (jalur produksi: nsenter ke proses app) ---
  out=$($NS -t "$DIAG_PID" -m -- mount -t overlay overlay -o "lowerdir=$T/top:$T/low" "$T/low" 2>&1)
  seen=$(cat "/proc/$DIAG_PID/root$T/low/f" 2>/dev/null)
  if [ "$seen" = "custom" ]; then d_ok "OVERLAY per proses berfungsi (proses melihat file kustom)"; else d_no "OVERLAY per proses gagal: $out (terlihat: '$seen')"; fi
  $NS -t "$DIAG_PID" -m -- umount -l "$T/low" 2>/dev/null

  # --- bind per proses ---
  out=$($NS -t "$DIAG_PID" -m -- mount -o bind "$T/top/f" "$T/low/f" 2>&1)
  seen=$(cat "/proc/$DIAG_PID/root$T/low/f" 2>/dev/null)
  if [ "$seen" = "custom" ]; then d_ok "BIND per proses berfungsi"; else d_no "BIND per proses gagal: $out (terlihat: '$seen')"; fi
  $NS -t "$DIAG_PID" -m -- umount -l "$T/low/f" 2>/dev/null

  # --- isolasi: namespace global tidak boleh ikut berubah ---
  if [ "$(cat "$T/low/f")" = "stock" ]; then d_ok "namespace global tidak ikut berubah (terisolasi)"; else d_no "BOCOR: namespace global ikut berubah!"; umount -l "$T/low/f" 2>/dev/null; umount -l "$T/low" 2>/dev/null; fi

  # --- label SELinux ---
  EGL=$(getprop ro.hardware.egl)
  ref="/vendor/lib64/egl/libGLES_$EGL.so"
  if [ -f "$ref" ]; then
    lab=$(stat -c %C "$ref" 2>/dev/null)
    if chcon "$lab" "$T/top/f" 2>/dev/null && [ "$(stat -c %C "$T/top/f" 2>/dev/null)" = "$lab" ]; then d_ok "chcon berhasil ($lab)"; else d_no "chcon gagal/tidak menempel (label stok: '$lab'); game bisa ditolak SELinux"; fi
  else
    d_no "driver stok tidak ditemukan: $ref"
  fi

  # --- notifikasi ---
  if cmd notification post -t "Vortex GPU Driver" vortex_diag "Tes notifikasi diagnosa" >/dev/null 2>&1; then d_ok "cmd notification post terkirim"; else d_in "cmd notification post gagal (notifikasi dalam game tidak akan muncul)"; fi
  rm -rf "$T"
}

angle_restore() {
  [ -f "$BASE/angle_orig_pkgs" ] || return 0
  op=$(cat "$BASE/angle_orig_pkgs" 2>/dev/null); ov=$(cat "$BASE/angle_orig_vals" 2>/dev/null)
  if [ -z "$op" ] || [ "$op" = "null" ]; then
    settings delete global angle_gl_driver_selection_pkgs >/dev/null 2>&1
    settings delete global angle_gl_driver_selection_values >/dev/null 2>&1
  else
    settings put global angle_gl_driver_selection_pkgs "$op" >/dev/null 2>&1
    settings put global angle_gl_driver_selection_values "$ov" >/dev/null 2>&1
  fi
  rm -f "$BASE/angle_orig_pkgs" "$BASE/angle_orig_vals"
  echo "pengaturan ANGLE dikembalikan"
}

detect_angle() {
  for f in /system/lib64/libEGL_angle.so /system/lib64/libGLESv2_angle.so /vendor/lib64/egl/libEGL_angle.so \
           /system/lib64/angle/libEGL_angle.so /apex/com.android.angle/lib64/libEGL_angle.so; do
    [ -e "$f" ] && { echo "$f"; return 0; }
  done
  pm list packages 2>/dev/null | grep -i angle | head -n 1 | sed 's/^package://'
}

do_verify_backup() {
  echo "### backup"
  found=0
  for pf in "$BASE"/backup/*.path; do
    [ -f "$pf" ] || continue
    found=1
    orig=$(cat "$pf"); b=${pf%.path}
    bs=$(sha256sum "$b" 2>/dev/null | cut -d' ' -f1)
    rec=$(cat "$b.sha256" 2>/dev/null)
    cs=$(sha256sum "$orig" 2>/dev/null | cut -d' ' -f1)
    if [ -z "$bs" ] || [ "$bs" != "$rec" ]; then echo "[GAGAL] salinan backup rusak: $b"
    elif [ "$cs" = "$bs" ]; then echo "[OK] $orig identik dengan backup"
    else echo "[BEDA] $orig berbeda dari backup (OTA/ubah sistem?); backup tetap utuh"; fi
  done
  [ "$found" = "1" ] || echo "[INFO] belum ada backup; tekan Terapkan sekali untuk membuatnya"
}

rank() {
  case "$1" in
    BELUM_DIMUAT) echo 0;; VULKAN_BELUM_INIT) echo 1;; GLES_SAJA) echo 2;;
    BAWAAN) echo 3;; MOUNT_GAGAL) echo 4;; TIDAK_DIKENAL) echo 4;; KUSTOM) echo 5;; *) echo 0;;
  esac
}
setv() { if [ "$(rank "$1")" -gt "$(rank "$verdict")" ]; then verdict=$1; fi; }

do_verify() {
  pkg=$1
  case "$pkg" in ""|*[!A-Za-z0-9._]*) echo "VERDICT=ERR"; echo "nama paket tidak valid"; return 1;; esac
  if [ ! -s "$BASE/profiles.conf" ] || ! grep -qF "$pkg|" "$BASE/profiles.conf"; then
    echo "VERDICT=BELUM_DITERAPKAN"
    echo "Belum ada profil aktif untuk $pkg. Pilih driver di profil game lalu tekan Terapkan."
    return 0
  fi
  pids=$(pidof "$pkg" 2>/dev/null)
  if [ -z "$pids" ]; then echo "VERDICT=TIDAK_JALAN"; echo "Game belum berjalan. Buka lewat tombol Luncurkan."; return 0; fi
  verdict=BELUM_DIMUAT
  mkdir -p "$BASE/state"
  tmp="$BASE/state/verify.maps"
  for pid in $pids; do
    echo "pid=$pid mnt-ns=$(readlink /proc/$pid/ns/mnt) (init=$(readlink /proc/1/ns/mnt))"
    echo "mount di folder driver (dari sudut pandang proses):"
    grep -E " /vendor/lib(64)?/(egl|hw) " "/proc/$pid/mountinfo" 2>/dev/null | cut -c1-200
    cp "/proc/$pid/maps" "$tmp" 2>/dev/null || { echo "maps tidak terbaca"; continue; }
    while IFS='|' read -r p b s t e k <&5; do
      [ "$p" = "$pkg" ] || continue
      tb=${t##*/}
      tdir=${t%/*}
      if ! grep -qE " ($tdir|$t) " "/proc/$pid/mountinfo" 2>/dev/null; then
        echo "[$b-bit] TIDAK ADA mount driver kustom di namespace proses ini (mount gagal atau watcher belum menangkap proses); lihat log watcher"
        setv MOUNT_GAGAL
        continue
      fi
      cino=$(stat -c %i "$s" 2>/dev/null)
      if [ "$k" = "vulkan" ]; then sino=$(stat -L -c %i "$t" 2>/dev/null); else sino=$(stat -c %i "$t" 2>/dev/null); fi
      line=$(grep -m1 "$tb" "$tmp" 2>/dev/null)
      if [ -n "$line" ]; then
        set -- $line
        dev=$4; ino=$5
        if [ -n "$cino" ] && [ "$ino" = "$cino" ] && [ "$cino" != "$sino" ]; then
          echo "[$b-bit] $tb inode $ino dev $dev -> DRIVER KUSTOM"; setv KUSTOM
        elif [ "$ino" = "$sino" ]; then
          echo "[$b-bit] $tb inode $ino dev $dev -> driver bawaan"; setv BAWAAN
        else
          echo "[$b-bit] $tb inode $ino dev $dev -> tidak dikenali (kustom=$cino stok=$sino)"; setv TIDAK_DIKENAL
        fi
      elif [ "$k" = "vulkan" ]; then
        if grep -q "/libvulkan.so" "$tmp"; then
          echo "[$b-bit] loader Vulkan sudah dimuat, tetapi HAL kustom ($tb) belum dimuat"; setv VULKAN_BELUM_INIT
        elif grep -q "libGLES_" "$tmp"; then
          echo "[$b-bit] game memakai OpenGL ES (Vulkan tidak dipakai); driver Vulkan kustom tidak terpakai"; setv GLES_SAJA
        else
          echo "[$b-bit] belum ada library GPU yang dimuat"
        fi
      else
        echo "[$b-bit] $tb belum dimuat proses ini"
      fi
    done 5< "$BASE/profiles.conf"
    rm -f "$tmp"
  done
  echo "VERDICT=$verdict"
}

case "$1" in
  status)
    echo "### service"
    if wp=$(watcher_pid); then echo "watcher=berjalan (pid $wp)"; else echo "watcher=berhenti"; fi
    if [ -f "$BASE/safe_mode" ]; then echo "mode_aman=aktif"; else echo "mode_aman=nonaktif"; fi
    echo "metode=$(cat "$BASE/method" 2>/dev/null)"
    if [ -f "$MOD/module.prop" ]; then echo "modul=terpasang"; else echo "modul=belum ada"; fi
    [ -f "$MOD/disable" ] && echo "modul_disable=ya"
    echo "### caps"
    if grep -qw overlay /proc/filesystems; then echo "overlayfs=ya"; else echo "overlayfs=tidak"; fi
    if find_ns; then echo "nsenter=$NS"; else echo "nsenter=tidak ada"; fi
    ag=$(detect_angle); if [ -n "$ag" ]; then echo "angle=$ag"; else echo "angle=tidak ada"; fi
    echo "vulkan_hal=$(ls /vendor/lib64/hw 2>/dev/null | grep '^vulkan\.' | head -n 1)"
    echo "### profil_aktif"
    cat "$BASE/profiles.conf" 2>/dev/null
    echo "### dinonaktifkan_otomatis"
    ls "$BASE/disabled" 2>/dev/null
    echo "### log"
    tail -n 40 "$BASE/watcher.log" 2>/dev/null
    ;;
  stop)
    stop_watcher
    echo "watcher dihentikan"
    ;;
  revert)
    stop_watcher
    : > "$BASE/profiles.conf" 2>/dev/null
    [ -d "$MOD" ] && touch "$MOD/disable"
    rm -rf "$BASE/drivers" "$BASE/ovl" 2>/dev/null
    rm -rf "$BASE/state"/* "$BASE/disabled"/* 2>/dev/null
    angle_restore
    echo "dipulihkan: watcher berhenti, profil & salinan driver dihapus, modul dinonaktifkan."
    echo "Backup driver asli tetap ada di $BASE/backup. /vendor tidak pernah diubah."
    echo "Game yang sedang berjalan tetap memakai driver kustom sampai ditutup."
    ;;
  safe_on)
    mkdir -p "$BASE"
    touch "$BASE/safe_mode"
    stop_watcher
    echo "mode aman aktif: watcher berhenti dan tidak jalan saat boot"
    ;;
  safe_off)
    rm -f "$BASE/safe_mode"
    echo "mode aman dimatikan; tekan Terapkan untuk menjalankan ulang"
    ;;
  diag)
    mkdir -p "$BASE"
    do_diag
    ;;
  verify)
    do_verify "$2"
    ;;
  verify_backup)
    do_verify_backup
    ;;
  *)
    echo "perintah tidak dikenal: $1"
    exit 1
    ;;
esac
