# Sen battery

Minimal Samsung One UI-style battery widget for **Sennheiser MOMENTUM True Wireless 3** (Android 8.0+).

## Features
- Circular battery ring widget synced with Samsung One UI light/dark colors for **Left**, **Right**, and **Case** (shows `-` when disconnected).
- Automatic built-in background checks every **10 minutes** only while earbuds are connected (zero periodic wakeups when disconnected, no persistent background notification).
- Low-battery notification alert when any component drops below the configured threshold (default `30%`, adjustable `1%–100%`).
- Pure 2-color (`#000000` / `#FFFFFF`) minimal English app UI with quick **Widget** pin and **Minimize (`—`)** controls.

## Install & Use
1. Download `Sen-battery.apk` from [GitHub Releases](https://github.com/v1ctor2310/batterystatus_sennheiser/releases) and install it.
2. Pair your MOMENTUM TW3 in phone Bluetooth settings, then open **Sen battery → Select**, allow **Nearby devices** and **Notifications**, and choose your TW3.
3. Tap **Widget** (or long-press your Samsung home screen → **Widgets → Sen battery**) to add the circular battery widget.

> Note for Samsung One UI: If One UI restricts background wakeups, set **Settings → Apps → Sen battery → Battery → Unrestricted**. Requires MTW3 firmware **2.11.26+** for GAIA v3 over RFCOMM.

## Build & Test
```sh
./scripts/test-policy.sh
./scripts/test-gaia.sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
```
