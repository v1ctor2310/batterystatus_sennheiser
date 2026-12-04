# Sen battery

Minimal Android battery widget and low-battery alert for **Sennheiser wireless earbuds** (Android 8.0+).

## Features
- Samsung-style circular battery ring widget for **Left**, **Right**, and **Case** with level-based ring colors (Green `>= 60%`, Blue `threshold–59%`, Orange `< threshold`, Red `<= 15%`) and `-` when disconnected.
- Automatic built-in background checks every **10 minutes** only while earbuds are connected (zero periodic wakeups when idle or Bluetooth is off, no persistent background notification).
- Low-battery notification alert when any component drops below your threshold (default `30%`, adjustable `1%–100%`).
- Pure 2-color (`#000000` / `#FFFFFF`) minimal English app UI with quick **Widget** pin and **Minimize (`—`)** controls.

## Supported Devices & Compatibility
- **Android:** Android 8.0+ (including Samsung One UI, Pixel, and standard launchers).
- **Earbuds:** Sennheiser GAIA v3 wireless earbuds over Bluetooth Classic RFCOMM, including **MOMENTUM True Wireless 3** (firmware `2.11.26+`), **MOMENTUM True Wireless 4**, **ACCENTUM True Wireless**, and **MOMENTUM Sport**.

## Install & Use
1. Download `Sen-battery.apk` from [GitHub Releases](https://github.com/v1ctor2310/batterystatus_sennheiser/releases) and install it.
2. Pair your Sennheiser wireless earbuds in phone Bluetooth settings, then open **Sen battery → Select**, allow **Nearby devices** and **Notifications**, and choose your earbuds.
3. Tap **Widget** (or long-press your home screen → **Widgets → Sen battery**) to add the circular battery widget.

> Note for Samsung One UI: To prevent One UI from sleeping the background receiver after long idle periods, set **Settings → Apps → Sen battery → Battery → Unrestricted**.

## Build & Test
```sh
./scripts/test-policy.sh
./scripts/test-gaia.sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
```
