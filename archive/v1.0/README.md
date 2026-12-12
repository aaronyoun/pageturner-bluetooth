# 息屏手势翻页桥接（realme GT Neo5 → 掌阅 Smart X）

手机息屏（黑屏）时**单指**画 `<` / `>` 手势 → 系统注入媒体键 → 本 App 的媒体键接收器捕获 → 手机伪装成**经典蓝牙 HID 键盘（neo5）** → 掌阅 Smart X 翻页。

**不需要华为开发者账号、不需要手表 App、不需要 root、不伪装媒体播放。** 手表那套旧方案已保留在 `watch-app/`，但手机端已不再依赖它。

> ⚠️ **手势分工（realme 官方）**：**单指**画 `<` / `>` = 上一首/下一首（我们要用的）；**双指**画 `‖` = 暂停/播放（不要用）。系统设置里的中文摘要"双指同时画║…画＜或＞…"中，"双指"只修饰画 ║，不修饰画 < >。

> 🔑 **关键结论（2026-12-12）**：掌阅 Smart X **只认经典蓝牙 HID**（配对名是手机的 `neo5`），不认 BLE HID。因此方案已从 BLE HID 全面改为经典蓝牙 HID（`BluetoothHidDevice`）。使用前需在系统里**停用陶海理遥控助手**释放 HID 通道（不卸载，随时可恢复）。

**2026-12-12 真机状态**：经典蓝牙 HID 注册、掌阅精准识别（`B8:C3:BF:A2:D1:3A Smart X`）、空闲自动重连、媒体键→翻页键报告发送（`ok=true`）全部在 realme GT Neo5 + 掌阅 Smart X 上验证通过。**仅剩真人单指手势最终确认**（adb 无法注入黑屏手势，SELinux 限制）。

## 核心原理与省电

- realme UI 的息屏手势"音乐控制"（单指画 `<` / `>` 切歌）由**低功耗协处理器 + 接近传感器**监听，本身就为低功耗设计。
- 该系统手势会生成 `KEYCODE_MEDIA_PREVIOUS` / `KEYCODE_MEDIA_NEXT`。我们把 App 的广播接收器注册为系统媒体键接收器（`registerMediaButtonEventReceiver`），媒体键直接送到本 App——**不创建假 MediaSession、不设"正在播放"、不占音频焦点**，媒体中心完全干净。
- 收到媒体键后只发一个经典蓝牙 HID 报告（微安级功耗）。相比亮屏在遥控助手里点按，**省掉了 AMOLED 高刷屏点亮几秒的主要耗电**。
- 掌阅空闲约 2 分钟会断开 HID 链路省电；本 App 在发送前若发现断开会**自动重连**掌阅（已实测生效）。

## 能做什么 / 不能做什么

| 能力 | 状态 | 说明 |
|---|---|---|
| 息屏**单指**画 `<` / `>` 翻页 | ✅ | 依赖 realme 息屏手势"音乐控制"已开启 |
| 亮屏时媒体键翻页 | ✅ | 蓝牙耳机上一曲/下一曲也能触发 |
| 掌阅 Smart X 翻页 | ✅ | 经典蓝牙 HID（neo5），PageUp/Down 0x4B/0x4E，空闲自动重连 |
| 完全不耗电 | ❌ | 低功耗协处理器仍有一点电流，但远小于亮屏 |
| 真抬腕/转腕手势 | ❌ | 手表系统不开放传感器权限；见 `docs/LEGACY-watch.md` |

> ✅ **全链路已真机验证**：媒体键 → `page command` → 自动重连 → `sendReport press code=0x4e/0x4b ok=true device=Smart X` 全部通过；媒体中心无假"正在播放"条目。剩下的是**真人单指手势 + 在掌阅上看书实测翻页**。详见 `docs/DEPLOY.md`。

## 项目结构

```
gt-runner-page-turner/
├── phone-app/                      # ★ 当前方案（Android Studio 打开）
│   ├── app/src/main/java/com/example/pageturner/
│   │   ├── MediaKeyPreempt.java    # 注册媒体键接收器（无假 MediaSession）
│   │   ├── MediaKeys.java          # KeyEvent 提取与分类
│   │   ├── PageKeyReceiver.java    # 媒体键兜底接收（部分 ROM 走这条路）
│   │   ├── BridgeService.java      # 媒体键 → 经典 HID 翻页
│   │   ├── ClassicHidPageTurner.java # ★ 经典蓝牙 HID（复刻陶海理描述符 + 自动重连）
│   │   ├── ClassicHidProbe.java    # 诊断探针（验证 HID 通道是否被占用）
│   │   └── MainActivity.java       # 控制面板 + 媒体键/HID 状态实时显示
│   └── lib/                        # BLE HID 库（旧方案，现不再使用，保留备查）
├── watch-app/                      # 旧方案（华为手表，已不再使用，保留备查）
└── docs/
    ├── DEPLOY.md                   # 新方案部署 + 真机验证（必读）
    └── LEGACY-watch.md             # 旧手表方案存档说明
```

## 快速开始

1. 本机（Linux 沙箱）用 `bash tools/build-apk-manual.sh` 构建；其他机器可用 Android Studio 打开 `phone-app/`。AGP 在本机因沙箱屏蔽 `utime` 不可用，详见 DEPLOY.md。
2. 安装到 GT Neo5，允许蓝牙和通知权限，点"启动桥接服务"。
3. **先停用陶海理遥控助手**（设置→应用→停用），释放经典 HID 通道；要恢复时再启用即可。
4. 启动服务，确认首页"经典蓝牙 HID"显示 **掌阅已连接**（或先在掌阅里连接手机 `neo5`）。
5. 打开一本书，锁屏**单指**画 `<` / `>` 翻页；首页"最近媒体键"应变成 `MEDIA_NEXT` / `MEDIA_PREV`。
6. 不翻页就点"按键模式"切换到音量键模式再试。

完整步骤和排错见 [docs/DEPLOY.md](docs/DEPLOY.md)。

## 技术栈

- 手机：Android minSdk 26 / targetSdk 34，Java 17，AGP 8.5.2 + Gradle 8.7
- 媒体键：`registerMediaButtonEventReceiver` + `ACTION_MEDIA_BUTTON` 广播接收（无假 MediaSession、不显示"正在播放"）
- 旧版假 MediaSession 实现备份在 `tools/MediaKeyPreempt.session-backup.java.txt`
- HID：**经典蓝牙 HID（BR/EDR `BluetoothHidDevice`）**，描述符复刻陶海理遥控助手（Report ID 2 键盘 / 3 消费电子）；PageUp/PageDown (0x4B/0x4E) 或 Consumer Volume (0xE9/0xEA)；空闲自动重连
- 注意：Android 同一时刻只允许一个 App 注册经典 HID，故需停用陶海理遥控助手
- 无第三方 SDK 依赖（仅 androidx.annotation 编译期注解）
- 本机构建：`tools/build-apk-manual.sh`（aapt2 → javac → d8 → zipalign → apksigner，绕开 AGP）

## 开源许可

本项目自有代码：MIT
第三方代码：`phone-app/lib/` 源自 [kshoji/BLE-HID-Peripheral-for-Android](https://github.com/kshoji/BLE-HID-Peripheral-for-Android)，Apache-2.0；`watch-app/.../wearengine.js` 源自华为官方示例，Apache-2.0（旧方案，未使用）。
