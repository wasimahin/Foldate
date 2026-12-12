# Foldate

**Smooths the rough edges of the Samsung Galaxy Z Fold 8 and Z Fold 8 Ultra.**

[![Build](https://github.com/wasimahin/Foldate/actions/workflows/ci.yml/badge.svg)](https://github.com/wasimahin/Foldate/actions/workflows/ci.yml)
[![Latest release](https://img.shields.io/github/v/release/wasimahin/Foldate?include_prereleases&sort=semver)](https://github.com/wasimahin/Foldate/releases)
[![Licence: GPL v3](https://img.shields.io/badge/licence-GPL--3.0--or--later-blue)](LICENSE)

Foldate is a free, open-source Android app for the Fold 8. It covers the jump between the cover screen and the inner
screen with an animation that follows the hinge, and tells you which apps will fill the inner screen and which will
be boxed in. No ads, no tracking, no account.

> Foldate is an independent project. It isn't made, endorsed or supported by Samsung. Galaxy and Galaxy Z Fold are
> trademarks of Samsung Electronics.

## What it does

**Flow: fold and unfold animation**
- When you open or close the phone, an animation covers the moment the screens switch and follows your hand.
  Folding covers the inner screen and clears on the cover screen.
- Nine styles, including real blur (Blur, Blur sweep, Frosted doors), plus Doors, Iris, Seam light, Curtain, Blinds
  and Fade. Choose the colour, edge colour, feel, and when it's fully revealed. A live preview replays real folds.
- The screen keeps its rotation during the animation and for a moment after.
- **Hinge probe** shows what the phone's hinge sensors tell apps, with a millisecond timeline of each fold.

**Fit: which apps fill the inner screen**
- Lists your apps and predicts whether each one fills the inner screen or gets boxed in, from its target Android
  version, orientation lock, resizing settings and category.
- Explains each prediction in plain English and links straight to the app's settings page.

**Lab: help improve Foldate**
- Records what a normal app can see of the hinge, so testers can share data from their phone.

## Two modes: no setup, or the Shizuku boost

Foldate works as soon as you install it. If you want it faster and more precise, you can add
[Shizuku](https://shizuku.rikka.app/), a free helper app, in about two minutes.

| | No setup | Shizuku boost |
|---|---|---|
| Inner screen turns on | When One UI decides, about halfway open | As you start opening (Early wake) |
| Hinge angle | Estimated between a few checkpoints (median error about 9°) | The phone's own hinge reading, about 7 times a second |
| Pausing partway | The animation may run ahead | The animation pauses with you |
| After a restart | Nothing to do | Open Shizuku and tap Start again |

Why the difference: Android only gives normal apps a coarse hinge sensor (0°, 90° or 180°) and doesn't let them
switch screens. Shizuku runs a small helper with the same access as a USB debugging connection, which can read the
phone's precise hinge log and ask for the inner screen early. The measurements behind this are in
[docs/research/hinge-and-motion.md](docs/research/hinge-and-motion.md).

## Install

1. Download the latest `Foldate-<version>.apk` from [Releases](https://github.com/wasimahin/Foldate/releases)
   on your phone.
2. Open it from your notifications or **My Files > Downloads** and allow installing unknown apps when asked.
3. Samsung's **Auto Blocker** (Settings > Security and privacy) blocks installs from outside the Galaxy Store and
   Play Store while it's on. Turn it off to install, then turn it back on.
4. Play Protect may say it doesn't recognise the app. Choose to install anyway. Each release lists the APK's
   SHA-256 checksum if you want to check the file.

Then open Foldate, go to **Flow**, allow **Display over other apps**, and turn on **Live animation**.

### Updates

Foldate checks GitHub for a new version when you open it and asks before downloading. It checks the download
against the release's checksum, then hands it to Android's installer. Turn this off, or opt out of beta versions, in
**About**.

### Add the Shizuku boost (optional)

Foldate walks you through this in **Flow > Live on your phone**:

1. Install [Shizuku](https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api) from the Play Store.
2. Turn on **Developer options**: Settings > About phone > Software information, tap **Build number** 7 times.
3. Open Shizuku and start it with **Wireless debugging** (Wi-Fi needed). The first time, pair it using the steps
   Shizuku shows.
4. Back in Foldate, tap **Allow Foldate**. The card then says "Shizuku boost: on".

After you restart the phone, open Shizuku and tap **Start** again. Until you do, Foldate uses no-setup mode.

## Privacy and safety

- Foldate collects nothing and has no analytics. Its only internet use is checking GitHub for updates. See
  [PRIVACY.md](PRIVACY.md).
- With Shizuku, Foldate's helper only reads the hinge log and runs a short allowlist of screen-state commands
  (`cmd device_state print-states`, `print-state`, `state <id>` and `state reset`). It resets the screen state if
  Foldate stops or crashes.
- If a screen ever seems stuck on the wrong panel, fold and unfold the phone, or restart it.

## FAQ

**Does it work on other foldables?** It's built and tested on the Fold 8. The Fit tab and the animation may work on
other recent Samsung foldables, but hinge timings differ. Reports are welcome.

**Does it drain the battery?** No-setup mode listens to events Android already sends, and the animation only draws
while the hinge moves. The Shizuku helper reads a filtered log, which costs very little.

**Why does Foldate need "Display over other apps"?** The animation is drawn over whatever app you're opening.

**Why isn't it on the Play Store?** Not yet. Releases come out on GitHub first while Foldate is in beta.

## Report a problem or contribute

- [Open an issue](https://github.com/wasimahin/Foldate/issues/new/choose) with your model, One UI version and
  Foldate version. For animation problems, paste **Flow > Hinge probe > Copy report** or the "Recent folds and
  unfolds" list.
- Questions and ideas: [Discussions](https://github.com/wasimahin/Foldate/discussions).
- Code: see [CONTRIBUTING.md](CONTRIBUTING.md). Security issues: see [SECURITY.md](SECURITY.md).

## Build from source

Needs Android Studio 2026.2 or newer (or JDK 21) with the Android 17 QPR2 (API 37.2) SDK platform.

```bash
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest    # unit tests, including replays of recorded folds
```

More in [docs/development.md](docs/development.md): the code layout, how live mode gets the hinge, and the Mac
bridge for development. Releases: [docs/releasing.md](docs/releasing.md).

## Licence and credits

Foldate is free software under the [GNU General Public License v3.0 or later](LICENSE).
© 2026 Wasi Mahin and the Foldate contributors.

It builds on:
- [Shizuku](https://github.com/RikkaApps/Shizuku) and the [Shizuku API](https://github.com/RikkaApps/Shizuku-API)
  (MIT) by RikkaW and contributors.
- [AndroidHiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass) (Apache-2.0) by LSPosed.
- AndroidX, Jetpack Compose and Kotlin (Apache-2.0).
- Measurements published by other Fold 8 projects, credited in
  [docs/research/hinge-and-motion.md](docs/research/hinge-and-motion.md).
