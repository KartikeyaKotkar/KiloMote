# <img src="docs/kilomote-logo.svg" width="44" height="44" alt=""> KiloMote: Remote for LG TV

KiloMote is a lightweight Android remote for LG webOS TVs. The release APK on `main` measures about **74 KiB**. Navigate by touch or D-pad, adjust volume with the phone’s hardware keys, and switch between saved TVs. Requires Android 8.0 or later.

## Screenshots

| D-pad · Dark theme | Touchpad · Light theme |
| :---: | :---: |
| [<img src="docs/screenshots/dpad.png" width="240" alt="KiloMote’s directional pad between the volume and brightness sliders">](docs/screenshots/dpad.png) | [<img src="docs/screenshots/touchpad.png" width="240" alt="KiloMote’s circular touchpad with swipe and tap controls">](docs/screenshots/touchpad.png) |

[View the redesigned remote preview](docs/remote-preview.png)


## Pair your first TV

1. Turn on the TV and connect your phone to the same local network. The TV can use Wi-Fi or Ethernet.
2. Open KiloMote and tap your TV in the discovery list. If it does not appear, tap **Enter IP** and use the address shown in the TV’s network settings.
3. Accept the pairing prompt on the TV, then give it a name on your phone.

To pair another set, open **Settings → Saved TVs → Add a TV**. Tap the TV name at the top of the remote to switch sets.

## Use the remote

| Control | What it does |
| --- | --- |
| D-pad, **OK**, **Pad** | Tap a direction or hold to repeat. Select with **OK**. Choose **Pad** to move the pointer by swiping and click by tapping. |
| **VOL**, **BRT** | Tap the upper or lower half to step, or drag to set a level. Settings can replace brightness with channel buttons. |
| **Picture**, **Sound**, **Audio** | Choose a picture mode, sound profile, or sound output in the TV’s own settings using the remote D-pad. |
| **123**, **Media**, **Colors** | Open number keys, playback controls, or the four color keys. |
| **Type**, **Msg TV** | Type into a focused TV text field or display a message on screen. |
| App shortcuts | Choose up to eight TV apps in Settings for one-tap launch. |

The Android share menu can send a web link to the TV. Home-screen widgets provide power, screen-off, and app shortcuts. The Quick Settings tile controls power. For Wake-on-LAN, the TV must support network wake and KiloMote needs its MAC address, editable under **Settings → Saved TVs**.

KiloMote stores pairing details on your phone and communicates with your TV over the local network. [Privacy policy](docs/privacy.html)

## Build and test

Install JDK 17 or later and Android SDK Platform 36. From the repository root, run:

```sh
./gradlew testDebugUnitTest assembleDebug
```

The installable debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. With an Android device connected and USB debugging enabled, run `./gradlew installDebug`.

For a release APK and Android App Bundle, run `./gradlew assembleRelease bundleRelease`. To sign with your release key, set `KEYSTORE_PATH` to the absolute keystore path and supply `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` through your environment. With `KEYSTORE_PATH` unset, the build uses the debug key.

## Source

The `main` branch uses Android platform views and a Kotlin WebSocket client. The alternate implementation uses Jetpack Compose Material 3. [Compose branch](../../tree/compose-m3)

- [UI](app/src/main/java/com/kilomote/tv/ui) contains the remote, discovery, settings, and saved-TV screens.
- [Networking](app/src/main/java/com/kilomote/tv/net) handles discovery, pairing, commands, and live TV state.
- [Protocol tests](app/src/test/java/com/kilomote/tv/net) cover WebSocket framing and remote command state.
- [Android CI](.github/workflows/ci.yml) defines the test, packaging, and tagged-release steps.
