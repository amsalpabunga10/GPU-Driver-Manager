#!/system/bin/sh
# Vortex GPU Driver - terapkan (v0.5): salin+verifikasi driver, backup stok, siapkan layer overlay,
# tulis profil, jalankan watcher. TIDAK mengubah /vendor. Modul boot hanya dipasang bila diminta.
BASE="${VORTEX_BASE:-/data/adb/vortex}"
MOD="${VORTEX_MOD:-/data/adb/modules/vortex_gpu_driver}"

say() { echo "$*"; }
die() { echo "ERR: $*"; exit 1; }

[ "$(id -u)" = "0" ] || die "butuh root"
[ -n "$STAGE" ] && [ -d "$STAGE" ] || die "STAGE tidak valid"
[ -f "$STAGE/manifest" ] || die "manifest tidak ada"
[ -f "$BASE/safe_mode" ] && die "mode aman aktif; matikan dulu"

mkdir -p "$BASE/drivers" "$BASE/backup" "$BASE/state" "$BASE/disabled" || die "gagal membuat $BASE"
chmod 700 "$BASE"

EGL=$(getprop ro.hardware.egl)
[ -n "$EGL" ] || die "ro.hardware.egl kosong; target driver tidak bisa ditentukan"
case "$EGL" in *[!A-Za-z0-9_]*) die "ro.hardware.egl tidak valid: $EGL";; esac
T64="/vendor/lib64/egl/libGLES_$EGL.so"
T32="/vendor/lib/egl/libGLES_$EGL.so"

# 1. Backup driver asli (hanya salin, tidak mengubah apa pun di /vendor)
backup_stock() {
  t=$1
  [ -f "$t" ] || { say "target tidak ada (dilewati): $t"; return 0; }
  b="$BASE/backup/$(echo "$t" | tr '/' '_')"
  cur=$(sha256sum "$t" | cut -d' ' -f1)
  if [ -f "$b" ] && [ -f "$b.sha256" ] && [ "$(cat "$b.sha256")" = "$cur" ]; then
    echo "$t" > "$b.path"
    say "backup sudah ada: $t"; return 0
  fi
  cp "$t" "$b" || { rm -f "$b"; die "gagal backup $t"; }
  got=$(sha256sum "$b" | cut -d' ' -f1)
  [ "$got" = "$cur" ] || { rm -f "$b"; die "backup tidak identik: $t"; }
  echo "$cur" > "$b.sha256"
  echo "$t" > "$b.path"
  say "backup dibuat: $t"
}
backup_stock "$T64"
backup_stock "$T32"
for l in /vendor/lib64/hw/vulkan.*.so /vendor/lib/hw/vulkan.*.so; do
  [ -f "$l" ] && [ ! -L "$l" ] && backup_stock "$l"
done

# 2. Info jalur Vulkan stok
for h in /vendor/lib64/hw /vendor/lib/hw; do
  for l in "$h"/vulkan.*.so; do
    [ -e "$l" ] || [ -L "$l" ] || continue
    if [ -L "$l" ]; then say "Vulkan HAL stok: $l -> $(readlink -f "$l")"; else say "Vulkan HAL stok: $l (berkas biasa)"; fi
  done
done

# 3. Opsi dari manifest
meth=overlay; boot=0
while IFS='|' read -r kind v <&3; do
  [ "$kind" = "M" ] && meth=$v
  [ "$kind" = "B" ] && boot=$v
done 3< "$STAGE/manifest"
case "$meth" in overlay|bind) ;; *) meth=overlay;; esac
echo "$meth" > "$BASE/method"
say "metode mount: $meth (fallback otomatis ke yang lain bila gagal; target symlink hanya bisa overlay)"

# 4. Salin & verifikasi driver, siapkan layer overlay
while IFS='|' read -r kind id bits src sha dkind <&3; do
  [ "$kind" = "D" ] || continue
  dir="$BASE/drivers/$id"
  dest="$dir/$bits.so"
  mkdir -p "$dir"
  rm -f "$dest.ok" "$dest.target"
  cp "$src" "$dest" || { say "ERR salin $id/$bits"; continue; }
  got=$(sha256sum "$dest" | cut -d' ' -f1)
  if [ "$got" != "$sha" ]; then say "ERR hash tidak cocok $id/$bits; dihapus"; rm -f "$dest"; continue; fi
  chmod 644 "$dest"; chown 0:0 "$dest"

  if [ "$bits" = "64" ]; then hwdir=/vendor/lib64/hw; eglt="$T64"; else hwdir=/vendor/lib/hw; eglt="$T32"; fi
  if [ "$dkind" = "vulkan" ]; then
    names=""
    for l in "$hwdir"/vulkan.*.so; do
      if [ -e "$l" ] || [ -L "$l" ]; then names="$names ${l##*/}"; fi
    done
    if [ -z "$names" ]; then say "ERR $id/$bits: tidak ada vulkan.*.so di $hwdir; nama HAL Vulkan tidak bisa ditentukan"; continue; fi
    tdir="$hwdir"
    first=${names# }; first=${first%% *}
    labref=$(readlink -f "$hwdir/$first")
    [ -n "$labref" ] || labref="$hwdir/$first"
  else
    [ -f "$eglt" ] || { say "ERR $id/$bits: target stok tidak ada: $eglt"; continue; }
    names=" ${eglt##*/}"
    tdir=$(dirname "$eglt")
    first=${eglt##*/}
    labref="$eglt"
  fi

  lab=$(stat -c %C "$labref" 2>/dev/null)
  if [ -z "$lab" ] || [ "$lab" = "?" ]; then lab=$(ls -dZ "$labref" 2>/dev/null | cut -d' ' -f1); fi
  dlab=$(stat -c %C "$tdir" 2>/dev/null)

  lay="$BASE/ovl/$id/$bits"
  rm -rf "$lay"; mkdir -p "$lay"
  for n in $names; do
    ln "$dest" "$lay/$n" 2>/dev/null || cp "$dest" "$lay/$n"
    chmod 644 "$lay/$n"
  done
  chmod 755 "$lay"
  if [ -n "$lab" ] && [ "$lab" != "?" ]; then
    for n in $names; do chcon "$lab" "$lay/$n" 2>/dev/null || say "PERINGATAN: chcon gagal untuk $lay/$n"; done
    say "label berkas dari stok: $lab"
  else
    say "PERINGATAN: label SELinux stok tidak terbaca; game mungkin gagal memuat driver (rollback otomatis akan aktif)"
  fi
  if [ -n "$dlab" ] && [ "$dlab" != "?" ]; then chcon "$dlab" "$lay" 2>/dev/null; fi

  echo "$tdir/$first" > "$dest.target"
  touch "$dest.ok"
  say "driver siap: $id ($bits-bit, $dkind) -> menimpa$names di $tdir"
done 3< "$STAGE/manifest"

# 5. Tulis profil: pkg|bits|src|target|aktif|jenis
: > "$BASE/profiles.conf.new"
n_prof=0
while IFS='|' read -r kind pkg bits id pkind <&3; do
  [ "$kind" = "P" ] || continue
  dest="$BASE/drivers/$id/$bits.so"
  [ -f "$dest.ok" ] || { say "lewati $pkg ($bits-bit): driver belum siap"; continue; }
  tgt=$(cat "$dest.target" 2>/dev/null)
  [ -n "$tgt" ] || { say "lewati $pkg ($bits-bit): target tidak diketahui"; continue; }
  echo "$pkg|$bits|$dest|$tgt|1|$pkind" >> "$BASE/profiles.conf.new"
  n_prof=$((n_prof + 1))
  say "profil: $pkg ($bits-bit, $pkind) -> $tgt"
done 3< "$STAGE/manifest"
mv "$BASE/profiles.conf.new" "$BASE/profiles.conf"
[ "$n_prof" -gt 0 ] || say "CATATAN: tidak ada profil berdriver kustom. Pilih driver di profil game lalu Terapkan."

# Menerapkan ulang = pengguna sadar; reset penonaktifan otomatis & penghitung gagal
rm -f "$BASE/disabled"/* "$BASE/state"/fail_* "$BASE/state"/active_* 2>/dev/null

# 5b. Paksa Vulkan untuk game berbasis OpenGL ES lewat ANGLE (GLES -> Vulkan), per paket.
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
}
apk=""; avl=""
while IFS='|' read -r kind pkg <&3; do
  [ "$kind" = "A" ] || continue
  apk="${apk:+$apk,}$pkg"; avl="${avl:+$avl,}angle"
done 3< "$STAGE/manifest"
if [ -n "$apk" ]; then
  if [ ! -f "$BASE/angle_orig_pkgs" ]; then
    settings get global angle_gl_driver_selection_pkgs > "$BASE/angle_orig_pkgs" 2>/dev/null
    settings get global angle_gl_driver_selection_values > "$BASE/angle_orig_vals" 2>/dev/null
  fi
  op=$(cat "$BASE/angle_orig_pkgs"); ov=$(cat "$BASE/angle_orig_vals")
  [ "$op" = "null" ] && op=""; [ "$ov" = "null" ] && ov=""
  settings put global angle_gl_driver_selection_pkgs "${op:+$op,}$apk"
  settings put global angle_gl_driver_selection_values "${ov:+$ov,}$avl"
  say "Paksa Vulkan (ANGLE) diset untuk: $apk (butuh ANGLE terpasang di sistem; cek di status 'angle=')"
else
  angle_restore
fi

# 6. Skrip watcher (selalu di /data/adb/vortex); modul boot HANYA bila diminta
cp "$STAGE/vortex_watcher.sh" "$BASE/watcher.sh" || die "gagal menulis watcher.sh"
cp "$STAGE/vortex_service.sh" "$BASE/service.sh" || die "gagal menulis service.sh"
chmod 755 "$BASE/watcher.sh" "$BASE/service.sh"
rm -f "$BASE/stop"

if [ "$boot" = "1" ]; then
  mkdir -p "$MOD" || die "gagal membuat $MOD"
  cp "$STAGE/module.prop" "$MOD/module.prop" || die "gagal menulis module.prop"
  cp "$STAGE/vortex_service.sh" "$MOD/service.sh" || die "gagal menulis service.sh modul"
  touch "$MOD/skip_mount"
  chmod 755 "$MOD/service.sh"
  rm -f "$MOD/disable"
  say "modul boot dipasang (tanpa overlay sistem); watcher jalan otomatis saat boot"
else
  if [ -d "$MOD" ]; then rm -rf "$MOD"; say "modul boot lama dihapus (opsi boot mati)"; fi
  say "tanpa modul boot: tidak ada yang dipasang di /data/adb/modules; watcher perlu Terapkan setelah reboot"
fi

sh "$BASE/service.sh" start-now
sleep 1
wp=$(cat "$BASE/watcher.pid" 2>/dev/null)
if [ -n "$wp" ] && [ -d "/proc/$wp" ]; then say "OK: watcher berjalan (pid $wp)"; else say "PERINGATAN: watcher tidak terlihat berjalan; cek log"; fi
