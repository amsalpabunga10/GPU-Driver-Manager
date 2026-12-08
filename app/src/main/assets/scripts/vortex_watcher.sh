#!/system/bin/sh
# Vortex GPU Driver - pemantau per-game (v0.4).
# Saat proses game (paket di profiles.conf) muncul, folder/berkas driver di-mount ke
# namespace mount PROSES ITU SAJA (overlayfs per proses, atau bind). /vendor di disk dan
# proses lain tidak berubah. Mount hilang saat proses berakhir / reboot. Tanpa soft reboot.
BASE="${VORTEX_BASE:-/data/adb/vortex}"
CONF="$BASE/profiles.conf"
LOG="$BASE/watcher.log"
ST="$BASE/state"

mkdir -p "$ST" "$BASE/disabled"
echo $$ > "$BASE/watcher.pid"
LCPID=""

now() { date +%s; }

log() {
  echo "$(date '+%m-%d %H:%M:%S') $*" >> "$LOG"
  if [ "$(wc -c < "$LOG")" -gt 200000 ]; then
    tail -n 200 "$LOG" > "$LOG.tmp" && mv "$LOG.tmp" "$LOG"
  fi
}

notify() { # tag teks  (notifikasi heads-up agar hasil terlihat saat di dalam game)
  cmd notification post -t "Vortex GPU Driver" "vortex_$1" "$2" >/dev/null 2>&1
}

cleanup() {
  log "watcher berhenti"
  if [ -n "$LCPID" ]; then pkill -P "$LCPID" 2>/dev/null; kill "$LCPID" 2>/dev/null; fi
  rm -f "$BASE/watcher.pid"
  exit 0
}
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

log "watcher mulai (pid $$, ns='$NS', metode=$(cat "$BASE/method" 2>/dev/null))"
find "$ST" -mindepth 1 -mmin +1440 -delete 2>/dev/null

# Waktu mulai proses (field ke-22 /proc/PID/stat) untuk membedakan PID yang didaur ulang
pstart() { sed 's/.*) //' "/proc/$1/stat" 2>/dev/null | cut -d' ' -f20; }

# Namespace mount proses TIDAK boleh sama dengan init/zygote (cegah bocor ke global).
ns_private() { # pid
  p_mine=$(readlink "/proc/$1/ns/mnt" 2>/dev/null)
  [ -n "$p_mine" ] || return 1
  [ "$p_mine" != "$(readlink /proc/1/ns/mnt 2>/dev/null)" ] || return 1
  for p_z in $(pidof zygote64 zygote 2>/dev/null); do
    [ "$p_mine" != "$(readlink "/proc/$p_z/ns/mnt" 2>/dev/null)" ] || return 1
  done
  return 0
}

guard_ok() { # pid pkg  (jalur polling: uid app + cmdline = paket + namespace privat)
  g_uid=$(stat -c %u "/proc/$1" 2>/dev/null)
  [ -n "$g_uid" ] && [ "$g_uid" -ge 10000 ] || return 1
  g_cl=$(tr '\0' ' ' < "/proc/$1/cmdline" 2>/dev/null)
  [ "${g_cl%% *}" = "$2" ] || return 1
  ns_private "$1"
}

guard_uid() { # pid uid  (jalur cepat logcat: uid cocok + namespace privat)
  [ "$(stat -c %u "/proc/$1" 2>/dev/null)" = "$2" ] || return 1
  ns_private "$1"
}

# Verifikasi: setelah game memuat library, cocokkan inode di /proc/PID/maps dengan inode driver kustom
verify_pid() { # pkg pid src base kind
  v_pkg=$1; v_pid=$2; v_want=$(stat -c %i "$3" 2>/dev/null); v_base=$4; v_kind=$5
  v_n=0
  while [ "$v_n" -lt 45 ]; do
    sleep 2; v_n=$((v_n + 1))
    if [ ! -d "/proc/$v_pid" ]; then log "VERIFIKASI $v_pkg: proses berakhir sebelum $v_base dimuat"; return 0; fi
    v_line=$(grep -m1 "$v_base" "/proc/$v_pid/maps" 2>/dev/null)
    if [ -n "$v_line" ]; then
      set -- $v_line
      v_ino=$5
      if [ "$v_ino" = "$v_want" ]; then
        log "AKTIF $v_pkg pid=$v_pid: driver KUSTOM dimuat ($v_base, inode $v_ino)"
        notify "$v_pkg" "Driver KUSTOM aktif untuk $v_pkg"
      else
        log "TIDAK AKTIF $v_pkg pid=$v_pid: $v_base dimuat dari inode $v_ino (harapan $v_want) = driver bawaan"
        notify "$v_pkg" "Driver BAWAAN dipakai $v_pkg (kustom gagal)"
      fi
      return 0
    fi
  done
  if [ "$v_kind" = "vulkan" ]; then
    log "VERIFIKASI $v_pkg pid=$v_pid: HAL Vulkan kustom ($v_base) belum dimuat dalam 90 dtk; game mungkin memakai OpenGL ES, bukan Vulkan"
  else
    log "VERIFIKASI $v_pkg pid=$v_pid: $v_base belum dimuat dalam 90 dtk"
  fi
}

get_method() {
  m_v=$(cat "$BASE/method" 2>/dev/null)
  case "$m_v" in bind|overlay) echo "$m_v";; *) echo overlay;; esac
}

# overlayfs per proses: lowerdir=<layer kustom>:<folder stok>, dipasang di atas folder stok
mnt_overlay() { # pid src target
  o_name=${3##*/}; o_dir=${3%/*}
  o_id=${2%/*}; o_id=${o_id##*/}
  o_bits=${2##*/}; o_bits=${o_bits%.so}
  o_layer="$BASE/ovl/$o_id/$o_bits"
  [ -f "$o_layer/$o_name" ] || { log "layer overlay tidak ada: $o_layer/$o_name"; return 1; }
  $NS -t "$1" -m -- mount -t overlay overlay -o "lowerdir=$o_layer:$o_dir" "$o_dir" 2>>"$LOG"
}

mnt_bind() { # pid src target
  $NS -t "$1" -m -- mount -o bind "$2" "$3" 2>>"$LOG"
}

bind_pid() { # pkg pid src target kind
  b_pkg=$1; b_pid=$2; b_src=$3; b_target=$4; b_kind=$5
  b_base=${b_target##*/}
  if [ "$b_kind" != "vulkan" ] && grep -q "$b_base" "/proc/$b_pid/maps" 2>/dev/null; then
    log "TERLAMBAT $b_pkg pid=$b_pid: $b_base sudah dimuat sebelum mount. Luncurkan game lewat tombol Luncurkan di Vortex."
    return 1
  fi
  b_first=$(get_method)
  if [ "$b_first" = "overlay" ]; then b_second=bind; else b_second=overlay; fi
  for b_m in "$b_first" "$b_second"; do
    if [ "$b_m" = "bind" ] && [ -L "$b_target" ]; then
      log "lewati bind untuk $b_target: target symlink (bind akan menimpa file tujuan symlink); hanya overlay yang aman"
      continue
    fi
    if [ "$b_m" = "overlay" ]; then mnt_overlay "$b_pid" "$b_src" "$b_target"; else mnt_bind "$b_pid" "$b_src" "$b_target"; fi
    if [ $? -eq 0 ]; then
      log "MOUNT[$b_m] $b_pkg pid=$b_pid: $b_target <- $b_src"
      ( verify_pid "$b_pkg" "$b_pid" "$b_src" "$b_base" "$b_kind" ) </dev/null >/dev/null 2>&1 &
      return 0
    fi
    log "GAGAL mount[$b_m] $b_pkg pid=$b_pid ($b_target)"
  done
  return 1
}

# Satu (pid, bits) hanya diproses sekali: kunci atomik lewat mkdir
bind_one() { # pkg pid bits src target kind
  o1_s=$(pstart "$2"); [ -n "$o1_s" ] || return 1
  mkdir "$ST/lock_$2_${o1_s}_$3" 2>/dev/null || return 0
  if bind_pid "$1" "$2" "$4" "$5" "$6"; then echo "$2 $o1_s $(now)" > "$ST/active_$1"; fi
}

bind_all() { # pkg pid  (semua baris profil untuk paket ini)
  [ -f "$CONF" ] || return 0
  while IFS='|' read -r a_pkg a_bits a_src a_target a_en a_kind <&4; do
    [ "$a_pkg" = "$1" ] && [ "$a_en" = "1" ] || continue
    [ -f "$BASE/disabled/$1" ] && continue
    [ -f "$a_src" ] || continue
    bind_one "$1" "$2" "$a_bits" "$a_src" "$a_target" "$a_kind"
  done 4< "$CONF"
}

# Jalur cepat: dipicu logcat; tunggu namespace privat lalu mount secepatnya (cek tiap 20 ms)
fast_bind() { # pid pkg uid
  f_i=0
  while [ "$f_i" -lt 300 ]; do
    [ -d "/proc/$1" ] || return 0
    if guard_uid "$1" "$3"; then bind_all "$2" "$1"; return 0; fi
    f_i=$((f_i + 1))
    sleep 0.02 2>/dev/null || sleep 1
  done
  log "TUNDA $2 pid=$1: tidak dapat namespace privat dalam 6 dtk"
}

handle_line() { # satu baris logcat (-v raw)
  case "$1" in *"Start proc "*) ;; *) return 0;; esac
  h_rest=${1#*Start proc }
  h_pid=${h_rest%%:*}
  case "$h_pid" in ''|*[!0-9]*) return 0;; esac
  h_x=${h_rest#*:}
  h_name=${h_x%%/*}
  case "$h_name" in *:*) return 0;; esac           # lewati proses tambahan (pkg:service)
  grep -qF "$h_name|" "$CONF" 2>/dev/null || return 0
  h_tok=${h_x#*/}; h_tok=${h_tok%% *}
  case "$h_tok" in u[0-9]*a[0-9]*) ;; *) return 0;; esac
  h_u=${h_tok#u}; h_user=${h_u%%a*}; h_app=${h_u#*a}
  case "$h_user$h_app" in ''|*[!0-9]*) return 0;; esac
  h_uid=$((h_user * 100000 + 10000 + h_app))
  ( fast_bind "$h_pid" "$h_name" "$h_uid" ) </dev/null >/dev/null 2>&1 &
}

if command -v logcat >/dev/null 2>&1; then
  (
    logcat -T 1 -b system -v raw 'ActivityManager:I' '*:S' 2>/dev/null | while IFS= read -r line; do
      handle_line "$line"
    done
  ) &
  LCPID=$!
  log "pemicu logcat aktif (pid $LCPID)"
else
  log "logcat tidak ada; hanya polling"
fi

# Hitung proses yang berakhir cepat setelah mount; 3x beruntun = rollback otomatis profil itu.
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
    log "PERINGATAN $1: proses berakhir ${r_life}s setelah mount (beruntun: $r_n)"
    if [ "$r_n" -ge 3 ]; then
      : > "$BASE/disabled/$1"
      log "AUTO-ROLLBACK $1: dinonaktifkan setelah 3 kegagalan beruntun; driver stok dipakai"
      notify "$1" "Driver kustom $1 dinonaktifkan otomatis (crash beruntun)"
    fi
  else
    echo 0 > "$r_ff"
  fi
}

# Jalur polling (cadangan bila logcat tidak memicu)
while [ ! -f "$BASE/stop" ] && [ ! -f "$BASE/safe_mode" ]; do
  if [ -f "$CONF" ]; then
    while IFS='|' read -r pkg bits src target en kind <&3; do
      [ "$en" = "1" ] || continue
      reap "$pkg"
      [ -f "$BASE/disabled/$pkg" ] && continue
      [ -f "$src" ] || continue
      for pid in $(pidof "$pkg" 2>/dev/null); do
        s=$(pstart "$pid")
        [ -n "$s" ] || continue
        [ -d "$ST/lock_${pid}_${s}_${bits}" ] && continue
        if ! guard_ok "$pid" "$pkg"; then
          gk="$ST/g_${pid}_${s}"
          [ -e "$gk" ] || { : > "$gk"; log "TUNDA $pkg pid=$pid: namespace belum terisolasi / bukan proses app"; }
          continue
        fi
        bind_one "$pkg" "$pid" "$bits" "$src" "$target" "$kind"
      done
    done 3< "$CONF"
  fi
  sleep 0.5 2>/dev/null || sleep 1
done
cleanup
