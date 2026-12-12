# 部署与真机验证指南（息屏手势 + 触控翻页）

本方案**不需要**华为账号、开发者签名、手表 App、Wear Engine。

## v2.0 触控翻页模式（新增，真机已验证）

与主界面「息屏手势」并列的第二种模式：全屏纯黑、左右大箭头，**整屏任意位置可翻页**。

> 💡 **设计理念：盲操而不误触**。眼睛盯着电纸书、不看手机，靠「左半=上一页、右半=下一页」的肌肉记忆翻页。所以屏幕只有左右两个大箭头、没有任何按钮，左右分区按手指**按下位置**判定（微滑也不按错边）。专注正常阅读场景，不加多指/手掌/冷却等冗余逻辑。

**进入**：主界面把「翻页模式」切到「触控翻页」→ 在超时下拉里选「不锁屏 / 5 / 10 / 15 / 30 / 60 分钟」→ 点「进入触控翻页」。服务若未启动会自动拉起。

**操作**（横屏竖屏完全一样）：
- **点按**：点屏幕左半 → 上一页；点右半 → 下一页。
- **滑动**：向右滑 → 上一页；向左滑 → 下一页（滑动距离阈值 40dp）。
- **退出**：按系统返回键。界面上只有左右两个箭头，没有任何按钮；整块屏幕都是翻页热区，操控范围最大。
- 两个箭头为自绘粗线条（`ArrowView`），按各自半屏尺寸自适应缩放，**各占半个屏幕**、横竖屏都醒目。

**省电**：背景纯 `#000000`、箭头暗灰 `#4A4A4A`、无点击涟漪高亮、无多余按钮像素；沉浸式隐藏状态栏/导航栏；用 `FLAG_KEEP_SCREEN_ON` + `SCREEN_BRIGHT_WAKE_LOCK` 双保险保亮（兼容 ColorOS 省电策略）；
**锁屏计时按"闲置"算**：每次翻页（触摸）重置倒计时，**最后一次操作后**过所选分钟数才释放保亮、回到系统锁屏策略，退出时立即释放（无泄漏），全程无需 WRITE_SETTINGS 特殊权限。时长选择存 `SharedPreferences`，重开自动记忆。

**真机验证日志（realme GT Neo5，1080x2414 竖屏 / 2414x1080 横屏）**：四种操作在两个方向各测一遍，全部命中：

```
点右半   → TouchPage: page turn: NEXT → MEDIA_NEXT → sendReport 0x4e ok=true device=Smart X
点左半   → TouchPage: page turn: PREV → MEDIA_PREV → sendReport 0x4b ok=true device=Smart X
左滑     → page turn: NEXT → 0x4e ok=true
右滑     → page turn: PREV → 0x4b ok=true
（横屏重复以上四种，结果一致）
```

截图见 `docs/screenshots/touch-portrait.png` / `touch-landscape.png`。

**真机状态（realme GT Neo5 / RMX3708，2026-12-12 14:38 验证）：媒体键接收（息屏静音会话）、经典蓝牙 HID 注册、掌阅精准识别（`B8:C3:BF:A2:D1:3A`）、空闲自动重连、翻页报告发送（`sendReport ok=true device=Smart X`）全部通过。** 剩下的只有需要真人手指完成的黑屏手势和掌阅上看书实测。

> 🔑 **协议纠正**：掌阅 Smart X **只认经典蓝牙 HID**（配对名 `neo5`），不认 BLE HID。方案已全面改为经典蓝牙 HID（`BluetoothHidDevice`），描述符复刻陶海理遥控助手（已验证能在掌阅翻页）。Android 同一时刻只允许一个 App 注册 HID，所以**必须先停用陶海理遥控助手**。

> ⚠️ **手势分工（realme 官方确认）**：**单指**画 `<` / `>` = 上一首/下一首（本项目用这个）；**双指**画 `‖` = 暂停/播放。系统设置那句中文摘要"双指同时画║…画＜或＞…"里，"双指"只修饰画 ║，不修饰画 `<`/`>`。用双指画 `<`/`>` 反而不一定识别。

> 🔑 **媒体键接收的关键机制（2026-12-12 14:38 定论）**：Android 8+ 的切歌键只会发给"当前正在本地播放音频的活跃 MediaSession"。纯广播接收器 / `STATE_NONE` 的空会话都会被系统跳过——这就是之前"两种模式都毫无反应"的根因（此前 adb 直接发广播的验证绕过了系统分发，是假象）。最终方案：**息屏时** App 持有一条静音音轨并把会话设为 `STATE_PLAYING`，系统于是把切歌键投给我们；**亮屏时**立即停掉音轨、会话回到 `STATE_NONE/非活跃`，媒体中心保持干净。不设元数据、不占音频焦点，不弹 MediaStyle 通知。

---

## 第 0 步：前提确认

- [x] realme GT Neo5 黑屏手势总开关：**已开启**（`oplus_screen_off_gesture_state=1`）
- [x] 音乐控制开关：**已开启**（系统设置页确认 `checked=true`）
- [x] 蓝牙已开启，手机经典蓝牙名为 `neo5`
- [x] 陶海理遥控助手已**停用**（设置→应用→停用），释放经典 HID 通道（随时可重新启用）
- [x] 桥接服务已安装并运行，前台通知"息屏翻页运行中"

---

## 第 1 步：编译安装

**本机（Linux Mint 沙箱）无法用 Gradle/AGP 编译**：沙箱屏蔽 `utime/utimes` 系统调用，AGP 的 `packageDebugResources` 必然报 `EPERM`（与代码无关，JDK 17/21 的 `Files.copy(COPY_ATTRIBUTES)` 同样失败）。

因此使用绕开 AGP 的手动构建流水线：

```bash
cd gt-runner-page-turner
bash tools/build-apk-manual.sh        # 产出 /tmp/pt-build/manual/app-debug.apk (~2.3M)
tools/adb.sh install -r /tmp/pt-build/manual/app-debug.apk
tools/adb.sh shell am start -n com.example.pageturner/.MainActivity
```

流水线：aapt2 compile/link → javac → d8 → zip → zipalign → apksigner，签名固定用 `~/.android/debug.keystore`（避免覆盖安装时签名不一致）。

> 在有正常文件系统的机器上，Android Studio 打开 `phone-app/` 直接 Build APK 也可以。依赖仅 `androidx.annotation`（编译期注解），无第三方 SDK、无华为 Maven 仓库。

---

## 第 2 步：确认 realme 黑屏手势

系统设置首页搜索框输入"黑屏手势"→ 进入 `com.oplus.gesture/.custom.AllScreenOffGestureActivity`：

1. **黑屏手势**总开关：开启
2. **音乐控制**：开启 —— 摘要写明"息屏状态下双指同时画 ║ 暂停/播放曲目，画 ＜ 或 ＞ 切换曲目"
3. 切歌用**单指**画 `<` 或 `>`（轨迹要有一定长度和速度）；双指是画 ‖ 暂停/播放，别用错

> 注意：`画 ∧ → 录音`、`画 M → 小布助手`、`画 W → 便签` 目前均为**关闭**，不会干扰。

---

## 第 2.5 步：已完成的真机验证（无需重做）

```
logcat（经典蓝牙 HID 版本，2026-12-12 13:59 实测）:
  PageTurnerBridge: service created
  ClassicHidPageTurner: key mode = KEYBOARD
  ClassicHidPageTurner: paired reader found: B8:C3:BF:A2:D1:3A Smart X
  ClassicHidPageTurner: getProfileProxy returned true
  ClassicHidPageTurner: HID profile connected
  ClassicHidPageTurner: registerApp returned true
  ClassicHidPageTurner: onAppStatusChanged registered=true device=...D1:3A

  注入媒体键（等效于手势触发后的系统事件）:
  PageTurnerBridge: page command: MEDIA_NEXT → 下一页
  ClassicHidPageTurner: reader idle-disconnected, reconnecting B8:C3:BF:A2:D1:3A
  ClassicHidPageTurner: sendReport press code=0x4e ok=true device=B8:C3:BF:A2:D1:3A name=Smart X  ← PageDown
  PageTurnerBridge: page command: MEDIA_PREV → 上一页
  ClassicHidPageTurner: sendReport press code=0x4b ok=true device=B8:C3:BF:A2:D1:3A name=Smart X  ← PageUp

MediaKeyPreempt（息屏静音会话版本，14:38 实测）:
  screen receiver registered, initial screenOff=true
  silent AudioTrack started, state=1
  capture ENABLED (screen off, silent PLAYING)   ← 息屏成为媒体键接收者
  onMediaButtonEvent got media key: 87            ← input keyevent 走系统会话分发成功投到本 App
  → page command: MEDIA_NEXT → 下一页
  → sendReport press code=0x4e ok=true device=...D1:3A name=Smart X
  onMediaButtonEvent got media key: 88
  → page command: MEDIA_PREV → 上一页
  → sendReport press code=0x4b ok=true device=...D1:3A name=Smart X
```

要点：
- 空闲约 2 分钟掌阅会断开 HID 链路省电，App 在发送前**自动重连**（日志 `reader idle-disconnected, reconnecting` 已实测生效）。
- `onAppStatusChanged` 的 device 参数在本 ROM 不可靠（曾报告华为手表），故改用 `getConnectedDevices()` + 已知地址 `B8:C3:BF:A2:D1:3A` 精准识别掌阅。
- 底层触摸事件注入失败（shell 对 `/dev/input/event5` 无写权限，SELinux 限制），**真手势验证只能由你本人用手指完成**。

---

## 第 3 步：★ 独立验证媒体键抢占（关键，先做这步）

**目的：在碰掌阅之前，先确认息屏手势的媒体键真能被本 App 收到。**

1. 确认桥接服务在运行（通知栏有"息屏翻页运行中"）。
2. 按电源键锁屏 → 等屏幕完全熄灭 → **单指**在黑屏上画 `<` 或 `>`（轨迹要有一定长度和速度）。
3. 点亮屏幕回到 App（页面每 0.5 秒刷新）→ 看"最近媒体键"是否变成：
   - `MEDIA_NEXT → 下一页` 或 `MEDIA_PREV → 上一页` → **抢占成功**，继续第 4 步
   - 仍是"尚未收到" → 按下方排查

**抢占失败的排查顺序：**

| 现象 | 原因 | 处理 |
|---|---|---|
| 完全无反应 | 画 `<`/`>` 却用了**双指**（最常见） | 切歌是单指；双指是画 ‖ 暂停/播放 |
| 手势只亮屏不切歌 | 音乐控制开关被关 | 回第 2 步确认"音乐控制 = 开启" |
| 手势切了音乐 App 的歌 | 音乐 App 抢了媒体键接收器 | 杀掉音乐 App 再试；本 App 服务需保持前台 |
| 手势有效但 App 收不到 | 系统未把媒体键给第三方 | 见"兜底方案" |
| App 一会被系统杀 | 电池策略 | 设置 → 电池 → 本 App 设为"不受限制/允许后台运行" |

**抓实时日志（推荐，比看界面更准）：**

```bash
tools/adb.sh logcat -v time -s PageTurnerBridge:I MediaKeyPreempt:I PageKeyReceiver:I
```

画完手势后应立刻出现 `PageKeyReceiver: media key forwarded to service: 87/88` 和 `page command: ...`。

**兜底方案**（若真机确认 realme 不外包媒体键）：改用"息屏手势启动 App + 音量键翻页"或外接硬件翻页器，此时本项目的 HID 发送部分仍可复用。

---

## 第 4 步：连接掌阅 Smart X

1. **先在系统里停用陶海理遥控助手**（设置 → 应用 → 陶海理遥控助手 → 停用），释放经典蓝牙 HID 通道。Android 同一时刻只允许一个 App 注册 HID，不停用会导致我们注册失败（探针会报 `another app is registered`）。
2. 保持本 App 的桥接服务运行中（通知栏有"息屏翻页运行中"）。
3. 掌阅 Smart X → 设置 → 蓝牙 → 找到手机 **`neo5`**（手机本机经典蓝牙名，不是 PageTurner）→ 连接。手机里已有 `Smart X` 的配对记录（`B8:C3:BF:A2:D1:3A`），通常可直接重连。
   - 连接成功后 App 首页"经典蓝牙 HID"显示"掌阅已连接 ✓ (B8:C3:BF:A2:D1:3A)"。
   - 若之前用陶海理连过且异常：在掌阅上"忘记"neo5 后重新连接。
4. 打开一本书，锁屏，**单指**画 `<` / `>` 验证翻页。

**不翻页时按顺序试：**
1. 点 App 的"按键模式"切到**音量键**模式（掌阅不同固件映射不同；默认翻页键 PageUp/Down）。
2. 确认掌阅设置里"蓝牙翻页器 / 蓝牙键盘"已启用。
3. 抓日志确认键已发出：

```bash
adb logcat -s ClassicHidPageTurner:I PageTurnerBridge:I
```

预期看到：`page command: MEDIA_NEXT → 下一页` → `sendReport press code=0x4e ok=true device=B8:C3:BF:A2:D1:3A name=Smart X`。

---

## 第 5 步：验证链路一览

| 检查点 | 预期 |
|---|---|
| App 首页"最近媒体键" | 锁屏**单指**画手势后变为 MEDIA_NEXT / MEDIA_PREV |
| App 首页"经典蓝牙 HID" | `掌阅已连接 ✓ (B8:C3:BF:A2:D1:3A)` |
| 媒体中心 | 不再出现"翻页桥接 正在播放"卡片 |
| logcat `BridgeService` | `page command: MEDIA_NEXT → 下一页` |
| logcat `ClassicHidPageTurner` | `sendReport press code=0x4e ok=true device=... name=Smart X` |
| 掌阅 | 翻页 |
| 电量 | 息屏翻页几乎不额外耗电（屏幕不亮） |

---

## 常见问题

**Q：一定要保持 App 前台吗？**
A：不用。服务是前台服务，锁屏后在后台运行；但别把它从最近任务划掉，也别被电池策略冻结。

**Q：听歌时手势翻页会冲突吗？**
A：媒体键是独占的。听歌时媒体键可能被音乐 App 抢走。读书时通常不放音乐；若冲突，先暂停音乐。

**Q：为什么我画 `<` / `>` 没反应？**
A：先确认用的是**单指**——切歌是单指画 `<`/`>`，双指是画 ‖ 暂停/播放，用错手指不会切歌。再确认"音乐控制"开关已开、轨迹连贯有速度。

**Q：会不会有个"翻页桥接正在播放"的媒体卡片一直挂着？**
A：不会。App 只在**息屏时**短暂把会话设为播放态（你看不到屏幕），一旦**亮屏**立即恢复成 `STATE_NONE/非活跃`（`capture DISABLED`），媒体中心里没有我们的播放条目，也不占音频焦点、不发媒体通知。这是"既能收到切歌键、又不显示播放卡片"的唯一两全做法。历史实现备份：`tools/MediaKeyPreempt.session-backup.java.txt`（初版假播放）、`tools/MediaKeyPreempt.nosession-backup.java.txt`（纯接收器版，收不到键）、`tools/MediaKeyPreempt.clean-backup.java.txt`（干净会话版，收不到键）。

**Q：为什么我画的 `<` 翻到下一页？**
A：取决于 realme 对手势方向的映射和掌阅的按键映射。两个方向都试一次，必要时切换按键模式。

**Q：验证期间改过手机设置吗？**
A：曾临时把 `screen_off_timeout` 从 60000 调到 1800000 以便自动化操作，**已恢复为 60000（60 秒）**，无需你手动改回。

**Q：和陶海理的遥控助手冲突吗？怎么恢复它？**
A：两者都用**经典蓝牙 HID** 通道，Android 同一时刻只允许一个 App 注册 HID，所以必须**先停用陶海理**我们才能注册。恢复方法：设置 → 应用 → 陶海理遥控助手 → **启用**（本 App 只是停用它，没有卸载）。注意恢复陶海理前请先停止我们的桥接服务，否则它会注册失败。

**Q：为什么掌阅里搜不到 PageTurner？**
A：PageTurner 是早期 BLE HID 方案的名字，掌阅 Smart X 根本不扫 BLE HID。现在手机以经典蓝牙键盘 `neo5` 身份被掌阅连接，这是正确且唯一可行的通道。

**Q：翻几页停下来，过一会再翻就没反应？**
A：掌阅空闲约 2 分钟会断开 HID 链路省电。本 App 在下次发送前会自动重连（等约 1-2 秒），属正常现象；若仍不翻，靠近手机/掌阅后重试或点一次"按键模式"触发重连。

**Q：旧的手表方案还能用吗？**
A：源码保留在 `watch-app/` 和 `docs/LEGACY-watch.md`，但手机端已移除 Wear Engine 依赖，要恢复需重新加回那部分代码。
