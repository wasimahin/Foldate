# Foldate

**Smooths the rough edges of your foldable phone.**

<a href="https://github.com/wasimahin/Foldate/releases"><img src="docs/images/download.png" width="258" alt="Download Foldate"></a>

For Android foldables. Free, in beta. Tap the button on your phone, scroll down to **Assets**, and tap
**Foldate-….apk**. New to this? See the [install steps](#install).

[![Build](https://github.com/wasimahin/Foldate/actions/workflows/ci.yml/badge.svg)](https://github.com/wasimahin/Foldate/actions/workflows/ci.yml)
[![Latest release](https://img.shields.io/github/v/release/wasimahin/Foldate?include_prereleases&sort=semver)](https://github.com/wasimahin/Foldate/releases)
[![Licence: GPL v3](https://img.shields.io/badge/licence-GPL--3.0--or--later-blue)](LICENSE)

![Foldate, a free companion app for foldable phones, shown on a foldable in split screen with a map on the left and a music player on the right](docs/images/hero.png)

Foldate is a free, open-source Android app for foldable phones. It covers the jump between the cover screen and the inner
screen with an animation that follows the hinge, puts the cover screen to use while the phone is open, lets you change
just one half of a split screen with Side Home, and opens the apps you use together with one tap. No ads, no tracking,
no account.

> Foldate is an independent project. It isn't made, endorsed or supported by Samsung or any other phone maker.
> Product names belong to their owners.

**Contents:** [What it does](#what-it-does) · [Install](#install) · [First run](#first-run) ·
[Updates](#updates) · [Shizuku boost](#the-shizuku-boost-optional) · [Privacy and safety](#privacy-and-safety) ·
[FAQ](#faq) · [Build from source](#build-from-source)

## What it does

**Flow: fold and unfold animation**

![Normally the inner screen stays dark as you unfold, then the app jumps in. With Foldate, glass panels cover the screen and part as the hinge opens from 30 to 180 degrees.](docs/images/flow.png)

- When you open or close the phone, an animation covers the moment the screens switch and follows your hand.
  Folding covers the inner screen and clears on the cover screen.
- Eight animations (Doors, Stretch, Curtain, Iris, Blinds, Seam light, Focus and Fade), or **make your own** from
  a shape, direction, angle, edges and pace.
- **Pick the direction:** with the fold, side to side, or up and down.
- **Liquid glass** works with any of them: clear glass over your app that bends the light at its thick edges, like
  water in a glass. A **Frost** slider runs from clear to frosted; pick a tint and a colourless or coloured edge.
- Choose the colour, edge colour, feel, and when it's fully revealed. A live preview replays real folds.
- The screen keeps its rotation during the animation and for a moment after.
- A **Fold animation** tile in Quick Settings turns it on and off.

![The eight animations: Doors, Stretch, Curtain, Iris, Blinds, Seam light, Focus and Fade](docs/images/styles.png)

**Cover: both screens at once**

![The always-on cover screen with four looks: your photos behind a clock, a clock in three styles, GIFs, and a message](docs/images/cover.png)

- **Always-on cover screen.** While the phone is open, the screen on its back can keep showing a clock, your pictures
  as a slideshow, GIFs, a glow or a message. Choose the clock, the brightness and which way up it is. It steps aside
  for the camera, battery saver and a hot phone. Off until you turn it on.
- **Both screens stay lit while the phone moves**, on phones that allow it. Opening keeps the cover screen on until
  the phone is fully open. Folding brings your app up on the cover screen before the phone shuts, and a small fold
  leaves the inner screen alone. Choose what the cover screen shows meanwhile, and when your app moves.

**Split: Side Home and app pairs**

![Side Home in three steps: swipe up the bar under one half of a split, tap an app in Side Home, and it opens in that half while the other app stays put](docs/images/side-home.png)

- **Side Home** is a home screen for half the screen. In a split, a small bar sits under each half: swipe one up
  and just that half goes to Side Home, while the other stays as it is. Pick an app there and it opens in that
  half; **Back** brings the old app back. A tap on a bar goes to the app as usual.
- With one app open, swipe down Quick Settings and tap **Side Home**: your app moves over and Side Home opens
  beside it. In a split, the tile gives each half its own Side Home, each remembering its app. On the home screen
  it opens **Duo Home**, Side Home in both halves, to build a split from nothing.

  ![Side Home from Quick Settings in three steps: tap the Side Home tile, your app moves over and Side Home opens beside it, then tap an app to fill that half](docs/images/side-home-tile.png)

- From Side Home, go **Back** to the app that was there, **Swap sides**, or close Side Home and give the other app the
  full screen.
- **Make Side Home yours:** a grid or a list, icon size, icons in a row, where the search bar goes and what's in the
  dock. Show all your apps, hide some, or show only your picks in your own order. Put your own picture or colour
  behind it, and save layouts to switch between.

  ![Three customized Side Homes: your picture with only your picks, a simple list, and small icons with your own dock](docs/images/side-home-custom.png)

- Don't want the bars? Turn off **Bars under each half** in the Split tab; the tile still works.
- **App pairs:** save the apps you use together, then open both in split screen with one tap: from the Split tab,
  from Foldate's icon (touch and hold it) or from the pair's own icon on your home screen.
- On Samsung phones, tips for One UI's own split screen, including the gestures that are off on new phones and **Multi window for all
  apps** for apps that refuse split screen.

![App pairs: tap a pair's icon on your home screen and both apps open in split screen](docs/images/app-pairs.png)

**A guide for the first run.** Foldate opens with a short guide that explains each feature and walks you through
every setting it needs, one tap at a time, with a tick as each is done. Skip any step; open the guide again from
**About**.

## Install

Foldate isn't on the Play Store yet. You install it from this page, once; after that it updates itself.

1. **Download.** On your phone, open the [latest release](https://github.com/wasimahin/Foldate/releases) and tap
   `Foldate-<version>.apk` under **Assets**.
2. **Allow the install.** Open the file from your notifications or your files app. Android asks whether
   that app may install apps: allow it, go back, and tap **Install**.
3. **If a Samsung phone blocks it.** **Auto Blocker** (Settings > Security and privacy > Auto Blocker) stops installs from
   outside the Galaxy Store and Play Store while it's on. Turn it off, install Foldate, and turn it back on.
4. **If Play Protect warns you.** It may say it doesn't recognise the app, because it's new and not from the Play
   Store. Choose to install anyway (it may be under **More details**). To check the file first, compare its
   SHA-256 with `SHA256SUMS.txt` in the release.
5. **Open Foldate.** The guide takes it from there.

## First run

The guide covers these steps. Each one opens the right Android screen; come back to Foldate when you're done and
the step shows **Done**.

**1. The fold animation**

| Step | Where it takes you | Why |
|---|---|---|
| Let Foldate draw over other apps | Display over other apps: find Foldate, turn it on | The animation sits on top of whatever app is open |
| Turn the animation on | (in Foldate) | Off any time in Flow, or with its Quick Settings tile |
| Keep it running | Android's "Let app always run in background?" prompt | Battery saving can close Foldate, and the animation with it |
| Show its notification (optional) | Android's notification prompt | Shows the animation is on, with Turn off, and tells you about updates |

Then try it: with the phone unlocked, close it and open it again.

**2. Make it yours.** Pick an animation and see it play. Liquid glass is on by default; turn it off for a solid
colour. The **Flow** tab has the rest: a different look for folding, colours, timing, and animations of your own.

**3. Side Home**

| Step | Where it takes you | Why |
|---|---|---|
| Turn on **Foldate split screen** | Accessibility settings (on Galaxy phones, under **Installed apps**) | Side Home needs to see which app is open and where, to draw the bars under a split, and to place itself |
| Add the **Side Home** tile | Android's "Add tile" prompt | The tile opens Side Home beside a single app (the bars under a split need nothing more) |

### Stuck on "App was denied access"?

That message is expected, and it doesn't mean anything is wrong with your phone or with Foldate. Android keeps the **Foldate split screen** switch greyed out for
any app installed from a download rather than an app store, to stop malware from tricking people into turning on
accessibility. No app can skip this, so Foldate walks you through it, opening each screen for you:

1. In Accessibility settings, tap **Foldate split screen**. Android says **App was denied access**: tap **Close**.
2. In Foldate's App info, tap **⋮** at the top right, then **Allow restricted settings**, and confirm it's you. (The
   option appears only after step 1.)
3. Tap **Foldate split screen** again, turn it on, and tap **Allow**. Foldate comes back by itself.

You do this once. If the switch is still grey after step 2, do step 1 again: the option in step 2 only works after
Android has shown its message. If your phone has Android's **Advanced Protection** on, it may not allow this at all;
everything except Side Home still works.

You can also move the Side Home tile to the front of Quick Settings, so it's always in reach.

**4. The Shizuku boost (optional).** See [below](#the-shizuku-boost-optional).

## Updates

Foldate updates itself from this project's [releases](https://github.com/wasimahin/Foldate/releases). It looks for
a new version when you open it and about twice a day in the background, with a notification when one is out. Tap
**Update**: Foldate downloads it, checks it against GitHub's checksum and hands it to Android's installer, which may ask
you to confirm. Android only installs an update signed with the same key as the copy you have, so updates can only come
from this project. Turn checking off, or opt out of betas, in **About**.

**On 0.5.0-beta.4 or earlier and no update showing?** Those versions could miss one for days. Open
**About > Check now**, or download the latest release from the page above and install it over the old one. Your settings
stay.

## The Shizuku boost (optional)

Foldate works as soon as you install it. If you want the animation to follow the hinge more precisely, you can add
[Shizuku](https://shizuku.rikka.app/), a free helper app, in about two minutes.

| | No setup | Shizuku boost |
|---|---|---|
| Inner screen turns on | As you start opening (Early wake) | As you start opening (Early wake) |
| Hinge angle | Estimated between a few checkpoints (median error about 9°) | The phone's own hinge reading, about 7 times a second |
| Pausing partway | The animation may run ahead | The animation pauses with you |
| Side Home and pairs | Yes | Yes, the same |
| After a restart | Nothing to do | Open Shizuku and tap Start again |

Why the difference: Samsung phones only give normal apps a coarse hinge sensor (0°, 90° or 180°), so without Shizuku
Foldate estimates the angle in between. If your phone's sensor reports every angle, Foldate uses it directly and you
don't need Shizuku. Both modes can turn the inner screen on early, through the phone's own
screen-state command, which Android lets any app run. Shizuku runs a small helper with the same access as a USB
debugging connection, which can also read the phone's precise hinge log. The measurements behind this are in
[docs/research/hinge-and-motion.md](docs/research/hinge-and-motion.md).

To set it up (Foldate walks you through this in the guide and in **Flow > Speed**):

1. Install [Shizuku](https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api) from the Play Store.
2. Turn on **Developer options**: Settings > About phone (then **Software information** on Samsung phones),
   tap **Build number** 7 times.
3. Open Shizuku and start it with **Wireless debugging** (Wi-Fi needed). The first time, pair it using the steps
   Shizuku shows.
4. Back in Foldate, tap **Allow Foldate**. **Shizuku boost** then shows **On**.

After you restart the phone, open Shizuku and tap **Start** again. Until you do, Foldate uses no-setup mode.

## Privacy and safety

- Foldate collects nothing and has no analytics or account. Its only internet use is checking GitHub for updates.
  See [PRIVACY.md](PRIVACY.md).
- **Foldate's accessibility service** reads where windows are and which app each belongs to, for Side Home, never
  what's in them. It doesn't type, log or send anything. Only if you choose the **Your app** cover screen does it take
  a picture of the screen, at most one per opening or fold, kept in memory and never saved or sent. It listens only
  while the bars are on or the Side Home tile is in Quick Settings, passes a tap on a bar on to the app under it, and
  acts only when you swipe up a bar or tap the tile.
- **Pictures you choose** for the cover screen or Side Home are copied into Foldate's private storage, never sent
  anywhere, and deleted when you remove them.
- For Early wake, Foldate runs the phone's screen-state command (`cmd device_state print-state`, `state <id>` and
  `state reset`). It only ever resets a request it made itself, remembers its request so it can clean up after a
  crash, and the phone cancels the request when you close it.
- With Shizuku, Foldate's helper does only two things: reads the hinge lines of the system log, and runs that same
  short allowlist of screen-state commands (plus `print-states`). It resets the screen state if Foldate stops or
  crashes. Anything more is a security bug: see [SECURITY.md](SECURITY.md).
- Releases are built and signed by GitHub Actions from the tagged source, and each one lists its APK's SHA-256.
- If a screen ever seems stuck on the wrong panel, fold and unfold the phone, or restart it.

## FAQ

**Will it work on my phone?** Foldate needs Android 14 or later and a foldable with a big inner screen.

| Phone | Status |
|---|---|
| Galaxy Z Fold 7, Z Fold 8 and Z Fold 8 Ultra | In use by testers |
| Other foldables with a big inner screen, from any maker | Give it a try. A few things depend on the phone, such as both screens lit |
| Flip phones | Not supported |

Tried it on another phone? [Tell us how it went](https://github.com/wasimahin/Foldate/issues/new/choose).

**The animation opens the wrong way.** Under **Flow > Animation**, choose a **Direction**: with the fold, side to side, or
up and down. Please also report it with your model, since Foldate should get this right by itself.

**Does it drain the battery?** No-setup mode listens to events Android already sends, and the animation only draws
while the hinge moves. The Shizuku helper reads a filtered log, which costs very little. The always-on cover screen
does use battery, because it keeps a second screen lit. A dark background and low brightness use the least, or
choose **Only while charging**.

**The screen goes dark for a moment when I fold.** Android turns both screens off while it moves your app from one to
the other, and no app can remove that. Foldate starts the move while your hand is still closing the phone, so it's
usually over by the time the phone is shut. A very fast fold can still beat it. **Cover > Opening and folding** sets
when the move starts, or turn off **Light both screens** to have it as it was before.

**I don't see the always-on cover screen.** Turn it on in the **Cover** tab, with **Fold animation** on in **Flow**.
It shows only while the phone is open and unlocked. It goes off while any app uses a camera, in battery saver, when
the phone is hot, and, with **Only while charging**, off the charger. If the phone takes the cover screen for something
else, Foldate tries again after a while. If the **Cover** tab says your phone doesn't let apps light both screens, it
can't work there.

**Why does Foldate need "Display over other apps"?** The animation is drawn over whatever app you're opening.

**Why does Side Home need an accessibility service?** Android doesn't tell apps which app is open or where the
halves of a split are, and doesn't let them put a screen beside another app. Foldate's accessibility service,
**Foldate split screen**, reads only where windows are, which app each belongs to and the split divider's controls
(for Full screen and Swap), draws the bars under a split, and places Side Home the way you would by dragging an
app from the taskbar. With the bars off and the Side Home tile out of Quick Settings, it receives nothing at all.
Android shows its standard "full control" warning for every accessibility service.

**What do the other permissions do?** Notifications (optional) show that the animation is on, with a Turn off
button, and tell you when an update is out. "Run in the background" (optional, from **Keep it running**) stops
battery saving from closing Foldate, which would stop the animation. Internet is only for update checks.

**Side Home doesn't open.** Open the **Split** tab: it shows what's left to set up, step by step. Foldate split
screen must be on in Accessibility settings; for the bars, **Bars under each half** must be on, and for the tile,
the tile added. Use the inner screen, with the phone unlocked. If Foldate says it couldn't open Side Home, try
again. Some apps don't support split screen: on a Samsung phone, turn on **Settings > Advanced
features > Labs > Multi window for all apps**.

**A pair opens one app full screen.** That app doesn't support split screen. Turn on **Multi window for all apps**
(above), then try again. On the cover screen a pair opens only its first app.

**I don't see the animation.** Check that **Flow > Fold animation** is on and says "On". Android doesn't let
apps draw over the lock screen, so there's no animation when you open a locked phone onto the lock screen. Check
that **Wake the inner screen early** is on: without it, some phones turn the inner screen on only about
halfway open, so a quick unfold shows a short animation.

**The glass isn't blurred.** Some phones, Samsung's among them, don't offer apps Android's blur between apps (One UI
keeps its own blur for the system), so there the glass is tinted instead, with its lit edges. On phones that do offer it,
Android turns it off in power saving mode and when the accessibility setting to reduce transparency and blur is on.
The preview in Flow shows the glass the way your phone will draw it.

**How do I see the guide again?** **About > Setup guide**.

**Why isn't it on the Play Store?** Not yet. Releases come out on GitHub first while Foldate is in beta.

## Report a problem or contribute

- [Open an issue](https://github.com/wasimahin/Foldate/issues/new/choose) with your model, Android version and
  Foldate version, and what you did just before the problem.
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
- Measurements published by other foldable projects, credited in
  [docs/research/hinge-and-motion.md](docs/research/hinge-and-motion.md).
