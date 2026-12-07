# ÆTHER PRIVACY · Kotlin edition

> Your screen. Your privacy. Your control.

A second, Kotlin-first implementation of ÆTHER PRIVACY: Jetpack Compose dashboard,
CameraX front-camera analysis and ML Kit's **bundled** face detector, all on-device.
The privacy shield itself is still a `TYPE_APPLICATION_OVERLAY` window that dims with the
viewing angle.

This folder is the "Android Studio / GitHub Actions" build. The phone-side Java build — the
one that was actually compiled and installed on the Galaxy A06 5G — lives in the
`aether-privacy` repository, because this phone has no Kotlin compiler or Gradle.

## Status, honestly

| | |
|---|---|
| Source | complete (Kotlin, Compose, CameraX, ML Kit) |
| Compiled locally | **yes** — Gradle 8.11.1 + AGP 8.9.2 on the phone, `assembleDebug` green |
| Compiled in CI | workflow ready in `ci/build.yml` (activate by copying it to `.github/workflows/build.yml`) |
| Tested on a device | not yet |

`assembleDebug` produced a 66 MB APK on the phone itself:
the bundled ML Kit model is most of it. The APK was built against the phone's own `aapt2`
(`android.aapt2FromMavenOverride=/usr/bin/aapt2`) because Google only ships an x86_64 Linux
`aapt2`; CI on `ubuntu-latest` needs no override.

## What it does

- **Tilt shield** — the screen normal is taken from the rotation vector (accelerometer as a
  fallback) and compared with the calibrated pose, so yaw does not trigger dimming. Darkness
  follows 0°/0 %, 15°/15 %, 30°/50 %, 45°/85 %, 60°/100 % of the selected range, with an
  exponential filter (45–600 ms, Smoothness slider) so nothing flashes.
- **Face privacy (optional)** — CameraX `ImageAnalysis` at ~6 fps → ML Kit face detection.
  A shrinking face (you moved away), a face far from the centre, more than one face, or no
  face for more than 0.9 s raises the overlay. Frames are dropped after analysis; nothing is
  written to disk, nothing is uploaded, and the camera is unbound the moment the shield stops.
- **Modes** — Standard (60°), Maximum (45°), Automatic (50° blend).
- **Calibration** — the pose you hold while tapping *Calibrate* becomes 0°. The camera
  baseline (face size at normal distance) is learned automatically on the first good frame.
- **Preview** — shows the layer at 55 % for 2.6 s even with the shield off, so "shield on but
  no dimming" can be diagnosed in one tap.
- **Overlay** — added once, only its alpha changes; `FLAG_NOT_TOUCHABLE |
  FLAG_NOT_FOCUSABLE`, so taps, scrolling, the keyboard and system gestures pass through.
- **Lifecycle** — foreground service with `specialUse|camera` types and an ongoing
  notification (Calibrate / Turn off). Screen-off releases sensors and camera; screen-on
  restores them. The overlay hides itself while the app's own dashboard is visible.

## Download

The signed APK is attached to the [v2.0 release](https://github.com/ethangomez115-crypto/aether-privacy-kotlin/releases/tag/v2.0).

## Release APK

`ÆTHER PRIVACY 2.0` — `versionCode 6`, `versionName 2.0`, signed with the same
`CN=Buddy apps` key as the Java build, so it installs straight over ÆTHER PRIVACY 1.4
(`versionCode 5`, package `com.buddyapps.aetherprivacy`). CI artifacts use the normal debug
key instead; uninstall the app before switching between the two signatures.

## Build

### Android Studio

1. Open this folder (`aether-privacy-kotlin`) as a project.
2. Let Gradle sync (AGP 8.9.2, Gradle 8.11.1, JDK 17).
3. Run **app** on a device with Android 12 or newer.

### Command line

```bash
# Gradle 8.11.1 and JDK 17
gradle :app:assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

The repository does not ship a Gradle wrapper JAR. Either use your installed Gradle 8.11.1,
or run `gradle wrapper --gradle-version 8.11.1` once (Android Studio can do it too).

### GitHub Actions

Copy `ci/build.yml` to `.github/workflows/build.yml` (GitHub refuses workflow files pushed
by an OAuth app without the `workflow` scope), push to `main`, and download the
`aether-privacy-kotlin-debug` artifact from the run. The workflow installs platform 36,
build-tools 35, JDK 17 and Gradle 8.11.1, then runs `:app:assembleDebug`.

## Layout

```
ci/build.yml            GitHub Actions recipe (assembleDebug + APK artifact)
app/src/main/java/com/buddyapps/aetherprivacy/
├── MainActivity.kt     Compose dashboard: dial, live tilt, modes, face card
├── ShieldService.kt    foreground service, overlay window, notification, screen receiver
├── TiltEngine.kt       rotation-vector / accelerometer angle + response curve + smoothing
├── FaceEngine.kt       CameraX ImageAnalysis + ML Kit face detection → darkness
├── Prefs.kt            private SharedPreferences, all limits clamped
├── Live.kt             StateFlow bus between service and dashboard
├── BootReceiver.kt     optional restore after reboot
└── AetherApp.kt        writes last-crash.txt on an uncaught exception
```

## Permissions

| Permission | Reason |
|---|---|
| `SYSTEM_ALERT_WINDOW` | Draws the transparent shield above other apps. |
| `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_SPECIAL_USE` | Keeps the shield alive while you use other apps. |
| `CAMERA` + `FOREGROUND_SERVICE_CAMERA` | Optional face privacy, only while you enable it and the shield runs. |
| `POST_NOTIFICATIONS` | The ongoing notification with Calibrate / Turn off. |
| `RECEIVE_BOOT_COMPLETED` | Optional restore after a reboot (off by default). |

No `INTERNET` permission is declared. ML Kit's face model is bundled in the APK
(`com.google.mlkit:face-detection`), so detection works offline and the Play Services model
downloader is not used.

## Privacy

There is no network code, no analytics, no advertising, no account and no cloud. Camera
frames exist only in memory for the duration of one analysis pass. Settings and calibration
live in the app's private `SharedPreferences` and disappear when the app is uninstalled.

This is software-only privacy. It dims what a bystander can see; it cannot narrow the
panel's physical viewing angle the way a hardware privacy display does.

## Licence

MIT — see `LICENSE`.
