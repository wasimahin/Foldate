# Developing Foldate

Notes for working on the code. For using the app, see the [README](../README.md).

## Building

Needs Android Studio (2026.2 or newer) with the **Android 17 QPR2 (API 37.2)** SDK platform installed (Compose 1.13 needs it; Android Studio offers it as `android-37.2`).

1. Open this folder in Android Studio and let Gradle sync (first sync downloads Gradle 9.9.1 and the libraries).
2. Plug in the phone with USB debugging on and press Run.

From a terminal:

```bash
./gradlew :app:testDebugUnitTest      # unit tests
./gradlew :app:installDebug           # build and install on a connected phone
./gradlew :app:assembleRelease        # fast, shrunk build: app/build/outputs/apk/release/
./gradlew :app:assembleBridge         # release plus localhost access, for the Mac bridge
```

If `java` isn't on your PATH, point Gradle at Android Studio's JDK first:

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
```

## Code layout

```
app/src/main/java/app/foldate/
  MainActivity.kt        tab shell
  FoldateApp.kt          Application and hand-wired dependencies
  device/                which phone this is, inner-screen shape
  fit/                   FitRules (pure, tested), AppScanner, FitViewModel, FitScreen
  flow/                  HingeAnalysis (pure, tested), HingeProbe, FlowScreen
  motion/                fold and unfold animation: MotionSession and EarlyWake (pure, replay-tested),
                         Glass, VeilPainter, VeilOverlay (with RotationLock), MotionService, PreviewRig,
                         MotionScreen; hinge feeds: StandardLink + HingeTracker (no setup),
                         ShizukuLink (boost), BridgeLink (Mac bridge)
  power/                 Shizuku helper (ShellService, runs as the shell user) and Boost (setup state)
  update/                in-app updates from GitHub releases
  lab/                   Lab tab: screen-state listener, sensor recorder
  ui/theme/              colours
tools/spike/phase0.sh    device experiments for Phase 0
tools/bridge/            Mac bridge for the bridge build (live, or replaying a recorded log)
docs/data/               hinge logs recorded on a Fold 8 (used by the replay tests)
docs/phase0-results.md   where the answers go
```

## How live mode gets the hinge

`MotionService` runs `MotionSession` on one of three feeds, all speaking the same line format (the system's
`lid_angle_fusion` angle lines and `DeviceStateManagerService` commits), so the session and its replay tests don't
care which one is live:

- `StandardLink` (no setup): screen-state callbacks through reflection, and `HingeTracker`, which paces the angle
  between checkpoints. Can't switch screens.
- `ShizukuLink` (boost): a Shizuku user service (`ShellService`) streams the filtered logcat and runs the allowlisted
  `cmd device_state` commands. A watchdog resets the screen state if the app stops pinging or dies.
- `BridgeLink` (bridge build only): the same over a socket to `tools/bridge/foldate_bridge.py`.

## The Mac bridge (bridge build)

The `bridge` build type (`./gradlew assembleBridge`) is the release app wired to a script on a Mac over USB instead of Shizuku. It's for developing and measuring live mode; it never updates itself. Build it, then:

1. Install it: `adb install -r app/build/outputs/apk/bridge/app-bridge.apk`.
2. In Foldate, Flow > Animation > Live on your phone: tap **Allow** for "Display over other apps", then turn on **Live animation**.
3. With the phone on USB, start the bridge on the Mac and leave it running:

```bash
python3 tools/bridge/foldate_bridge.py <serial> bridge.log
```

`<serial>` is from `adb devices`. Fold the phone, then open it with the cover screen awake.

The bridge only runs `cmd device_state print-states`, `print-state`, `state <id>` and `state reset`. It resets the screen state when the app disconnects, when the app goes quiet with a request active, and on exit, and logs "Override Request active: false" to prove it. If a screen ever seems stuck on the wrong panel, fold and unfold, or run `adb shell cmd device_state state reset`.

Without a phone, it can replay a recorded log into the Pixel Fold emulator:

```bash
python3 tools/bridge/foldate_bridge.py emulator-5554 bridge.log --replay docs/data/fold8-hinge-log-2026-12-10.txt --drive-emulator --from 1796963849 --to 1796963856
```

## Phase 0 on the phone

```bash
tools/spike/phase0.sh info
```

Run it with the phone connected and USB debugging on. `compat <package>` tries display overrides on one app and resets them afterwards.
