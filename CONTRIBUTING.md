# Contributing to Foldate

Thanks for helping make foldables better. Bug reports from real phones are the most useful thing you can
send: Foldate depends on how each phone's software behaves, and that changes between models and updates.

## Report a bug or suggest an idea

- Use the [issue forms](https://github.com/wasimahin/Foldate/issues/new/choose). Include your model number, Android
  version (and One UI version on a Samsung phone), Foldate version and whether you use the Shizuku boost.
- For anything about the hinge or the animation, paste the report from **Flow > Hinge probe > Copy report** or the
  **Recent folds and unfolds** list. It has the timings needed to see what happened.
- Security problems: please report them privately (see [SECURITY.md](SECURITY.md)).

## Build it

You need Android Studio (or JDK 21 and the Android SDK), with the Android 17 platform installed.

```bash
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # unit tests, including replays of recorded folds
./gradlew lintDebug
```

Release builds are signed with the key named in `keystore.properties` (never committed) and fall back to the debug
key otherwise. The `bridge` build type talks to `tools/bridge/foldate_bridge.py` on a computer over USB; it's for
developing live mode without Shizuku.

## Code guidelines

- Kotlin, Jetpack Compose, Material 3. Follow `.editorconfig` and Android Studio's default Kotlin style.
- Keep the logic that decides things pure and unit-tested (see `MotionSession`, `EarlyWake`, `FitRules`,
  `HingeAnalysis`). Android classes stay at the edges.
- Anything that changes the phone's state must be reversible and must reset on every exit path. Early wake has a
  watchdog, the Shizuku helper resets when the app goes quiet, and the bridge resets when it disconnects.
- Never promise what an app can't do. If a feature needs Shizuku, say so in the UI.
- Write UI text in plain, short sentences.

## Pull requests

1. Open an issue first for anything bigger than a small fix, so we can agree on the approach.
2. Keep each PR to one change, with tests for new behaviour.
3. Say how you tested it, and on which phone or emulator.

By contributing you agree that your contribution is licensed under the project's [licence](LICENSE).
