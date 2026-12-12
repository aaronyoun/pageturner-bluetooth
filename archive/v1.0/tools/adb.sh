#!/usr/bin/env bash
# adb wrapper: auto-reconnect (wireless debugging drops after screen off / reboot),
# then run the given adb command. Set the device serial via env SERIAL, e.g.:
#   SERIAL="192.168.1.10:5555" tools/adb.sh install -r app.apk
# If SERIAL is unset, plain `adb` (with a single connected device) is used.
export PATH="${ANDROID_HOME:-$HOME/Android/Sdk}/platform-tools:$HOME/toolchain/android-sdk/platform-tools:$PATH"
SER="${SERIAL:-}"

if [ -n "$SER" ]; then
  state=""
  for _ in 1 2 3 4 5 6; do
    adb connect "$SER" >/dev/null 2>&1
    sleep 1
    state=$(adb devices | awk -v s="$SER" '$1==s {print $2}')
    [ "$state" = "device" ] && break
    sleep 1
  done
  if [ "$state" != "device" ]; then
    echo "设备未就绪（状态: ${state:-无}），请确认无线调试仍开启、IP/端口是否正确" >&2
    exit 1
  fi
  exec adb -s "$SER" "$@"
fi

exec adb "$@"
