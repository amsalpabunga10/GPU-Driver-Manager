#!/system/bin/sh
# Vortex GPU Driver - service.sh (dijalankan saat boot oleh KernelSU/APatch/Magisk,
# atau manual dengan argumen "start-now").
BASE="${VORTEX_BASE:-/data/adb/vortex}"

if [ "$1" != "start-now" ]; then
  while [ "$(getprop sys.boot_completed)" != "1" ]; do sleep 2; done
  sleep 10
fi

[ -f "$BASE/safe_mode" ] && exit 0
[ -f "$BASE/watcher.sh" ] || exit 0

# Hentikan instance lama hanya jika PID-nya benar-benar watcher (cegah PID daur ulang).
if [ -f "$BASE/watcher.pid" ]; then
  old=$(cat "$BASE/watcher.pid" 2>/dev/null)
  if [ -n "$old" ] && [ -d "/proc/$old" ] && tr '\0' ' ' < "/proc/$old/cmdline" 2>/dev/null | grep -q watcher.sh; then
    kill "$old" 2>/dev/null
    sleep 1
  fi
fi

rm -f "$BASE/stop"
nohup sh "$BASE/watcher.sh" >/dev/null 2>&1 &
exit 0
