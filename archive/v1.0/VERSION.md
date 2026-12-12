# 息屏翻页 v1.0（存档快照）

这是 v1.0 的**完整源码快照**，对应"息屏手势翻页"方案，已在本机 realme GT Neo5（RMX3708 / Android 15）+ 掌阅 Smart X 上真机验证通过。保留此快照用于回溯与 GitHub 发布；v2.0 的开发在主目录 `phone-app/` 继续进行。

## v1.0 功能

- **息屏手势翻页**：锁屏单指画 `<` / `>` → 手机以经典蓝牙 HID 键盘身份（`neo5`）向掌阅 Smart X 发送 PageUp/PageDown 翻页。
- **媒体键接收（关键机制）**：息屏时 App 持有一条静音音轨并把 MediaSession 设为 `STATE_PLAYING`，使 Android 8+ 把切歌键投给本 App；亮屏时立即恢复 `STATE_NONE`/非活跃，媒体中心保持干净、不显示"正在播放"卡片。不设元数据、不占音频焦点。
- **经典蓝牙 HID**：`BluetoothHidDevice` 复刻陶海理遥控助手的报告描述符（键盘 Report ID 2 + 消费电子 Report ID 3），掌阅兼容。
- **空闲自动重连**：掌阅约 2 分钟断链省电，App 发送前主动 `connect()` 重连。
- **按键模式切换**：翻页键（PageUp/Down）/ 音量键两种 HID 映射。
- 陶海理遥控助手只需**停用**（非卸载）即可让出 HID 通道，随时可恢复。

## 目录

```
v1.0/
├── phone-app/         完整 Android 源码（app + lib，无编译产物/本机路径）
├── docs/              部署与验证文档、旧手表方案存档
├── tools/             手动构建脚本、adb 脚本、三个历史版本 MediaKeyPreempt 备份
├── README.md          项目主说明（v1.0 时期原文，未改动）
└── VERSION.md         本文件
```

## 构建

见 `docs/DEPLOY.md`。本机沙箱屏蔽 `utime`，用 `tools/build-apk-manual.sh` 手动构建；普通环境可直接用 Android Studio 打开 `phone-app/` 构建。

## 凭据与隐私

- 不含任何账号/签名密钥；debug 签名由构建脚本本地生成。
- 掌阅蓝牙地址 `B8:C3:BF:A2:D1:3A` 硬编码于 `ClassicHidPageTurner.java`（发布前建议改为可配置）。
