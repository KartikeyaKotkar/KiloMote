# Remora

An ultra-lightweight (**80 KB** APK / **155 KB** AAB), zero-dependency Android remote for LG webOS TVs. Built on the raw Android SDK with a custom RFC 6455 WebSocket client (`MiniWebSocket`) and Material 3 Expressive styling.

## Screenshots

| D-pad · Dark theme | Touchpad · Light theme |
| :---: | :---: |
| [<img src="docs/screenshots/dpad.png" width="240" alt="Remora’s directional pad between the volume and brightness sliders">](docs/screenshots/dpad.png) | [<img src="docs/screenshots/touchpad.png" width="240" alt="Remora’s circular touchpad with swipe and tap controls">](docs/screenshots/touchpad.png) |

## Highlights

- **80 KB Release APK**: Zero external runtime libraries (`OkHttp`, `AppCompat`, `Billing`, and `AndroidX` omitted on `main`).
- **Low-Latency Networking**: `TCP_NODELAY`, `IPTOS_LOWDELAY`, lock-free WebSocket frame masking, warm pointer session, and Wi-Fi/Ethernet network binding.
- **Full webOS Support**: Compatible with legacy webOS and webOS 25/26 pairing prompts, plus Wake-on-LAN and Multi-TV switching.
- **One-Handed Ergonomic UI**: Thumb-zone layout with `280 dp` circular D-Pad / Touchpad, live `VOL` and `BRT`/`CH` sliders, connected M3 Expressive pill groups, and a `4×2` tools grid (`123`, `TV Settings`, `Media`, `Colors`, `Picture`, `Sound`, `Audio`, `Msg TV`).
- **Android-Native Extras**:
  - **Quick Settings Tile** (`RemoraTileService`) to toggle TV Power/WoL from the notification shade.
  - **Hardware Volume Keys** control TV volume while the app is open.
  - **Live Foreground App & Volume** shown in real time.
  - **Audio Output Switcher** (`TV Speaker`, `HDMI ARC`, `Optical`, `Bluetooth`, `Headphones`).
  - **Send Message to TV** (`createToast`) and **Share URL to TV** (`ACTION_SEND`).
  - **Home Screen Widgets** for Power, Screen Off, and App Shortcuts.
- **Themes**: True Black AMOLED Dark and Light themes with Android 12+ dynamic wallpaper accent.

## Branches

- **`main`** *(default)*: Ultra-lightweight pure Android SDK implementation (~80 KB APK).
- **`compose-m3`**: Jetpack Compose Material 3 Expressive (`MaterialExpressiveTheme`) implementation (~1.3 MB APK).

## Build

Requires JDK 17+ and Android SDK (compileSdk 36, minSdk 26).

```bash
# Run unit tests
./gradlew testDebugUnitTest

# Build release APK
./gradlew assembleRelease

# Build signed Play Store App Bundle (uses debug signing if KEYSTORE_PATH is unset)
KEYSTORE_PATH=release.keystore \
KEYSTORE_PASSWORD=... \
KEY_ALIAS=... \
KEY_PASSWORD=... \
./gradlew bundleRelease
```

## Privacy

Remora communicates exclusively over your local Wi-Fi network with your TV. No analytics, accounts, ads, or external servers are used. See [docs/privacy.html](docs/privacy.html).
