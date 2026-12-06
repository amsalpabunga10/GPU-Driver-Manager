#!/system/bin/sh
# Vortex GPU Driver - kontrol: status | stop | revert | safe_on | safe_off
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

case "$1" in
  status)
    echo "### service"
    if wp=$(watcher_pid); then echo "watcher=berjalan (pid $wp)"; else echo "watcher=berhenti"; fi
    if [ -f "$BASE/safe_mode" ]; then echo "mode_aman=aktif"; else echo "mode_aman=nonaktif"; fi
    if [ -f "$MOD/module.prop" ]; then echo "modul=terpasang"; else echo "modul=belum ada"; fi
    [ -f "$MOD/disable" ] && echo "modul_disable=ya"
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
    rm -rf "$BASE/drivers" 2>/dev/null
    rm -f "$BASE/state"/* "$BASE/disabled"/* 2>/dev/null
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
  *)
    echo "perintah tidak dikenal: $1"
    exit 1
    ;;
esac
