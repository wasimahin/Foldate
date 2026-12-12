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
- Eight animations (Doors, Stretch, Curtain, Iris, Blinds, Seam light, Focus and Fade), or **make your own** from
  a shape, direction, edges and pace.
- **Liquid glass** works with any of them: clear glass over your app that bends the light at its thick edges, like
  water in a glass. A **Frost** slider runs from clear to frosted; pick a tint and a colourless or coloured edge. On
  One UI it uses Samsung's own blur. Unfolding defaults to colourless glass Doors.
- Choose the colour, edge colour, feel, and when it's fully revealed. A live preview replays real folds.
- The screen keeps its rotation during the animation and for a moment after.
- A **Quick Settings tile** turns the animation on and off.
- **Hinge probe** shows what the phone's hinge sensors tell apps, with a millisecond timeline of each fold.

**Fit: which apps fill the inner screen**
- Lists your apps and predicts whether each one fills the inner screen or gets boxed in, from its target Android
  version, orientation lock, resizing settings and category.
- Explains each prediction in plain English and links straight to the app's settings page.

**Split: two apps side by side**
- Save the apps you use together as a pair, then open both in split screen with one tap: from the Split tab, from
  Foldate's icon (touch and hold it) or from the pair's own icon on your home screen.
- Swap sides or remove a pair any time. For apps that refuse split screen, the tab points you to One UI's
  **Multi window for all apps**.

**Lab: help improve Foldate**
- Records what a normal app can see of the hinge, so testers can share data from their phone.

## Two modes: no setup, or the Shizuku boost

Foldate works as soon as you install it. If you want it faster and more precise, you can add
[Shizuku](https://shizuku.rikka.app/), a free helper app, in about two minutes.

| | No setup | Shizuku boost |
|---|---|---|
| Inner screen turns on | As you start opening (Early wake) | As you start opening (Early wake) |
| Hinge angle | Estimated between a few checkpoints (median error about 9°) | The phone's own hinge reading, about 7 times a second |
| Pausing partway | The animation may run ahead | The animation pauses with you |
| After a restart | Nothing to do | Open Shizuku and tap Start again |

Why the difference: Android only gives normal apps a coarse hinge sensor (0°, 90° or 180°), so without Shizuku
Foldate estimates the angle in between. Both modes can turn the inner screen on early, through the phone's own
screen-state command, which Android lets any app run. Shizuku runs a small helper with the same access as a USB
debugging connection, which can also read the phone's precise hinge log. The measurements behind this are in
[docs/research/hinge-and-motion.md](docs/research/hinge-and-motion.md).

## Install

1. Download the latest `Foldate-<version>.apk` from [Releases](https://github.com/wasimahin/Foldate/releases)
   on your phone.
2. Open it from your notifications or **My Files > Downloads** and allow installing unknown apps when asked.
3. Samsung's **Auto Blocker** (Settings > Security and privacy) blocks installs from outside the Galaxy Store and
   Play Store while it's on. Turn it off to install, then turn it back on.
4. Play Protect may say it doesn't recognise the app. Choose to install anyway. Each release lists the APK's
   SHA-256 checksum if you want to check the file.

Then open Foldate, go to **Flow**, allow **Display over other apps**, and turn on **Fold animation**. Close the
phone and open it again (unlocked) to see it.

### Updates

Foldate updates itself from this project's [releases](https://github.com/wasimahin/Foldate/releases). It looks for
a new version when you open it and, while the animation is on, once a day in the background, with a notification
when one is out. Tap **Update**: Foldate downloads it, checks it against GitHub's checksum and hands it to
Android's installer, which asks you to confirm. Android only installs an update signed with the same key as the
copy you have, so updates can only come from this project. Turn checking off, or opt out of betas, in **About**.

### Add the Shizuku boost (optional)

Foldate walks you through this in **Flow > Speed**:

1. Install [Shizuku](https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api) from the Play Store.
2. Turn on **Developer options**: Settings > About phone > Software information, tap **Build number** 7 times.
3. Open Shizuku and start it with **Wireless debugging** (Wi-Fi needed). The first time, pair it using the steps
   Shizuku shows.
4. Back in Foldate, tap **Allow Foldate**. **Shizuku boost** then shows **On**.

After you restart the phone, open Shizuku and tap **Start** again. Until you do, Foldate uses no-setup mode.

## Privacy and safety

- Foldate collects nothing and has no analytics. Its only internet use is checking GitHub for updates. See
  [PRIVACY.md](PRIVACY.md).
- For Early wake, Foldate runs the phone's screen-state command (`cmd device_state print-state`, `state <id>` and
  `state reset`). It only ever resets a request it made itself, remembers its request so it can clean up after a
  crash, and the phone cancels the request when you close it.
- With Shizuku, Foldate's helper only reads the hinge log and runs the same short allowlist of screen-state
  commands (plus `print-states`). It resets the screen state if Foldate stops or crashes.
- If a screen ever seems stuck on the wrong panel, fold and unfold the phone, or restart it.

## FAQ

**Does it work on other foldables?** It's built and tested on the Fold 8. The Fit tab and the animation may work on
other recent Samsung foldables, but hinge timings differ. Reports are welcome.

**Does it drain the battery?** No-setup mode listens to events Android already sends, and the animation only draws
while the hinge moves. The Shizuku helper reads a filtered log, which costs very little.

**Why does Foldate need "Display over other apps"?** The animation is drawn over whatever app you're opening.

**What do the other permissions do?** Notifications (optional) show that the animation is on, with a Turn off
button, and tell you when an update is out. "Run in the background" (optional, from **Keep it running**) stops battery saving from closing Foldate,
which would stop the animation. Internet is only for update checks.

**A pair opens one app full screen.** Some apps don't support split screen. Turn on **Settings > Advanced features
> Labs > Multi window for all apps**, then try again. On the cover screen a pair opens only its first app.

**I don't see the animation.** Check that **Flow > Fold animation** is on and says "On". Android doesn't let
apps draw over the lock screen, so there's no animation when you open a locked phone onto the lock screen. Check
that **Wake the inner screen early** is on: without it, One UI turns the inner screen on only about halfway open,
so a quick unfold shows a short animation. **Recent folds and unfolds** in the same card shows what Foldate saw.

**The glass isn't blurred.** One UI on the Fold 8 doesn't offer apps Android's blur between apps (it keeps its own
blur for the system), so there the glass is tinted instead, with its lit edges. On phones that do offer it,
Android turns it off in power saving mode and when the accessibility setting to reduce transparency and blur is on.
The preview in Flow shows the glass the way your phone will draw it.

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
