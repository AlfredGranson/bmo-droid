## Requirements

- Motorola Razr 2025 with Developer Options and USB debugging enabled
- Android 14 (API 34) or newer — the cover-display overlay API does not exist before that
- Android Studio, plus a separate JDK 21

Android Studio bundles JDK 25, which the Android Gradle Plugin does not support. Install
Temurin 21 alongside it and point `JAVA_HOME` at that.

## Setup

```bash
brew install --cask android-studio   # then run its wizard to download the SDK
brew install --cask temurin@21       # needs your password; installs to /Library/Java

export ANDROID_HOME="$HOME/Library/Android/sdk"
export JAVA_HOME="$(/usr/libexec/java_home -v 21)"
export PATH="$ANDROID_HOME/platform-tools:$PATH"

adb devices                          # confirm the Razr is visible
```

Gradle itself is not installed system-wide — the committed wrapper (`./gradlew`)
downloads the pinned version automatically, so every machine and CI runner builds with
identical tooling.

## Building

```bash
./gradlew assembleDebug        # build a debug APK
./gradlew installDebug         # build and install onto the connected Razr
```

## Running

The feature needs two privileged pieces the app cannot grant itself.

**1. Enable the accessibility service.** It hosts the clock window on the cover display —
only an accessibility service may add a window there without `SYSTEM_ALERT_WINDOW`. Enable
*bmo-droid* under Settings → Accessibility, or:

```bash
adb shell settings put secure enabled_accessibility_services \
  com.bmodroid/com.bmodroid.frontscreen.FrontScreenAccessibilityService
adb shell settings put secure accessibility_enabled 1
```

Note this is cleared by every reinstall.

**2. Start the wake server.** It does two shell-only jobs: powering the cover panel on,
and granting the app access to the cover display. Both are out of reach of an ordinary
app, so this runs as shell out of the same APK:

```bash
adb shell CLASSPATH=$(pm path com.bmodroid | cut -d: -f2) \
  app_process / com.bmodroid.shell.WakeServer
```

**This must be re-run after every reboot.** Without root there is no way around it: only
adb can create a process with shell identity.

## How it fits together

| Piece | Runs as | Responsibility |
| --- | --- | --- |
| `MainActivity` | app | Switch; writes the user's intent to a state file |
| `FrontScreenAccessibilityService` | app | Hosts the clock window on the cover display; folds in inner-display state; writes the wake request |
| `WakeServer` | shell | Grants cover-display access, then keeps power group 1 awake per the wake request |

Three things are only reachable with shell privilege, and the app cannot do any of them:

- **Powering the panel.** The cover display is in power group 1, which the system keeps
  asleep while the phone is open. Only `IPowerManager.wakeUpPowerGroup` overrides that,
  gated by `DEVICE_POWER` — held by shell, not apps. Switching off calls
  `goToSleepWithDisplayId` to darken it again.
- **Seeing the panel.** `DisplayManager` hides display 1 from apps until they are on
  Motorola's per-app cover-screen allowlist (`cmd climanager set-pkg-allowed-oncli
  com.bmodroid true`). The server sets this for this one package on startup; afterwards
  the app can place a real, touchable window there.
- The clock window consumes its own touches, so they never reach the launcher behind it,
  and — being a plain window rather than a touch-exploration hack — the inner-display
  keyboard is unaffected.

The app and the shell process coordinate through files in the app's external files
directory — the app can write there and shell can read it, whereas a socket or binder
channel would need SELinux rules `untrusted_app` does not get.

Inner-display power state is used as the proxy for "the phone is open": the hinge angle
is not readable by an ordinary app. Folding turns the inner display off, which removes the
clock window and stops the wake, handing the cover panel back to Motorola's own UI.

## Tests

Logic is kept free of Android types so most behaviour is covered without hardware.

```bash
./gradlew test                 # JVM unit tests — no device required
./gradlew lint                 # Android Lint (manifest, resources, API levels)
./gradlew connectedAndroidTest # instrumented tests — requires the connected Razr
```

| Tier | Location | Runs on |
| --- | --- | --- |
| Unit | `app/src/test/` | Host JVM, seconds |
| Instrumented | `app/src/androidTest/` | Real device via adb, minutes |

CI runs `./gradlew test lint` on every push and pull request. Instrumented tests are
deliberately excluded from CI: an emulator can fake a foldable, but it cannot reproduce
Motorola's cover-display behaviour, so those tests only mean something on real hardware.

## Device notes

`screencap -d <cover-display-id>` always returns black — the cover display is
`FLAG_SECURE`. Judging whether the panel is lit requires looking at it.

```bash
adb shell dumpsys display | grep -A5 "Display Id"
adb shell dumpsys climanager          # Motorola calls the cover display "CLI"
```

## Licence

See [LICENSE](LICENSE).
