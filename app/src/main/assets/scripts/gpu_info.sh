echo "### props"
for p in ro.product.model ro.product.device ro.board.platform ro.hardware \
         ro.hardware.egl ro.hardware.vulkan ro.build.version.release \
         ro.build.version.sdk ro.hwui.use_vulkan debug.renderengine.backend \
         ro.opengles.version; do
  echo "$p=$(getprop $p)"
done

echo "### kernel"
uname -r

echo "### kbase"
for f in /sys/module/mali_kbase/version /sys/module/mali/version; do
  [ -r "$f" ] && echo "$f: $(cat $f 2>/dev/null)"
done
ls /sys/module 2>/dev/null | grep -iE 'mali|kbase|gpu'

echo "### devfreq"
for d in /sys/class/devfreq/*; do
  case "$d" in
    *gpu*|*GPU*|*mali*)
      echo "$d"
      for f in governor cur_freq min_freq max_freq available_frequencies; do
        echo "  $f=$(cat $d/$f 2>/dev/null)"
      done
      ;;
  esac
done

echo "### libs"
for d in /vendor/lib64/egl /vendor/lib64/hw /vendor/lib64 /vendor/lib/egl /vendor/lib/hw \
         /system/lib64/egl /system/lib/egl; do
  if [ -d "$d" ]; then
    ls -l "$d" 2>/dev/null | grep -iE 'mali|gles|egl|vulkan|gpu' | sed "s|^|$d: |"
  fi
done

echo "### kernel_modules"
find /vendor_dlkm /vendor/lib/modules /vendor_dlkm/lib/modules -iname '*mali*' 2>/dev/null | head -n 10
