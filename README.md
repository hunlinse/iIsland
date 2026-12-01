# iIsland

[Русский](README.ru.md)

iIsland is an LSPosed module for Samsung One UI that adds an interactive island for ongoing activities. Play or pause music, control a timer, or switch between expanded activity cards from the status bar.

## Features

- Compact and expanded cards for media, timers, stopwatch and screen recording.
- iMotion transitions and swipe navigation between expanded cards.
- Optional liquid glass for the island and supported cards in the notification shade. Availability depends on the device and firmware.
- Landscape placement at the top center or beside the camera.

## Installation

This repository contains the source for **0.1.18-preview54**. The APK requires Android 15 (API 35) or later. Compatibility can vary with the Samsung One UI build.

1. Install the signed iIsland APK.
2. In LSPosed, enable iIsland for **System UI** (`com.android.systemui`). For supported app-closing animations, also select **One UI Home** (`com.sec.android.app.launcher`).
3. Reboot or restart System UI. If you enabled One UI Home, restart the launcher as well, or reboot.
4. Open iIsland to adjust the island's layout, animation and glass settings.

## Build from source

Open the project in Android Studio with JDK 17+ and Android SDK Platform 36 installed. From the project root, run:

```sh
./gradlew :app:assembleRelease
```

On Windows use `gradlew.bat :app:assembleRelease`. The unsigned APK is written to `app/build/outputs/apk/release/`. An update to an already installed iIsland requires a compatible signing key.

## Reporting an issue

Include your phone model, One UI build, steps to reproduce and the report from **System → Diagnostics** in iIsland.

## Credits and license

iIsland is maintained by [hunlinse mods](https://t.me/hunlinse). It is based on [Dynamic Island by sampple-korea](https://github.com/sampple-korea/dynamicisland) and retains the original [MIT license and copyright notice](LICENSE).
