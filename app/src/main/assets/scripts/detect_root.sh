echo "uid=$(id -u)"
echo "su_v=$(su -v 2>/dev/null)"
for k in /data/adb/ksud /data/adb/ksu/bin/ksud; do
  if [ -x "$k" ]; then
    echo "ksud=$k"
    echo "ksud_v=$($k --version 2>/dev/null)"
    break
  fi
done
[ -x /data/adb/ap/bin/apd ] && echo "apd=/data/adb/ap/bin/apd"
if command -v magisk >/dev/null 2>&1; then
  echo "magisk_v=$(magisk -V 2>/dev/null)"
fi
