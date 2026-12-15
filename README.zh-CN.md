# 小米充电宝工具 Android 版

[English](README.md)

通过 USB HID（USB Host / OTG）与小米充电宝通信的 Android 应用，移植自 Python 工具 [yomiel-s/xiaomi-powerbank-tools](https://github.com/yomiel-s/xiaomi-powerbank-tools)。

## 功能

- 设备信息：型号、序列号、充电状态
- 电池：电量、电压、电流、功率、温度、循环次数、健康度、激活状态、故障码
- 实时刷新：每 2 秒更新电池和电芯读数
- 每节电芯的电压、电流、温度
- 电芯编号，并解析生产日期和厂商代码
- 电芯型号与温度阈值
- 开启或关闭 Qi2.2 无线充电
- 发送原始十六进制帧，附带收发日志

## 下载

在 [Releases](https://github.com/freefrank/xiaomi-powerbank-android/releases) 下载 APK。

## 使用

1. 连续按 8 次充电宝按钮，进入数据传输模式。
2. 用 USB 线（OTG）把充电宝接到手机。
3. 打开应用，或在插入设备时弹出的"打开方式"里选本应用，然后允许 USB 访问。

手机需要支持 USB Host（OTG），系统版本 Android 8.0（API 26）及以上。

### 插上后手机没反应

充电宝插到手机上时，常常会自己当 USB 主机、把手机当成被充电的一方，这时手机看不到它。处理方法：

- **一键切主机**：在连接卡片里点"一键切主机"。需要 [Shizuku](https://shizuku.rikka.app/)（用无线调试启动即可，不用 root）或 root。第一次会弹 Shizuku 授权。切换后手机当主机，同时继续由充电宝供电；每次重新插拔后再点一次。
- **系统设置**：点"打开 USB 设置"，把"USB 控制方"改成"本设备"（部分系统没有这个选项）。部分系统还要先打开 OTG 开关。
- **电脑 adb**：`adb shell dumpsys usb set-port-roles port0 sink host`

## 支持的设备

应用匹配 USB 厂商 ID `0x2717`（小米）和 `0x1A86`（沁恒 WCH），可识别原项目中的型号 ID 1–14，包括 PB1067MI、P15、PB2045MI、PB2020、PB2067MI、P25、NPB1055R、AC1067、WPB1025S、WPB0525S、WPB1007ZX、WPB1025，另加 ID 16 WPB1026S（小米金沙江充电宝 10000）。

## 构建

```bash
./gradlew assembleDebug
```

需要 JDK 17+ 和 Android SDK platform 34，在 `local.properties` 中设置 `sdk.dir`。本地构建产物输出到 `%LOCALAPPDATA%/xiaomi-powerbank-android-build`（可用 `XPB_BUILD_DIR` 覆盖）；CI 使用默认的 `build/` 目录。

正式签名从环境变量 `XPB_KEYSTORE`、`XPB_KEYSTORE_PASSWORD`、`XPB_KEY_ALIAS`、`XPB_KEY_PASSWORD` 读取，或从仓库根目录的 `keystore.properties`（已被 git 忽略）读取 `storeFile`、`storePassword`、`keyAlias`、`keyPassword`。两者都没有时，release 包用 debug key 签名。

## 协议

- 帧格式：`HEAD(0xA5) + CMD + LEN + payload + CRC8`，填充到 32 字节
- CRC-8 多项式 `0x07`
- 无 HID report ID。应用优先写中断 OUT 端点，接口没有 OUT 端点时改用 `SET_REPORT` 控制传输。

实现见 [`Protocol.kt`](app/src/main/java/dev/xiaomipb/app/protocol/Protocol.kt) 和 [`Decoders.kt`](app/src/main/java/dev/xiaomipb/app/protocol/Decoders.kt)。

## 许可

MIT。协议实现来自 xiaomi-powerbank-tools（MIT，© Yomiel）。使用了 Shizuku API（Apache-2.0，© RikkaApps）。
