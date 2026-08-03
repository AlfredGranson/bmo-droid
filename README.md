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

The app's **Setup** panel (open *bmo-droid*, scroll to **Setup**) lists everything below
with a live status and a fix button per item — use it as the primary path. The adb commands
here are the fallback for the parts that genuinely need a computer.

The core face feature needs two privileged pieces the app cannot grant itself.

**1. Enable the accessibility service.** It hosts the face window on the cover display —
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

**3. (Optional) The BMO assistant.** A power-button long-press can open BMO instead of
Google, transcribe your question, and stream a Gemini answer into a speech bubble on his
face. Turn it on with the **Assistant** switch in the app. It needs three things, all shown
in the Setup panel:

- **The assistant role.** The switch claims it for BMO by writing the
  `voice_interaction_service` secure setting, which needs `WRITE_SECURE_SETTINGS` — a
  development permission granted once over adb:

  ```bash
  adb shell pm grant com.bmodroid android.permission.WRITE_SECURE_SETTINGS
  ```

  Turning the switch off — or a reboot, until the app is reopened — hands the role back to
  Google, so the power button returns to stock Gemini. Like the accessibility service, the
  role is cleared by every reinstall. To restore Google by hand:

  ```bash
  adb shell settings put secure voice_interaction_service \
    com.google.android.googlequicksearchbox/com.google.android.voiceinteraction.GsaVoiceInteractionService
  adb shell settings put secure assistant \
    com.google.android.googlequicksearchbox/com.google.android.voiceinteraction.GsaVoiceInteractionService
  ```

- **The microphone.** Grant *bmo-droid* microphone access (Setup panel → Grant) before the
  gesture will work — no Activity is foreground when the power button fires, so an ungranted
  mic fails silently.

- **A Gemini API key.** Get a free key from [Google AI Studio](https://aistudio.google.com/apikey)
  (no billing account needed) and paste it into the app's settings. It uses the
  `gemini-flash-latest` model over plain HTTPS — no SDK. The key lives only in the app's
  private preferences; it is never committed, logged, or written anywhere world-readable.

## How it fits together

| Piece | Runs as | Responsibility |
| --- | --- | --- |
| `MainActivity` | app | Switch; writes the user's intent to a state file |
| `FrontScreenAccessibilityService` | app | Hosts the face window on the cover display; folds in inner-display state; writes the wake request |
| `WakeServer` | shell | Grants cover-display access, then keeps power group 1 awake per the wake request |
| `BmoVoiceInteractionService` → `ConversationController` | app | Answers the power-button long-press: records speech, then typewriters a streamed Gemini reply into a bubble on BMO's face |
| `PiperVoice` (sherpa-onnx) | app | Speaks the reply aloud in BMO's own voice — sentences chunked off the Gemini stream so it starts talking before the answer finishes |

Three things are only reachable with shell privilege, and the app cannot do any of them:

- **Powering the panel.** The cover display is in power group 1, which the system keeps
  asleep while the phone is open. Only `IPowerManager.wakeUpPowerGroup` overrides that,
  gated by `DEVICE_POWER` — held by shell, not apps. Switching off calls
  `goToSleepWithDisplayId` to darken it again.
- **Seeing the panel.** `DisplayManager` hides display 1 from apps until they are on
  Motorola's per-app cover-screen allowlist (`cmd climanager set-pkg-allowed-oncli
  com.bmodroid true`). The server sets this for this one package on startup; afterwards
  the app can place a real, touchable window there.
- The face window consumes its own touches, so they never reach the launcher behind it,
  and — being a plain window rather than a touch-exploration hack — the inner-display
  keyboard is unaffected.

The app and the shell process coordinate through files in the app's external files
directory — the app can write there and shell can read it, whereas a socket or binder
channel would need SELinux rules `untrusted_app` does not get.

Inner-display power state is used as the proxy for "the phone is open": the hinge angle
is not readable by an ordinary app. Folding turns the inner display off, which removes the
face window and stops the wake, handing the cover panel back to Motorola's own UI.

## Voice

When the assistant answers, BMO speaks it aloud in his own voice via **Piper** (VITS) through
the **sherpa-onnx** Android runtime. The **"Speak responses"** switch turns it off; the answer
still streams and displays silently.

- **Model:** `bmo.onnx`, the custom Piper voice from
  [`brenpoly/be-more-agent`](https://github.com/brenpoly/be-more-agent), release tag
  **`v1.0-voice`**. (Upstream's `setup.sh` points at `releases/latest/download/bmo.onnx`, which now
  404s — `latest` has moved on; use the tagged URL.)
- **Bundled, not downloaded** — the model (`assets/voices/`), the espeak-ng data
  (`assets/espeak-ng-data/`) and the sherpa-onnx AAR (`app/libs/sherpa-onnx-1.13.4.aar`, from that
  project's [v1.13.4 release](https://github.com/k2-fsa/sherpa-onnx/releases/tag/v1.13.4)) all ship
  inside the APK, so the voice works offline from first launch. Cost: the debug APK is **~132 MB**.
  Only the `arm64-v8a` natives are packaged.
- **One modification to the model:** the released `bmo.onnx` is a raw Piper model with **no ONNX
  metadata**, and sherpa-onnx reads its config (sample rate, speaker count, espeak voice) from the
  model's metadata rather than the `.json`. The committed asset has those keys injected
  (`model_type=vits`, `voice=en-us`, `sample_rate=22050`, …). **If you re-download the model, you
  must re-apply that metadata** or sherpa-onnx will crash on load. `tokens.txt` is generated from
  `bmo.onnx.json`'s `phoneme_id_map` (regenerated and checked by `TokensFileTest`).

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

The project's own code is MIT — see [LICENSE](LICENSE). The bundled voice assets keep their own
licences: the `bmo.onnx` voice model (from `be-more-agent`) is **MIT**, **sherpa-onnx** is
**Apache-2.0**, and the bundled **espeak-ng data is GPL-3.0**.
