#!/system/bin/sh
# Vortex GPU Driver - pemantau per-game.
# Saat proses game (paket di profiles.conf) muncul, driver kustom di-bind-mount ke
# namespace mount PROSES ITU SAJA. /vendor di disk dan proses lain tidak berubah.
# Bind hilang otomatis saat proses game berakhir / HP reboot.
BASE="${VORTEX_BASE:-/data/adb/vortex}"
CONF="$BASE/profiles.conf"
LOG="$BASE/watcher.log"
ST="$BASE/state"

mkdir -p "$ST" "$BASE/disabled"
echo $$ > "$BASE/watcher.pid"

now() { date +%s; }

log() {
  echo "$(date '+%m-%d %H:%M:%S') $*" >> "$LOG"
  if [ "$(wc -c < "$LOG")" -gt 200000 ]; then
    tail -n 200 "$LOG" > "$LOG.tmp" && mv "$LOG.tmp" "$LOG"
  fi
}

cleanup() { log "watcher berhenti"; rm -f "$BASE/watcher.pid"; exit 0; }
trap cleanup TERM INT

# Cari nsenter (toybox, atau busybox milik manajer root)
NS=""
if command -v nsenter >/dev/null 2>&1; then
  NS="nsenter"
else
  for b in /data/adb/ksu/bin/busybox /data/adb/magisk/busybox /data/adb/ap/bin/busybox; do
    if [ -x "$b" ] && "$b" --list 2>/dev/null | grep -qx nsenter; then NS="$b nsenter"; break; fi
  done
fi
if [ -z "$NS" ]; then log "FATAL: nsenter tidak ditemukan"; rm -f "$BASE/watcher.pid"; exit 1; fi

log "watcher mulai (pid $$, ns='$NS')"
find "$ST" -type f -mmin +1440 -delete 2>/dev/null

# Waktu mulai proses (field ke-22 /proc/PID/stat) untuk membedakan PID yang didaur ulang
pstart() { sed 's/.*) //' "/proc/$1/stat" 2>/dev/null | cut -d' ' -f20; }

# Pengaman: hanya proses aplikasi (uid >= 10000), cmdline = paket, dan namespace mount-nya
# BUKAN milik init/zygote (agar bind tidak pernah bocor ke namespace global).
guard_ok() { # pid pkg
  g_pid=$1; g_pkg=$2
  g_uid=$(stat -c %u "/proc/$g_pid" 2>/dev/null)
  [ -n "$g_uid" ] && [ "$g_uid" -ge 10000 ] || return 1
  g_cl=$(tr '\0' ' ' < "/proc/$g_pid/cmdline" 2>/dev/null)
  [ "${g_cl%% *}" = "$g_pkg" ] || return 1
  g_mine=$(readlink "/proc/$g_pid/ns/mnt" 2>/dev/null)
  [ -n "$g_mine" ] || return 1
  [ "$g_mine" != "$(readlink /proc/1/ns/mnt 2>/dev/null)" ] || return 1
  for g_z in $(pidof zygote64 zygote 2>/dev/null); do
    [ "$g_mine" != "$(readlink "/proc/$g_z/ns/mnt" 2>/dev/null)" ] || return 1
  done
  return 0
}

# Verifikasi: setelah game memuat library, cocokkan inode di /proc/PID/maps dengan inode driver kustom
verify_pid() { # pkg pid src base
  v_pkg=$1; v_pid=$2; v_want=$(stat -c %i "$3" 2>/dev/null); v_base=$4
  v_n=0
  while [ "$v_n" -lt 30 ]; do
    sleep 2; v_n=$((v_n + 1))
    if [ ! -d "/proc/$v_pid" ]; then log "VERIFIKASI $v_pkg: proses berakhir sebelum $v_base dimuat"; return 0; fi
    v_line=$(grep -m1 "$v_base" "/proc/$v_pid/maps" 2>/dev/null)
    if [ -n "$v_line" ]; then
      set -- $v_line
      v_ino=$5
      if [ "$v_ino" = "$v_want" ]; then
        log "AKTIF $v_pkg pid=$v_pid: driver kustom dimuat ($v_base, inode $v_ino)"
      else
        log "TIDAK AKTIF $v_pkg pid=$v_pid: $v_base dimuat dari inode $v_ino (harapan $v_want)"
      fi
      return 0
    fi
  done
  log "VERIFIKASI $v_pkg pid=$v_pid: $v_base belum dimuat dalam 60 dtk"
}

bind_pid() { # pkg pid src target
  b_pkg=$1; b_pid=$2; b_src=$3; b_target=$4
  b_base=$(basename "$b_target")
  if grep -q "$b_base" "/proc/$b_pid/maps" 2>/dev/null; then
    log "TERLAMBAT $b_pkg pid=$b_pid: $b_base sudah dimuat sebelum bind. Luncurkan game lewat tombol Luncurkan di Vortex."
    return 1
  fi
  if $NS -t "$b_pid" -m mount -o bind "$b_src" "$b_target" 2>>"$LOG"; then
    log "BIND $b_pkg pid=$b_pid: $b_target <- $b_src"
    ( verify_pid "$b_pkg" "$b_pid" "$b_src" "$b_base" ) </dev/null >/dev/null 2>&1 &
    return 0
  fi
  log "GAGAL bind $b_pkg pid=$b_pid ($b_target)"
  return 1
}

# Hitung proses yang berakhir cepat setelah bind; 3x beruntun = rollback otomatis profil itu.
reap() { # pkg
  r_af="$ST/active_$1"
  [ -f "$r_af" ] || return 0
  read -r r_pid r_start r_time < "$r_af"
  r_cur=$(pstart "$r_pid")
  if [ -n "$r_cur" ] && [ "$r_cur" = "$r_start" ]; then return 0; fi
  r_life=$(( $(now) - r_time ))
  rm -f "$r_af"
  r_ff="$ST/fail_$1"
  r_n=$(cat "$r_ff" 2>/dev/null); [ -n "$r_n" ] || r_n=0
  if [ "$r_life" -lt 20 ]; then
    r_n=$((r_n + 1)); echo "$r_n" > "$r_ff"
    log "PERINGATAN $1: proses berakhir ${r_life}s setelah bind (beruntun: $r_n)"
    if [ "$r_n" -ge 3 ]; then
      : > "$BASE/disabled/$1"
      log "AUTO-ROLLBACK $1: dinonaktifkan setelah 3 kegagalan beruntun; driver stok dipakai"
    fi
  else
    echo 0 > "$r_ff"
  fi
}

while [ ! -f "$BASE/stop" ] && [ ! -f "$BASE/safe_mode" ]; do
  if [ -f "$CONF" ]; then
    while IFS='|' read -r pkg bits src target en <&3; do
      [ "$en" = "1" ] || continue
      reap "$pkg"
      [ -f "$BASE/disabled/$pkg" ] && continue
      [ -f "$src" ] || continue
      for pid in $(pidof "$pkg" 2>/dev/null); do
        s=$(pstart "$pid")
        [ -n "$s" ] || continue
        key="$ST/b_${pid}_${s}_${bits}"
        [ -e "$key" ] && continue
        if ! guard_ok "$pid" "$pkg"; then
          gk="$ST/g_${pid}_${s}"
          [ -e "$gk" ] || { : > "$gk"; log "TUNDA $pkg pid=$pid: namespace belum terisolasi / bukan proses app"; }
          continue
        fi
        : > "$key"
        if bind_pid "$pkg" "$pid" "$src" "$target"; then
          echo "$pid $s $(now)" > "$ST/active_$pkg"
        fi
      done
    done 3< "$CONF"
  fi
  sleep 0.2 2>/dev/null || sleep 1
done
cleanup
