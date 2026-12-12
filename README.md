# 息屏翻页 / PageTurner（realme GT Neo5 → 掌阅 Smart X）

把手机变成**经典蓝牙 HID 键盘（`neo5`）**，用两种方式遥控掌阅 Smart X 翻页：

- **v1.0 息屏手势模式**：锁屏**单指**画 `<` / `>` → 系统注入媒体键 → App 捕获 → HID 报告 → 掌阅翻页。**黑屏操作，最省电。**
- **v2.0 触控翻页模式**：全屏纯黑界面、左右大箭头，**整屏任意位置点按或滑动**翻页，横竖屏自适应，可设不锁屏 / 延迟锁屏。

**不需要华为开发者账号、不需要手表 App、不需要 root、不依赖第三方 SDK。** 华为手表那套旧方案已废弃，保留在 `watch-app/` 备查。

> ⚠️ **手势分工（realme 官方）**：息屏手势里 **单指**画 `<` / `>` = 上一首/下一首（我们要用的）；**双指**画 `‖` = 暂停/播放（不要用）。中文摘要"双指同时画║…画＜或＞…"中，"双指"只修饰画 ║，不修饰画 < >。

> 🔑 **关键结论**：掌阅 Smart X **只认经典蓝牙 HID**（配对名是手机的 `neo5`），不认 BLE HID，因此采用经典蓝牙 HID（`BluetoothHidDevice`）。使用前需在系统里**停用陶海理遥控助手**释放 HID 通道（不卸载，随时可恢复）。

> ✅ **真机状态（realme GT Neo5 + 掌阅 Smart X，2026-12-12 验证通过）**：
> - v1.0：息屏静音会话投键 → 自动重连 → `sendReport ok=true device=Smart X`。
> - v2.0：整屏点按/滑动 → HID 翻页，横屏竖屏四种操作全部 `sendReport ok=true device=Smart X`。
> - v2.1：修复时长记忆（SharedPreferences）、闲置计时（每次翻页重置）、保亮加固（FLAG_KEEP_SCREEN_ON + WakeLock），三项均已真机验证；APK 86KB。

## 两种模式

| 模式 | 操作 | 省电 | 适用 |
|---|---|---|---|
| **息屏手势**（v1.0） | 锁屏单指画 `<` / `>` | ★★★ 黑屏最省电 | 长时间阅读、追求续航 |
| **触控翻页**（v2.0） | 全屏点按左右半屏 / 左右滑动 | ★★ 屏幕常亮但纯黑 + 暗灰大箭头 | 不想记手势、要直观大箭头 |

触控模式界面**只有左右两个大箭头**（各占半屏、按屏幕尺寸自适应缩放），无任何按钮。操控范围：**整块屏幕任意位置**都能点按（按**手指按下的半屏**决定上一页/下一页）或横向滑动（左滑下一页、右滑上一页）。退出按系统返回键。

> 💡 **设计理念：盲操而不误触**。眼睛盯着电纸书、不看手机，靠"左半=上一页、右半=下一页"的肌肉记忆翻页。因此屏幕上**只有左右两个大箭头、没有任何可误触的控件**，左右分区清晰准确（按按下位置判定，手指微滑也不会按错边）。只考虑正常阅读场景，不堆砌多指/手掌/冷却等冗余逻辑。

## 核心原理与省电

- realme UI 息屏手势"音乐控制"由**低功耗协处理器 + 接近传感器**监听，本身为低功耗设计，产生 `KEYCODE_MEDIA_PREVIOUS/NEXT`。
- Android 8+ 只把媒体键投给"当前正在播放音频的 MediaSession"。因此 App 在**熄屏时**持有一个静音音轨并置为 PLAYING（此时屏幕黑、看不到任何卡片），系统才会把切歌键投给我们；**亮屏立即释放并恢复空闲**，媒体中心始终干净。详见 `docs/DEPLOY.md`。
- 收到媒体键后只发一个经典蓝牙 HID 报告（微安级功耗）；相比在遥控助手 App 里亮屏点按，省掉了 AMOLED 亮屏的主要耗电。
- 掌阅空闲约 2 分钟会断开 HID 链路省电；本 App 发送前若发现断开会**自动重连**（已实测）。
- 触控模式用 `FLAG_KEEP_SCREEN_ON` + `SCREEN_BRIGHT_WAKE_LOCK` 双保险保亮（兼容 ColorOS 等省电策略）；**延迟锁屏按"闲置"计时**——每次翻页都会重置倒计时，最后一次操作后过 X 分钟才允许锁屏，退出即释放无泄漏；时长选择会记忆，重开 App 自动恢复。
- 纯黑背景 + 暗灰箭头 + 无涟漪高亮，最小化管理 OLED 发光像素。

## 能做什么 / 不能做什么

| 能力 | 状态 | 说明 |
|---|---|---|
| 息屏**单指**画 `<` / `>` 翻页 | ✅ | 需开启 realme 息屏手势"音乐控制" |
| 触控模式：点按 / 滑动翻页 | ✅ | 整屏任意位置，横竖屏均可 |
| 触控模式：自定义不锁屏 / 5~60 分钟 | ✅ | 主界面选择，退出即恢复系统锁屏 |
| 掌阅 Smart X 翻页 | ✅ | 经典蓝牙 HID（neo5），PageUp/Down 0x4B/0x4E，空闲自动重连 |
| 完全不耗电 | ❌ | 低功耗协处理器 / 静音音轨仍有微小电流，但远小于亮屏 |
| 真抬腕/转腕手势 | ❌ | 手表系统不开放传感器权限；见 `docs/LEGACY-watch.md` |

## 项目结构

```
gt-runner-page-turner/
├── CHANGELOG.md                    # 版本变更记录
├── archive/v1.0/                   # v1.0 源码快照（准备发布 GitHub）
├── phone-app/                      # ★ 当前方案（Android Studio 打开）
│   ├── app/src/main/java/com/example/pageturner/
│   │   ├── MediaKeyPreempt.java    # 熄屏静音会话 + 媒体键捕获（亮屏恢复干净）
│   │   ├── MediaKeys.java          # KeyEvent 提取与分类
│   │   ├── PageKeyReceiver.java    # 媒体键兜底接收（部分 ROM 走这条路）
│   │   ├── BridgeService.java      # 媒体键 / 触控 → 经典 HID 翻页
│   │   ├── ClassicHidPageTurner.java # ★ 经典蓝牙 HID（复刻陶海理描述符 + 自动重连）
│   │   ├── ClassicHidProbe.java    # 诊断探针（验证 HID 通道是否被占用）
│   │   ├── TouchPageActivity.java  # ★ v2.0 全屏触控翻页（点按 + 滑动 + WakeLock）
│   │   ├── ArrowView.java          # ★ v2.0 自适应大箭头（按半屏尺寸绘制）
│   │   └── MainActivity.java       # 控制面板 + 模式切换 + 状态显示
│   └── app/src/main/res/layout/
│       ├── activity_main.xml       # 主界面（模式切换 / 超时选择）
│       └── activity_touch_page.xml # 全屏纯黑触控界面
├── watch-app/                      # 旧方案（华为手表，已废弃，保留备查）
├── docs/
│   ├── DEPLOY.md                   # 部署 + 真机验证（必读）
│   ├── LEGACY-watch.md             # 旧手表方案存档说明
│   └── screenshots/                # 触控界面横竖屏截图
└── tools/
    ├── build-apk-manual.sh         # 手动构建 APK（绕开本机 AGP 沙箱限制）
    └── adb.sh                      # 无线调试连接助手
```

## 快速开始

1. 构建：本机用 `bash tools/build-apk-manual.sh`（APK 约 86KB，versionName 由 build.gradle 注入，当前 2.1/code 3）；其他机器可用 Android Studio 打开 `phone-app/`。AGP 在本机因沙箱屏蔽 `utime` 不可用，详见 DEPLOY.md。
2. 安装到 GT Neo5，允许蓝牙和通知权限。
3. **先停用陶海理遥控助手**（设置→应用→停用），释放经典 HID 通道；要恢复时再启用即可。
4. **改成你自己的掌阅 MAC 地址**：打开 `ClassicHidPageTurner.java`，把 `READER_ADDRESS` 常量改成你掌阅的蓝牙 MAC 地址（在手机"已配对蓝牙设备"里可查；作者环境为 `B8:C3:BF:A2:D1:3A`，公开发布仅为示例）。
5. 在掌阅里连接手机 `neo5`（经典蓝牙）。

**用息屏手势**：主界面点「启动桥接服务」→ 锁屏单指画 `<`/`>` → 掌阅翻页。

**用触控翻页**：主界面切到「触控翻页」→ 选超时（不锁屏 / 5~60 分钟）→ 点「进入触控翻页」→ 整屏点按或左右滑动翻页 → 按系统返回键退出。

完整步骤和排错见 [docs/DEPLOY.md](docs/DEPLOY.md)。

## 技术栈

- 手机：Android minSdk 26 / targetSdk 34，纯 Java，**零第三方依赖**（无 androidx / kotlin，全部原生 API）。
- 媒体键：熄屏静音会话（MediaSession + 静音音轨）使系统投键，亮屏恢复空闲；旧的无会话版本备份在 `tools/MediaKeyPreempt.nosession-backup.java.txt`，最初的假播放版本在 `tools/MediaKeyPreempt.session-backup.java.txt`。
- HID：经典蓝牙 HID（BR/EDR `BluetoothHidDevice`），描述符复刻陶海理（Report ID 2 键盘 / 3 消费电子），PageUp/PageDown (0x4B/0x4E)，空闲自动重连。
- 触控：全屏 `OnTouchListener` 统一处理点按/滑动；`ArrowView` 自绘箭头按半屏自适应；`FLAG_KEEP_SCREEN_ON` + `SCREEN_BRIGHT_WAKE_LOCK` 双保险，闲置倒计时每次触摸重置；时长用 `SharedPreferences` 记忆。
- 注意：Android 同一时刻只允许一个 App 注册经典 HID，故需停用陶海理遥控助手。
- 本机构建：`tools/build-apk-manual.sh`（aapt2 → javac → d8 → zipalign → apksigner，绕开 AGP，版本号从 build.gradle 注入）。

## 开源许可

本项目自有代码：MIT
第三方代码：`phone-app/lib/`（旧方案遗留，未打包进 APK）源自 [kshoji/BLE-HID-Peripheral-for-Android](https://github.com/kshoji/BLE-HID-Peripheral-for-Android)，Apache-2.0；`watch-app/.../wearengine.js` 源自华为官方示例，Apache-2.0（旧方案，未使用）。
