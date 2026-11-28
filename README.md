# PaySpy

Personal Android app for one person on one phone. It records Google Wallet payments from their notifications, lets you add and edit transactions by hand, converts amounts with the National Bank of Ukraine (NBU) rate of the payment day, and shows card balances, free money and a monthly overview. UI language: Slovak. All data stays on the phone; the only network traffic is the NBU rate request.

Native Android, Kotlin + Jetpack Compose, one Gradle module `:app`, package `sk.payspy`. The design is in `docs/design/IMPLEMENTATION_DESIGN.md`; on-phone checks are in `docs/MANUAL_ACCEPTANCE.md`.

## Prerequisites

- JDK 17
- Android SDK with platform 35 (`compileSdk = 35`, `targetSdk = 35`); the phone needs Android 8.0 or newer (`minSdk = 26`)
- `local.properties` in the project root with `sdk.dir=<path to the Android SDK>` (not committed; Android Studio creates it)
- `adb` (Android platform-tools) on the PATH
- Gradle needs no install: use the wrapper `./gradlew` (Gradle 8.11.1)
- On the phone: Developer options and USB debugging enabled

## Build

```
./gradlew testDebugUnitTest assembleDebug     # unit tests + debug APK
./gradlew assembleRelease                     # release APK (see "Release signing")
```

Outputs:

| Build | Application id | APK |
|---|---|---|
| debug | `sk.payspy.debug` | `app/build/outputs/apk/debug/app-debug.apk` |
| release | `sk.payspy` | `app/build/outputs/apk/release/app-release.apk` (signed) or `app-release-unsigned.apk` (no `keystore.properties`) |

The debug build also accepts notifications from `com.android.shell`, which is what lets you simulate payments with adb. The release build reads only Google Wallet (`com.google.android.apps.walletnfcrel`).

## Install

```
adb devices                                                   # the phone must be listed
adb install -r app/build/outputs/apk/debug/app-debug.apk      # debug
adb install -r app/build/outputs/apk/release/app-release.apk  # release
```

`-r` keeps the app data. The debug and release builds have different application ids, so they are two separate apps with separate data.

## Granting notification access to a sideloaded APK

1. Open PaySpy, then the Nastavenia tab. "Prístup k notifikáciám" shows "Nepovolený".
2. Android 13 and newer block this setting for apps installed outside Google Play. Open system Settings > Apps > PaySpy > App info, tap the three-dot menu (top right) and choose "Povoliť obmedzené nastavenia" (Allow restricted settings). Confirm with your screen lock. (The menu item only appears after you have tried once to enable access.)
3. In PaySpy tap "Otvoriť nastavenia" (it opens the notification-access list), find PaySpy, switch it on and confirm.
4. Go back to PaySpy: the status shows "Povolený ✓".
5. Recommended: in the same Settings screen, open the Batéria section and exclude PaySpy from battery optimisation, so the system does not stop payment capture.

Alternative from a computer (debug build shown; use `sk.payspy` for release):

```
adb shell cmd notification allow_listener sk.payspy.debug/sk.payspy.capture.PaySpyListener
```

## Simulating a payment with adb (debug build only)

The notification title is the merchant, the text holds the amount. Create a card in the app first (Karty tab) in the payment's currency. The card is assigned automatically only if it is the only card in that currency; otherwise the row is marked "vyber kartu" and you pick the card in the editor.

```
adb shell cmd notification post -S bigtext -t 'Tesco' t1 '12,40 € · Visa •••• 0000'
```

Unrecognised notification (title `Google Wallet`, text the parser cannot handle):

```
adb shell cmd notification post -S bigtext -t 'Google Wallet' t1 'Platba bola spracovaná'
```

The first argument after the options is the notification tag (`t1`); posting again with the same tag updates that notification, which is delivered to the listener again. Use a new tag to post a separate one. Parser formats are provisional (synthetic fixtures in `app/src/test/resources/notifications/`).

## Release signing

Create `keystore.properties` in the project root (it is git-ignored, as are `*.jks` and `*.keystore`):

```
storeFile=/absolute/or/project-relative/path/payspy-release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

Create a keystore once if you do not have one:

```
keytool -genkeypair -v -keystore payspy-release.jks -alias payspy -keyalg RSA -keysize 2048 -validity 10000
```

Then run `./gradlew assembleRelease`. Without `keystore.properties` the release APK is unsigned and cannot be installed.

**Warning: always sign every release with the same key, and keep the keystore and its passwords safe and backed up.** Android refuses to update an app with an APK signed by a different key. The only way out is to uninstall first, and uninstalling deletes the app's database. PaySpy has no backup or export, so the user would lose all their data. The same applies to switching between the debug and release builds: they are separate apps (`sk.payspy.debug` and `sk.payspy`) and do not share data.
