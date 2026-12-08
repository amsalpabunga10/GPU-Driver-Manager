#!/system/bin/sh
# Vortex GPU Manager - Kernel Manager generik (Snapdragon, Exynos, MediaTek, Unisoc, dll).
# Memakai penemuan node sysfs, bukan daftar perangkat. Node yang tidak ada = tidak ditampilkan.
# Perintah: snapshot | set <kunci> <arg...> | reset | orig
BASE="${VORTEX_BASE:-/data/adb/vortex}"
ORIG="$BASE/kernel_orig"
CPU=/sys/devices/system/cpu

rd() { # baca satu baris tanpa fork
  _v=""
  { read -r _v < "$1"; } 2>/dev/null
  echo "$_v"
}

emit_cpu() { # id dir
  echo "cpu.$1.cpus=$(rd "$2/related_cpus")"
  echo "cpu.$1.gov=$(rd "$2/scaling_governor")"
  echo "cpu.$1.cur=$(rd "$2/scaling_cur_freq")"
  echo "cpu.$1.min=$(rd "$2/scaling_min_freq")"
  echo "cpu.$1.max=$(rd "$2/scaling_max_freq")"
  echo "cpu.$1.hwmin=$(rd "$2/cpuinfo_min_freq")"
  echo "cpu.$1.hwmax=$(rd "$2/cpuinfo_max_freq")"
  echo "cpu.$1.govs=$(rd "$2/scaling_available_governors")"
  echo "cpu.$1.freqs=$(rd "$2/scaling_available_frequencies")"
}

cpu_dir() { # id -> dir
  if [ -d "$CPU/cpufreq/policy$1" ]; then echo "$CPU/cpufreq/policy$1"; elif [ -d "$CPU/cpu$1/cpufreq" ]; then echo "$CPU/cpu$1/cpufreq"; fi
}

gpu_dir() { # nama devfreq -> dir
  case "$1" in ""|*[!A-Za-z0-9._@-]*) return 1;; esac
  [ -d "/sys/class/devfreq/$1" ] && echo "/sys/class/devfreq/$1"
}

snapshot() {
  echo "soc.manufacturer=$(getprop ro.soc.manufacturer)"
  echo "soc.model=$(getprop ro.soc.model)"
  echo "soc.platform=$(getprop ro.board.platform)"
  echo "soc.hardware=$(getprop ro.hardware)"
  echo "soc.device=$(getprop ro.product.device)"
  echo "soc.abi=$(getprop ro.product.cpu.abi)"
  echo "soc.kernel=$(uname -r)"
  echo "soc.cores=$(ls -d $CPU/cpu[0-9]* 2>/dev/null | wc -l)"

  if ls -d $CPU/cpufreq/policy* >/dev/null 2>&1; then
    for d in $CPU/cpufreq/policy*; do emit_cpu "${d##*policy}" "$d"; done
  else
    seen=" "
    for d in $CPU/cpu[0-9]*/cpufreq; do
      [ -d "$d" ] || continue
      rel=$(rd "$d/related_cpus")
      case "$seen" in *" $rel "*) continue;; esac
      seen="$seen$rel "
      c=${d%/cpufreq}; emit_cpu "${c##*cpu}" "$d"
    done
  fi

  # GPU lewat devfreq (Mali/Unisoc/Exynos/MediaTek/Adreno yang memakainya)
  for d in /sys/class/devfreq/*; do
    [ -d "$d" ] || continue
    n=${d##*/}
    case "$n" in *gpu*|*GPU*|*mali*|*kgsl*|*g3d*|*3d*) ;; *) continue;; esac
    echo "gpu.$n.gov=$(rd "$d/governor")"
    echo "gpu.$n.cur=$(rd "$d/cur_freq")"
    echo "gpu.$n.min=$(rd "$d/min_freq")"
    echo "gpu.$n.max=$(rd "$d/max_freq")"
    echo "gpu.$n.govs=$(rd "$d/available_governors")"
    echo "gpu.$n.freqs=$(rd "$d/available_frequencies")"
  done
  # Node GPU khusus vendor (hanya dibaca bila ada)
  for f in /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage /sys/class/kgsl/kgsl-3d0/gpuclk \
           /sys/class/kgsl/kgsl-3d0/max_gpuclk /sys/class/kgsl/kgsl-3d0/devfreq/governor \
           /sys/kernel/gpu/gpu_busy /sys/kernel/gpu/gpu_clock /sys/kernel/gpu/gpu_max_clock \
           /sys/kernel/gpu/gpu_min_clock /sys/kernel/ged/hal/current_freqency; do
    [ -r "$f" ] && echo "gpuextra.$f=$(rd "$f")"
  done

  i=0
  for z in /sys/class/thermal/thermal_zone*; do
    [ -d "$z" ] || continue
    i=$((i + 1)); [ "$i" -gt 24 ] && break
    echo "thermal.$i=$(rd "$z/type")|$(rd "$z/temp")"
  done

  B=/sys/class/power_supply/battery
  [ -d "$B" ] || B=$(ls -d /sys/class/power_supply/*/ 2>/dev/null | head -n 1)
  echo "bat.capacity=$(rd "$B/capacity")"
  echo "bat.temp=$(rd "$B/temp")"
  echo "bat.status=$(rd "$B/status")"
  echo "bat.current=$(rd "$B/current_now")"
  echo "bat.voltage=$(rd "$B/voltage_now")"

  while read -r k v _; do
    case "$k" in
      MemTotal:) echo "mem.total=$v";; MemAvailable:) echo "mem.avail=$v";;
      SwapTotal:) echo "mem.swaptotal=$v";; SwapFree:) echo "mem.swapfree=$v";;
    esac
  done < /proc/meminfo
  echo "vm.swappiness=$(rd /proc/sys/vm/swappiness)"

  for q in /sys/block/*/queue/scheduler; do
    [ -r "$q" ] || continue
    d=${q%/queue/scheduler}; d=${d##*/}
    case "$d" in loop*|ram*|zram*|dm-*) continue;; esac
    echo "io.$d=$(rd "$q")"
  done
  echo "tcp.cur=$(rd /proc/sys/net/ipv4/tcp_congestion_control)"
  echo "tcp.avail=$(rd /proc/sys/net/ipv4/tcp_available_congestion_control)"
  { read -r _ u n s i w q sq st _ < /proc/stat; } 2>/dev/null
  echo "stat=$u $n $s $i $w $q $sq $st"
  echo "orig.count=$(ls "$ORIG" 2>/dev/null | wc -l)"
}

wr() { # path nilai kunci
  p=$1; val=$2; key=$3
  case "$p" in /sys/*|/proc/sys/*) ;; *) echo "ERR jalur tidak diizinkan"; return 1;; esac
  [ -w "$p" ] || { echo "ERR tidak bisa ditulis: $p"; return 1; }
  mkdir -p "$ORIG"; chmod 700 "$ORIG" 2>/dev/null
  if [ ! -f "$ORIG/$key" ]; then echo "$p|$(rd "$p")" > "$ORIG/$key"; fi
  echo "$val" > "$p" 2>/dev/null
  now=$(rd "$p")
  if [ "$now" = "$val" ]; then echo "OK $key = $val"; else echo "PERINGATAN $key: terbaca '$now' (diminta '$val'); kernel bisa membulatkan/menolak"; fi
}

in_list() { # nilai daftar(spasi)
  for x in $2; do [ "$x" = "$1" ] && return 0; done
  return 1
}

do_set() {
  what=$1; a=$2; b=$3
  case "$b" in ""|*[!A-Za-z0-9_.-]*) echo "ERR nilai tidak valid"; return 1;; esac
  case "$what" in
    cpu_gov|cpu_min|cpu_max)
      case "$a" in ""|*[!0-9]*) echo "ERR id cluster tidak valid"; return 1;; esac
      d=$(cpu_dir "$a"); [ -n "$d" ] || { echo "ERR cluster $a tidak ada"; return 1; }
      ;;
    gpu_gov|gpu_min|gpu_max)
      d=$(gpu_dir "$a") || { echo "ERR perangkat GPU tidak valid: $a"; return 1; }
      ;;
  esac
  case "$what" in
    cpu_gov)
      in_list "$b" "$(rd "$d/scaling_available_governors")" || { echo "ERR governor '$b' tidak tersedia"; return 1; }
      wr "$d/scaling_governor" "$b" "cpu_gov_$a" ;;
    cpu_max)
      case "$b" in *[!0-9]*) echo "ERR angka"; return 1;; esac
      fl=$(rd "$d/scaling_available_frequencies")
      if [ -n "$fl" ]; then in_list "$b" "$fl" || { echo "ERR frekuensi $b tidak ada di daftar"; return 1; }; fi
      [ "$b" -ge "$(rd "$d/scaling_min_freq")" ] || { echo "ERR max lebih kecil dari min"; return 1; }
      wr "$d/scaling_max_freq" "$b" "cpu_max_$a" ;;
    cpu_min)
      case "$b" in *[!0-9]*) echo "ERR angka"; return 1;; esac
      fl=$(rd "$d/scaling_available_frequencies")
      if [ -n "$fl" ]; then in_list "$b" "$fl" || { echo "ERR frekuensi $b tidak ada di daftar"; return 1; }; fi
      [ "$b" -le "$(rd "$d/scaling_max_freq")" ] || { echo "ERR min lebih besar dari max"; return 1; }
      wr "$d/scaling_min_freq" "$b" "cpu_min_$a" ;;
    gpu_gov)
      in_list "$b" "$(rd "$d/available_governors")" || { echo "ERR governor GPU '$b' tidak tersedia"; return 1; }
      wr "$d/governor" "$b" "gpu_gov_$a" ;;
    gpu_max)
      case "$b" in *[!0-9]*) echo "ERR angka"; return 1;; esac
      fl=$(rd "$d/available_frequencies")
      if [ -n "$fl" ]; then in_list "$b" "$fl" || { echo "ERR frekuensi GPU $b tidak ada di daftar"; return 1; }; fi
      [ "$b" -ge "$(rd "$d/min_freq")" ] || { echo "ERR max lebih kecil dari min"; return 1; }
      wr "$d/max_freq" "$b" "gpu_max_$a" ;;
    gpu_min)
      case "$b" in *[!0-9]*) echo "ERR angka"; return 1;; esac
      fl=$(rd "$d/available_frequencies")
      if [ -n "$fl" ]; then in_list "$b" "$fl" || { echo "ERR frekuensi GPU $b tidak ada di daftar"; return 1; }; fi
      [ "$b" -le "$(rd "$d/max_freq")" ] || { echo "ERR min lebih besar dari max"; return 1; }
      wr "$d/min_freq" "$b" "gpu_min_$a" ;;
    swappiness)
      case "$a" in ""|*[!0-9]*) echo "ERR angka"; return 1;; esac
      [ "$a" -le 100 ] || { echo "ERR 0-100"; return 1; }
      wr /proc/sys/vm/swappiness "$a" swappiness ;;
    io)
      case "$a" in ""|*[!A-Za-z0-9_-]*) echo "ERR perangkat"; return 1;; esac
      q=/sys/block/$a/queue/scheduler
      [ -w "$q" ] || { echo "ERR tidak bisa ditulis: $q"; return 1; }
      raw=$(rd "$q"); avail=$(echo "$raw" | tr -d '[]')
      in_list "$b" "$avail" || { echo "ERR scheduler '$b' tidak tersedia"; return 1; }
      wr "$q" "$b" "io_$a" ;;
    tcp)
      in_list "$a" "$(rd /proc/sys/net/ipv4/tcp_available_congestion_control)" || { echo "ERR algoritma TCP tidak tersedia"; return 1; }
      wr /proc/sys/net/ipv4/tcp_congestion_control "$a" tcp ;;
    *) echo "ERR perintah tidak dikenal: $what"; return 1 ;;
  esac
}

do_reset() {
  [ -d "$ORIG" ] || { echo "Tidak ada perubahan yang perlu dikembalikan."; return 0; }
  n=0
  for f in "$ORIG"/*; do
    [ -f "$f" ] || continue
    IFS='|' read -r p v < "$f"
    case "$p" in /sys/*|/proc/sys/*) ;; *) continue;; esac
    if [ -w "$p" ] && [ -n "$v" ]; then echo "$v" > "$p" 2>/dev/null; n=$((n + 1)); fi
    rm -f "$f"
  done
  echo "Dikembalikan $n pengaturan ke nilai awal (sebelum Vortex mengubahnya)."
}

case "$1" in
  snapshot) snapshot ;;
  set) shift; do_set "$@" ;;
  reset) do_reset ;;
  *) echo "perintah tidak dikenal: $1"; exit 1 ;;
esac
