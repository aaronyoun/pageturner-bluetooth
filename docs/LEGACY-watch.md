# 旧方案存档：华为 GT Runner 手表 → 手机 → 掌阅

本目录记录被"息屏手势方案"取代的旧链路，源码保留在 `watch-app/`，但 `phone-app/` 已移除对应依赖。**当前不建议使用。**

## 旧链路

```
手表 Lite Wearable JS App（左右滑动/触摸按钮）
  → Wear Engine P2P
  → 手机 BridgeService（旧版）
  → BLE HID 键盘
  → 掌阅 Smart X
```

## 为什么放弃

1. **读不到真手势**：`@system.sensor` 的 `ACCELEROMETER` 是系统权限，个人开发者拿不到；系统抬腕/翻腕手势无第三方监听 API。用户明确要求的"抬腕/转腕翻页"在这条链上无法实现。
2. **部署链太长**：需要华为开发者账号实名、Wear Engine 服务申请、debug 签名绑定手表 UDID、应用调测助手侧载，任一环节失败都会静默收不到消息。
3. **依赖手机常连运动健康**：链路依赖华为运动健康保持手表连接，稳定性受系统策略影响。
4. **新方案更省事**：GT Neo5 自带息屏手势能产生媒体键，手机本地就能完成抢占和 HID 翻页，不需要账号、签名和手表 App。

## 旧方案仍可参考的部分

- `watch-app/entry/src/main/js/MainAbility/pages/wearenginesdk/wearengine.js`：华为官方 Wear Engine JS SDK 文件，如果要恢复手表端可用它。
- 真抬腕/转腕的唯一可行路径：外接 ESP32-C3 + MPU6050（约 ¥30）固定到表带，直接伪装 BLE HID 键盘，完全绕开手表系统权限。固件可由 BLE HID 库改造。

## 恢复旧方案需要做的事

1. `phone-app/app/build.gradle` 重新加入 `implementation 'com.huawei.hms:wearengine:5.0.3.304'`。
2. `settings.gradle` 的 repositories 重新加入华为 Maven 仓库。
3. `AndroidManifest.xml` 恢复 `com.huawei.wearengine.permission.DEVICE_MANAGER`、`com.huawei.hms.client.appid` meta-data、华为 `<queries>`。
4. `BridgeService.java` 恢复手表 P2P 接收逻辑（旧版本见 git 历史或会话记录）。
5. 按旧版部署流程填手表端 `constants.js` 的手机包名与证书指纹。
