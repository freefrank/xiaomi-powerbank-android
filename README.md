# Xiaomi Power Bank Tool for Android

[简体中文](README.zh-CN.md)

An Android app that talks to Xiaomi power banks over USB HID (USB Host / OTG). It is a port of the Python tool [yomiel-s/xiaomi-powerbank-tools](https://github.com/yomiel-s/xiaomi-powerbank-tools).

## Features

- Device info: model, serial number, charging status
- Battery: level, voltage, current, power, temperature, cycle count, health, activation, fault codes
- Live refresh of battery and cell readings every 2 seconds
- Per-cell voltage, current and temperature
- Cell IDs with decoded production date and manufacturer code
- Cell model and temperature limits
- Turn Qi2.2 wireless charging on or off
- Send raw hex frames, with a TX/RX log

## Download

Get the APK from [Releases](https://github.com/freefrank/xiaomi-powerbank-android/releases).

## Usage

1. Press the power bank button 8 times in a row to enter data transfer mode.
2. Connect it to the phone with a USB cable (OTG).
3. Open the app, or pick it from the "open with" prompt that appears when the device is plugged in, and allow USB access.

The phone must support USB Host (OTG). Android 8.0 (API 26) or later.

### Nothing happens when plugged in

When plugged into a phone, the power bank often takes the USB host role and treats the phone as the device being charged, so the phone cannot see it. To fix it:

1. Turn on the system OTG switch, if the phone has one (some turn it off after a while).
2. Keep it plugged in, open the phone's USB connection settings and set "USB controlled by" to "This device".
3. If there is no such option, run this over adb from a computer:

   ```
   adb shell dumpsys usb set-port-roles port0 sink host
   ```

   The phone becomes the host and sees the power bank, while the power bank keeps charging it. Repeat after every replug.

## Supported devices

The app matches USB vendor IDs `0x2717` (Xiaomi) and `0x1A86` (WCH). Model IDs 1–14 from the original project are recognized, including PB1067MI, P15, PB2045MI, PB2020, PB2067MI, P25, NPB1055R, AC1067, WPB1025S, WPB0525S, WPB1007ZX and WPB1025, plus ID 16 (Xiaomi Jinshajiang power bank 10000).

## Build

```bash
./gradlew assembleDebug
```

Requires JDK 17+ and Android SDK platform 34. Set `sdk.dir` in `local.properties`. On a local machine the build output goes to `%LOCALAPPDATA%/xiaomi-powerbank-android-build` (override with `XPB_BUILD_DIR`); CI uses the default `build/` directory.

Release signing reads `XPB_KEYSTORE`, `XPB_KEYSTORE_PASSWORD`, `XPB_KEY_ALIAS` and `XPB_KEY_PASSWORD` from the environment, or `storeFile`, `storePassword`, `keyAlias` and `keyPassword` from `keystore.properties` in the repo root (ignored by git). Without either, release builds are signed with the debug key.

## Protocol

- Frame: `HEAD(0xA5) + CMD + LEN + payload + CRC8`, padded to 32 bytes
- CRC-8 polynomial `0x07`
- No HID report ID. The app writes to the interrupt OUT endpoint, or uses `SET_REPORT` if the interface has none.

See [`Protocol.kt`](app/src/main/java/dev/xiaomipb/app/protocol/Protocol.kt) and [`Decoders.kt`](app/src/main/java/dev/xiaomipb/app/protocol/Decoders.kt).

## License

MIT. The protocol implementation comes from xiaomi-powerbank-tools (MIT, © Yomiel).
