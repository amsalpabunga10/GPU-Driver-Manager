#!/system/bin/sh
# Vortex GPU Driver - terapkan: salin+verifikasi driver, backup stok, tulis profil, pasang modul, jalankan watcher.
# Dijalankan sebagai root oleh aplikasi dengan STAGE=<folder berisi manifest & skrip>.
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
    say "backup sudah ada: $t"; return 0
  fi
  cp "$t" "$b" || { rm -f "$b"; die "gagal backup $t"; }
  got=$(sha256sum "$b" | cut -d' ' -f1)
  [ "$got" = "$cur" ] || { rm -f "$b"; die "backup tidak identik: $t"; }
  echo "$cur" > "$b.sha256"
  say "backup dibuat: $t"
}
backup_stock "$T64"
backup_stock "$T32"

# 2. Info jalur Vulkan (HAL Vulkan di HP ini berupa symlink ke blob yang sama)
chk_vk() { # dir target
  for l in "$1"/vulkan.*.so; do
    [ -e "$l" ] || continue
    r=$(readlink -f "$l")
    if [ "$r" = "$2" ]; then say "Vulkan HAL $l -> $r (ikut driver kustom)"
    else say "PERINGATAN: Vulkan HAL $l tidak mengarah ke $2 (Vulkan TIDAK ikut diganti)"; fi
  done
}
chk_vk /vendor/lib64/hw "$T64"
chk_vk /vendor/lib/hw "$T32"

# 3. Salin & verifikasi driver
while IFS='|' read -r kind id bits src sha <&3; do
  [ "$kind" = "D" ] || continue
  dir="$BASE/drivers/$id"
  dest="$dir/$bits.so"
  mkdir -p "$dir"
  rm -f "$dest.ok"
  cp "$src" "$dest" || { say "ERR salin $id/$bits"; continue; }
  got=$(sha256sum "$dest" | cut -d' ' -f1)
  if [ "$got" != "$sha" ]; then say "ERR hash tidak cocok $id/$bits; dihapus"; rm -f "$dest"; continue; fi
  chmod 644 "$dest"; chown 0:0 "$dest"
  if [ "$bits" = "64" ]; then ref="$T64"; else ref="$T32"; fi
  lab=$(stat -c %C "$ref" 2>/dev/null)
  if [ -z "$lab" ] || [ "$lab" = "?" ]; then lab=$(ls -dZ "$ref" 2>/dev/null | cut -d' ' -f1); fi
  if [ -n "$lab" ] && chcon "$lab" "$dest" 2>/dev/null; then
    say "label SELinux disalin dari stok: $lab"
  else
    say "PERINGATAN: label SELinux gagal diset; game mungkin gagal memuat driver (rollback otomatis akan aktif)"
  fi
  # Layer overlayfs: folder berisi HANYA berkas driver (nama = nama target), label sama dengan folder stok
  lname=$(basename "$ref")
  lay="$BASE/ovl/$id/$bits"
  rm -rf "$lay"; mkdir -p "$lay"
  ln "$dest" "$lay/$lname" 2>/dev/null || cp "$dest" "$lay/$lname"
  dlab=$(stat -c %C "$(dirname "$ref")" 2>/dev/null)
  if [ -n "$dlab" ] && [ "$dlab" != "?" ]; then chcon "$dlab" "$lay" 2>/dev/null; fi
  if [ -n "$lab" ]; then chcon "$lab" "$lay/$lname" 2>/dev/null; fi
  chmod 755 "$lay"; chmod 644 "$lay/$lname"
  touch "$dest.ok"
  say "driver siap: $id ($bits-bit), layer overlay: $lay"
done 3< "$STAGE/manifest"

# Metode mount (overlay|bind) dari manifest
meth=overlay
while IFS='|' read -r kind m <&3; do
  [ "$kind" = "M" ] && meth=$m
done 3< "$STAGE/manifest"
case "$meth" in overlay|bind) ;; *) meth=overlay;; esac
echo "$meth" > "$BASE/method"
say "metode mount: $meth (fallback otomatis ke yang lain bila gagal)"

# 4. Tulis profil
: > "$BASE/profiles.conf.new"
while IFS='|' read -r kind pkg bits id <&3; do
  [ "$kind" = "P" ] || continue
  dest="$BASE/drivers/$id/$bits.so"
  [ -f "$dest.ok" ] || { say "lewati $pkg ($bits-bit): driver belum siap"; continue; }
  if [ "$bits" = "64" ]; then t="$T64"; else t="$T32"; fi
  [ -f "$t" ] || { say "lewati $pkg: target $t tidak ada"; continue; }
  echo "$pkg|$bits|$dest|$t|1" >> "$BASE/profiles.conf.new"
  say "profil: $pkg ($bits-bit) -> driver $id"
done 3< "$STAGE/manifest"
mv "$BASE/profiles.conf.new" "$BASE/profiles.conf"

# Menerapkan ulang = pengguna sadar; reset penonaktifan otomatis & penghitung gagal
rm -f "$BASE/disabled"/* "$BASE/state"/fail_* "$BASE/state"/active_* 2>/dev/null

# 5. Pasang modul (tanpa folder system => tanpa OverlayFS) + watcher
mkdir -p "$MOD" || die "gagal membuat $MOD"
cp "$STAGE/module.prop" "$MOD/module.prop" || die "gagal menulis module.prop"
cp "$STAGE/vortex_service.sh" "$MOD/service.sh" || die "gagal menulis service.sh"
cp "$STAGE/vortex_watcher.sh" "$BASE/watcher.sh" || die "gagal menulis watcher.sh"
touch "$MOD/skip_mount"
chmod 755 "$MOD/service.sh" "$BASE/watcher.sh"
rm -f "$MOD/disable" "$BASE/stop"

sh "$MOD/service.sh" start-now
sleep 1
wp=$(cat "$BASE/watcher.pid" 2>/dev/null)
if [ -n "$wp" ] && [ -d "/proc/$wp" ]; then say "OK: watcher berjalan (pid $wp)"; else say "PERINGATAN: watcher tidak terlihat berjalan; cek log"; fi
