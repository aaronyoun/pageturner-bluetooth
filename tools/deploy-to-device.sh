#!/usr/bin/env bash
# 一键把翻页桥接 App 部署到已连接的手机，并完成所有运行前配置。
# 用法: ./deploy-to-device.sh [serial]
set -euo pipefail

SDK="${ANDROID_HOME:-$HOME/toolchain/android-sdk}"
ADB="$SDK/platform-tools/adb"
PKG="com.example.pageturner"
APK_DIR="$(cd "$(dirname "$0")/../phone-app" && pwd)"

SERIAL="${1:-}"
if [ -n "$SERIAL" ]; then
  ADB="$ADB -s $SERIAL"
fi

echo "=== 1/5 确认设备 ==="
$ADB devices -l
if [ -z "$($ADB devices | awk 'NR>1 && $2=="device"')" ]; then
  echo "没有处于 device 状态的设备，请先完成无线调试配对或插线授权。" >&2
  exit 1
fi

echo "=== 2/5 构建 debug APK ==="
cd "$APK_DIR"
JAVA_HOME="${JAVA_HOME:-$HOME/toolchain/jdk-17.0.2}" ./gradlew assembleDebug --console=plain -q

APK="$APK_DIR/app/build/outputs/apk/debug/app-debug.apk"
[ -f "$APK" ] || { echo "APK 未生成: $APK" >&2; exit 1; }
echo "APK: $(du -h "$APK" | cut -f1)  $APK"

echo "=== 3/5 安装 ==="
$ADB install -r "$APK"

echo "=== 4/5 授予权限 + 电池白名单 ==="
for perm in \
  android.permission.BLUETOOTH_CONNECT \
  android.permission.BLUETOOTH_ADVERTISE \
  android.permission.BLUETOOTH_SCAN \
  android.permission.POST_NOTIFICATIONS
do
  if $ADB shell pm grant "$PKG" "$perm" 2>/dev/null; then
    echo "  granted: $perm"
  else
    echo "  skipped: $perm (系统未提供或不支持预授权)"
  fi
done
# 让系统在后台不冻结本 App，保证息屏后仍能收到媒体键
$ADB shell dumpsys deviceidle whitelist +"$PKG" >/dev/null 2>&1 && echo "  电池优化白名单: 已加入" || echo "  电池优化白名单: 添加失败，请手动设置"

echo "=== 5/5 启动桥接服务 ==="
$ADB shell am start-foreground-service -n "$PKG/.BridgeService" -a "$PKG.START" \
  && echo "  前台服务已启动" || echo "  启动失败，请手动打开 App 点「启动桥接服务」"

echo
echo "完成。查看日志: $ADB logcat -s PageTurnerBridge:I MediaKeyPreempt:I PageKeyReceiver:I"
echo "手机端 App 打开后即可测试「最近媒体键」是否被抢占。"
