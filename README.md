# 📍 Mirage

[![Build](https://github.com/not-a-cupcake/Mirage/actions/workflows/build.yml/badge.svg)](https://github.com/not-a-cupcake/Mirage/actions/workflows/build.yml)
[![Android 12+](https://img.shields.io/badge/Android-12%2B-3DDC84?logo=android&logoColor=white)](https://developer.android.com/about/versions/12)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Material You](https://img.shields.io/badge/Material%20You-Dynamic%20Color-6750A4?logo=materialdesign&logoColor=white)](https://m3.material.io/)
[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-blue.svg)](LICENSE)

**Mirage** is an open-source **Material You GPS & mock location spoofer for Android 12+**. Pick any point on the map and make your device believe that is where you are — no API keys, no accounts, no root.

> [!WARNING]
> Mirage is intended for development, testing and privacy experiments on devices you own. Using it to cheat or deceive third-party services may violate their terms and the law. Read the [Disclaimer](#-disclaimer) first.

## ✨ Features

- 🗺️ **OpenStreetMap without API keys** — the map is built on free OpenStreetMap tiles. Nothing to sign up for, no tokens to configure, no bill at the end of the month.
- 🎨 **Native Material You Dynamic Color** — written in Kotlin with Jetpack Compose, the whole interface is tinted from your wallpaper's palette and follows the system light/dark theme automatically.
- 🔀 **Dual-channel spoofing** — the fake position is delivered through two channels at once: the device's GPS provider and Android's mock location service. Apps that rely on either channel see the same, consistent coordinates.
- 🍦 **Modern Android only** — targets Android 12 (API 31) and newer, so the codebase stays lean with no legacy compatibility layers.
- 🔓 **Truly open source** — GPLv3-licensed, with a debug APK built in the open on every push to `main`.

## 📱 Requirements

- A device running **Android 12 (API 31) or newer**

## 📥 Installation

### Step 1 — Download the APK

1. Open the [**Releases**](https://github.com/not-a-cupcake/Mirage/releases/latest) page.
2. Find the latest release and expand **Assets**.
3. Download the APK file (for example `app-debug.apk`).

> [!TIP]
> Every push to `main` also produces a fresh debug APK. You can grab it from [Actions → Build → Artifacts](https://github.com/not-a-cupcake/Mirage/actions/workflows/build.yml) if you want the latest unreleased build (downloading artifacts requires a GitHub account).

### Step 2 — Install the APK

1. Open the downloaded APK from your browser's download list or a file manager.
2. If prompted, allow **Install unknown apps** for the app that opened the file.
3. Tap **Install**, then open **Mirage**.

### Step 3 — Enable Developer options

Skip this step if **Developer options** is already visible in your settings.

1. Open **Settings → About phone**.
2. Find **Build number** and tap it **7 times** in a row.
3. Enter your lock-screen PIN or pattern when asked. You will see the *"You are now a developer!"* message.

### Step 4 — Select Mirage as the mock location app

1. Open **Settings → System → Developer options**. On some devices it lives under **Settings → Additional settings** or directly under **Settings → Developer options** instead.
2. Make sure Developer options are switched **on**.
3. Scroll to the **Location** section and tap **Select mock location app**.
4. Pick **Mirage** from the list.

That's it — Mirage is now allowed to feed mock locations to the system. Launch the app, drop a pin anywhere, and other apps will see that position.

## 🛠️ Building from source

You will need **JDK 17** and the **Android SDK** with **Platform 36** installed (Android Studio takes care of both).

```bash
git clone https://github.com/not-a-cupcake/Mirage.git
cd Mirage
./gradlew assembleDebug
```

The APK will appear at `app/build/outputs/apk/debug/app-debug.apk`.

The same build runs automatically on every push to `main` via [`.github/workflows/build.yml`](.github/workflows/build.yml): Java 17 (Temurin) is set up, `./gradlew assembleDebug` runs, and the resulting APK is uploaded as a workflow artifact.

## 🤝 Contributing

Bug reports, feature requests and pull requests are welcome. Please open an [issue](https://github.com/not-a-cupcake/Mirage/issues) first for larger changes so the approach can be discussed.

## ⚠️ Disclaimer

- Mirage is provided for **educational and testing purposes only** — for example, to test location-aware apps during development or to protect your real location on a device you own.
- **Do not use Mirage to cheat** in games (such as Pokémon GO), to falsify attendance, delivery or fitness data, to bypass regional restrictions, or for any other fraudulent or illegal activity. Doing so may violate the terms of service of third-party apps and can lead to account bans.
- Many applications can detect mock locations. Mirage makes no promise that spoofed positions will go unnoticed.
- You are solely responsible for how you use this app. The authors and contributors assume **no liability** for any damage, loss, ban or legal consequence arising from the use or misuse of Mirage.
- By using Mirage you agree to comply with all applicable laws and with the terms of service of any third-party application.

## 📄 License

Mirage is free software released under the **[GNU General Public License v3.0](LICENSE)**. You are free to use, study, share and modify it under the terms of that license.
