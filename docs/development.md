# Developing Foldate

Notes for working on the code. For using the app, see the [README](../README.md).

## Building

Needs Android Studio (2026.2 or newer) with the **Android 17 QPR2 (API 37.2)** SDK platform installed (Compose 1.13 needs it; Android Studio offers it as `android-37.2`).

1. Open this folder in Android Studio and let Gradle sync (first sync downloads Gradle and the libraries).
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
                         MotionScreen; hinge feeds: StandardLink + HingeTracker (the phone itself),
                         BridgeLink (Mac bridge). Always-on cover screen: AlwaysLook (its settings),
                         AlwaysView, ScenePainter (animations), ClockPainter (clocks and text), AlwaysEditor
  power/                 ShellTransaction: speaks to the screen-state service's command, as any app may
  update/                in-app updates from GitHub releases
  lab/                   Lab tab: screen-state listener, sensor recorder
  ui/theme/              colours
tools/spike/phase0.sh    device experiments for Phase 0
tools/bridge/            Mac bridge for the bridge build (live, or replaying a recorded log)
docs/data/               hinge logs recorded on a Fold 8 (used by the replay tests)
docs/phase0-results.md   where the answers go
```

## How live mode gets the hinge

`MotionService` runs `MotionSession` on one of two feeds, both speaking the same line format (the system's
`lid_angle_fusion` angle lines and `DeviceStateManagerService` commits), so the session and its replay tests don't
care which one is live:

- `StandardLink` (every build people get): screen-state callbacks through reflection, the hinge sensor, and
  `HingeTracker`, which paces the angle between the sensor's checkpoints. Switches screens with `StateSwitch`.
- `BridgeLink` (bridge build only): the phone's exact hinge log and `cmd device_state`, over a socket to
  `tools/bridge/foldate_bridge.py`.

A third feed, through Shizuku, was removed after 0.5.0-beta.5.1: hardly anything depended on it any more, and it was the
app's only code with shell access.

## The always-on cover screen's animations

`ScenePainter` draws each animation as a pure function of time, so any moment can be drawn again. Drawing a frame asks for
the next one, so an animation stops by itself when it isn't on screen. To see them all at once, on a debug build:

```bash
adb shell am start -S -n app.foldate.dev/app.foldate.debug.AlwaysSheetActivity --es sheet scenes
```

The other sheets are `faces`, `presets`, `text` and `tinted`.

## Testing updates

Debug builds don't look for updates. To try the whole path, down to Android's installer, build one that asks your computer
instead of GitHub:

1. Build the older version with `./gradlew assembleDebug -Pfoldate.updatesFrom=http://127.0.0.1:8099` and install it. Then
   raise `versionCode` and `versionName`, build again, and keep that APK for the next step.
2. On port 8099, serve the APK, and a releases list in GitHub's format at `/repos/wasimahin/Foldate/releases`: `tag_name`,
   `body`, `published_at`, and an asset with `name`, `browser_download_url` (on the same address), `size` and `digest`.
3. Run `adb reverse tcp:8099 tcp:8099` and open Foldate.

`adb shell cmd jobscheduler run -f app.foldate.dev 41` runs the background check, and `42` the install that waits for the
phone to be idle; turn the screen off first, as it won't install while the phone is in use.
`adb shell cmd package set-silent-updates-policy --throttle-time 3600` makes Android ask about every update (`--reset` undoes
it).

## The Mac bridge (bridge build)

The `bridge` build type (`./gradlew assembleBridge`) is the release app wired to a script on a Mac over USB, for exact hinge readings. It's for developing and measuring live mode; it never updates itself. Build it, then:

1. Install it: `adb install -r app/build/outputs/apk/bridge/app-bridge.apk`.
2. In Foldate, Flow > Animation: tap **Allow display over other apps**, then turn on **Fold animation**.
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
