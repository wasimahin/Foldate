# Changelog

All notable changes to Foldate. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and
versions follow [Semantic Versioning](https://semver.org/).

## [Unreleased]

## [0.5.0-beta.8] - 2026-12-26

Every tab now works like Cover: a short menu with one page per topic, so settings are quick to find. And Foldate keeps your
page when you fold or open the phone.

### Changed
- **Flow, Split and About are as easy to get around as Cover.** Each is a short menu that shows what everything is set to, with
  one page per topic instead of one long list. On the inner screen the menu stays beside the page.
- **Flow:** the preview plays by itself when you change the animation, and stays in view while you do. Making your own
  animation has its own page.
- **Split:** Side Home is customized right there, so there's no separate screen for it any more. **Layout**, **Apps**,
  **Widgets** and **Background** each have a page, with Side Home in view above them. The bars and the tile are under **Opening
  it**.
- **About:** updates, help, the project and its licences each have their place, and an update that's ready is right at the top.

### Fixed
- Folding or opening your phone while you're in Foldate no longer takes you back to the start: the page you're on stays open,
  with whatever you were halfway through.

## [0.5.0-beta.7] - 2026-12-26

Widgets for Side Home and the cover screen, made for foldables. Music modes that move to what you play. And the animation no
longer goes missing after a quiet spell.

### Added
- **Music modes.** While your phone plays something, the cover screen moves to it, through headphones too. When it stops,
  your background and widgets come back. Nine modes: Bars, Dots, Line, Waves, Ridges, Ring, Orb, Edge light and Bloom, with
  eight ready-made looks. Choose the size, shape, place and glow; ten sets of colors, one of them your own two; whether it
  follows everything, the bass, voices or treble; how calm or punchy it is; what a beat does; and what stays on the screen
  with it. They're in **Cover > Music modes**, off until you turn them on. Android asks for the **Microphone** permission for
  this, only then: the microphone itself is never used.
- **Foldate's own widgets,** ten to start with, made for foldables and drawn as one set: **Two screens** (time on the cover
  and the inner screen), **Folds** (how often you open your phone), **Hinge** (it moves as you fold), **Pairs** (two apps, one
  tap), Clock, Calendar, Countdown, Year, Battery and Photo. Most have three designs, the clock eight, and each shows more as
  you make it bigger.
- **One look for all of them:** seven to start from, or choose what they're made of, the color, lettering, thickness and
  corners yourself, and save it. Any widget can have its own look instead.
- **Widgets in Side Home.** Tap **Add widgets**, or touch and hold an empty spot. Drag them into order, pull a corner to
  resize, and choose whether each shows in both halves or just one. An app you open from a widget takes over that half, like
  any other.
- **Your apps' widgets too,** in Side Home and on the cover screen.
- **Widgets on the always-on cover screen,** up to four, above or below the clock, or beside it when the phone lies on its
  side. They're for looking at: the back of the phone doesn't react to touch.
- **More for the cover screen:** a second clock for another city, a countdown to a day you choose, and how long until the
  battery is full while it charges.
- **At night** the cover screen can dim or go off, from 10 in the evening to 7 in the morning. **Stay on** turns it off by
  itself after 5 minutes to an hour.
- **Save your own designs** for the cover screen and switch between them.
- **Report a problem** (in About) puts together what helps to find it, for you to read, copy or share. Nothing is sent by
  itself, and your apps, messages and pictures are left out.

### Changed
- **The Cover tab is a short menu now.** Designs, background, clock, text, widgets, layout, music and brightness each have a
  page of their own, with the preview always in view. On the inner screen the menu stays beside the page.
- The clock and widgets on the cover screen are centered together, with the same space around them, and drift less to the
  side than the clock did.
- Long text on the cover screen goes onto another line instead of getting very small.

### Fixed
- **An app pair opened the wrong way around** when one of its apps was already in the other half. That app now stays where it is.
- **Pairs can be opened with TalkBack:** each pair is in the widget's Actions menu.
- **The animation no longer goes missing after the phone has been idle.** If the phone was still locked as you started to
  open it, there was no animation, even when your fingerprint or face unlocked it a moment later. Now it plays as soon as
  the phone unlocks, up to 10 seconds after opening.
- A late "screen off" message from Android could end the animation of an opening that had just begun.
- If the phone holds back Foldate's frames after a quiet spell, the animation no longer waits for them to start.

## [0.5.0-beta.6] - 2026-12-22

Your cover screen gets animations, new clocks and a page to design it. Foldate can keep itself up to date. And Shizuku
is no longer needed.

### Added
- **Animated backgrounds** for the always-on cover screen: Aurora, Silk, Lava lamp, Waves, Night sky, Rain, Snow, Fireflies
  and Ripples, each with its color, speed and amount.
- **New clocks:** outline, flip, ring, dial and the time in words, beside one line and stacked. Choose the font, thickness,
  size and color, 12 or 24 hours, and seconds where they fit.
- **More beside the clock:** the date in four styles, your next alarm, the text's size, and where it all sits.
- **Ready-made designs** to start from, and a **Customize** page with a live preview.
- **Update by itself** (in About): Foldate installs new versions at a quiet moment, such as overnight, about a day after
  they come out. Off until you turn it on.
- **New versions are harder to miss:** the notification says what's new and has an Update button, you're reminded once if
  you missed it, and Side Home and the Fold animation tile mention it too.
- **What's new** shows once after an update, and any time from About.
- **Forget opened apps** (Split > Customize Side Home) clears the apps Side Home remembers.

### Changed
- **Shizuku is gone.** Hardly anything depended on it any more, and it was the only part with deeper access to your phone.
  If you used it, there's nothing to do: the animation carries on, though on Samsung phones it goes by an estimate of the
  hinge's angle, as it does for everyone else. You can uninstall Shizuku if you had it only for Foldate.
- Foldate is for foldables in general: the guide and the app's text no longer speak of one phone.
- **Updating takes one tap.** Once Foldate may install updates, Android no longer asks about each one, and Foldate opens
  again by itself afterwards.
- An update that GitHub gives no checksum for is refused, and a downloaded update is deleted once it's installed.

### Fixed
- Apps you install or remove while Foldate is running now show up in, or leave, Side Home and the app pickers right away.

## [0.5.0-beta.5.1] - 2026-12-21

Fixes for what testers reported. Thank you!

### Fixed
- **Animations opened the wrong way on the Fold 7 and Fold 8 Ultra.** Foldate now goes by the hinge itself, not the shape of the screen.
- **Updates could go unnoticed for days.** Foldate now checks each time you come back to it and about twice a day in the background, even with the animation off. An update you put off stays in **About**.
- **Side Home's button for the other app** now names it and says "full screen", on the right, so it's no longer mistaken for Home.

### Added
- **Direction** for animations: with the fold, side to side, or up and down. **Curtain** can also come from the top or bottom.
- **Angle** for animations you make yourself, up to 45° either way.

### Changed
- **Turning on Side Home is easier.** One step at a time, with a picture of what to tap, and help if it's still off.

### Good to know
- The direction fix is tested on emulators shaped like these phones, not on a real Fold 7 or Ultra yet. If it still looks turned, pick a **Direction** and let us know.

## [0.5.0-beta.4] - 2026-12-21

Your cover screen gets a job while the phone is open, folding is smoother, and Side Home is yours to arrange.

### Added
- **Always-on cover screen** (new **Cover** tab). While the phone is open, the screen on its back can show a clock, your
  photos, GIFs, a glow or a message. It steps aside for the camera, battery saver and a hot phone. Off until you turn it on.
- **Both screens stay lit while you open or close the phone.** Folding brings your app up on the cover screen before the
  phone shuts, and a small fold leaves the inner screen alone. On by default on phones that can do it.
- **Choose what the cover screen shows meanwhile:** a glow, a plain color, a fade to dark, or your app.
- **Customize Side Home** (Split tab): grid or list, icon size, search bar, dock, only the apps you pick, your own picture
  or color behind them, and layouts you can save and switch between.

### Fixed
- A fold within a couple of seconds of opening the phone while it was locked now gets its animation.

### Good to know
- None of this needs Shizuku. It's built and tested on the Galaxy Z Fold 8.
- Android turns both screens off for a moment while it moves an app between them. Foldate hides that in the fold, but a
  very fast fold can still show it.
- The always-on cover screen uses some battery. A dark background, low brightness or **Only while charging** helps.
- The **Your app** look takes a picture of the screen as you open the phone, kept in memory only and never saved or sent.
  It's off unless you choose it. Details: [PRIVACY.md](https://github.com/wasimahin/Foldate/blob/main/PRIVACY.md).

## [0.5.0-beta.3] - 2026-12-14

### Added
- **Bars under each half of a split, back.** In a split, a small bar sits under each half, just above the system's
  own swipe area: swipe one up and just that half goes to Side Home, while the other half stays as it is. A panel
  rises with your finger, with a tick where letting go opens Side Home; let go lower and nothing happens. A tap on
  a bar goes on to the app under it. Bars hide over a single app, under Side Home itself, and while the shade,
  Recents or the keyboard is up. On by default; **Bars under each half** in the Split tab turns them off.

## [0.5.0-beta.2] - 2026-12-13

### Added
- **Side Home in both halves of a split.** In a split, the Side Home tile now gives each half its own Side Home,
  and each remembers its app: tap Back on the side you want to keep, and pick a new app on the other.

### Changed
- **Turning on Foldate split screen is guided step by step.** Android greys out the switch for apps installed from
  a download until you allow it. Foldate now spots that and walks through Android's three steps, opening each screen
  and ticking each one off, in the guide and the Split tab, with Android's own wording ("App was denied access").
  Accessibility settings opens with Foldate's entry highlighted, and once the switch is on, Foldate comes back by
  itself, on the page you left.

## [0.5.0-beta.1] - 2026-12-13

### Added
- **Side Home: a home screen for half the screen.** With any app open, swipe down Quick Settings and tap
  **Side Home**: your app moves over and Side Home opens beside it. Pick an app there and the two sit side by side.
  In a split, the tile replaces the app you're not using. Side Home shows your apps over a soft wash of your
  wallpaper's colours, with a search bar and a dock that learns which apps you use beside which; search and press
  Enter to open the top result. From it, go **Back**, make the other app **Full screen**, or **Swap** sides.
- **Duo Home:** on the home screen, the Side Home tile opens Side Home in both halves, to build a split from nothing.
- The Quick Settings tile is the one way to open Side Home: nothing on screen, no gestures to trigger by accident.
- Side Home needs one setup step: turn on Foldate's accessibility service, **Foldate split screen**. It only reads
  where windows are and which apps they belong to, and receives nothing while the tile isn't in Quick Settings. The
  Split tab walks through it, including Android's "Restricted setting" step for apps installed from GitHub.
- **A first-run guide** that explains each feature and walks through every setting, one tap at a time, with a tick
  as each is done: the fold animation's permissions, picking its look, Side Home's setup and tile, and the optional
  Shizuku boost. It ends with a summary of what's on. Skip any step; open it again from **About > Setup guide**.
- **Tips for One UI's own split screen** in the Split tab: the two-finger swipe that's off on new phones, keeping
  the taskbar on screen, resizing and swapping with the divider, and Multi window for all apps.

### Changed
- The Split tab leads with Side Home, shown working in a small looping demo, then its setup and the tile.
- The Shizuku setup steps are shared between the guide and the Flow tab.
- Security: the Shizuku helper accepts only Foldate's own fold-log filter, and runs no split-screen commands. Update
  downloads are checked to end up on GitHub after redirects. The release workflow's actions are pinned to exact
  commits.

### Removed
- The **Fit** tab, which guessed which apps fill the inner screen. It may come back once it can do more than guess.
- Testing tools are no longer in releases: the **Lab** tab, the **Hinge probe** and the **Recent folds and unfolds**
  list are in developer builds only.

## [0.4.0-beta.4] - 2026-12-12

### Added
- Works with no setup: the live animation runs on any Fold 8 without Shizuku or a computer. The hinge angle is
  paced between the checkpoints Android gives every app (median error about 9° on a Fold 8).
- **Early wake with no setup:** the inner screen now turns on as you start opening, about 0.2 s in, without
  Shizuku. Before, no-setup mode waited for One UI to switch at about 92°, 1–2 s into the opening. Foldate asks for
  the inner screen through the phone's own screen-state command, which Android lets any app run, and lets go as
  soon as One UI catches up. It only ever undoes its own request, and the phone cancels it when you close it.
- **Liquid glass works with every animation.** It's a switch next to the animation, not a style of its own: turn
  it on and any animation, built-in or your own, is made of glass. Modelled on Apple's Liquid Glass, it's clear in
  the middle and does its work at the edges, like water in a glass: the image behind blurs more toward each edge,
  where thick glass would bend it, and a light that swings round as the phone opens catches a bright rim, a hot
  spot, a bevel and a faint colored fringe, with a hairline of shade and a soft shadow where it meets the screen.
  A **Frost** slider runs from clear as water to frosted. Edges can be **Colorless** (white light, the default),
  match the tint, take any color, or have no light. Unfolding defaults to colorless glass Doors.
- **Glass blurs on the Fold 8.** One UI doesn't let apps use Android's blur between windows, so Foldate uses
  Samsung's own blur, region by region, in the same window as the glass. It turns off with battery saver and Reduce
  transparency, when glass is tinted instead; the preview shows which you'll get.
- **Make your own animations.** Pick a shape (Split, Slide, Circle, Stretch, Slats, Soft band or Fade), which way
  it runs or where it starts, how many slats, crisp or soft edges, and a pace (even, gentle start, quick start or
  a wobble that settles like a liquid). A small preview plays it as you build it. Saved animations sit next to the
  built-in ones, in solid colors or as glass.
- **Stretch** animation: the screen parts from the middle of the hinge like a drop pulled apart, stretching further
  the faster you open. **Focus** (formerly Blur) brings the screen into focus as the hinge moves.
- **Split tab: app pairs.** Save two apps you use together and open both side by side in one tap, from the Split
  tab, from Foldate's icon (touch and hold it) or from the pair's own icon on your home screen. Pairs can be
  swapped or removed, and a tip explains One UI's **Multi window for all apps** for apps that refuse split screen.
  On the cover screen a pair opens its first app.
- **Quick Settings tile** to turn the fold animation on and off.
- Turning the animation on asks once whether Foldate may show its notification (optional), and the card offers
  **Keep it running** so battery saving doesn't stop it in the background.
- After you allow **Display over other apps** from Foldate's button, the animation turns on by itself when you
  come back.
- Optional **Shizuku boost**, with step-by-step setup in the app: the phone's own hinge reading and Early wake.
- **In-app updates** from GitHub releases: Foldate checks when it opens and, while the animation is on, once a day
  in the background, with a notification when a new version is out. The update is checked against GitHub's
  checksum and installed by Android's own installer. Checking can be turned off in About.
- **A new look.** A calmer indigo and glass-cyan theme in light and dark, Foldate's own icons, and grouped settings
  on rounded cards. A bottom bar on the cover screen and a side rail on the inner screen, where Flow keeps its
  preview on the left and its settings on the right. Animations are picked from tiles that show each one in your
  material, colors from swatches, and short choices from segmented controls.
- About is a page: the version, update status with **Check now**, update settings, the licence, open-source notices
  and project links.
- Lab tab: records what a normal app can see of the hinge (screen states, motion and magnetic sensors) and tests
  asking for the inner screen.
- Open source under the GNU GPL v3 or later.

### Changed
- The normal build now has internet access, used only for update checks and downloads.
- Glass blurs in step with the animation: the glass and its blur are drawn in one window, the way Android's own
  panels blur, instead of a window per pane that the window manager moved a frame or more behind. The blur follows
  the animation's exact shape, openings and rounded edges included.
- The Liquid glass, Frosted doors, Blur sweep and Blur styles became glass Doors, glass Curtain and Focus. Your
  choice carries over.
- Flow is the first page, and its **Fold animation** card comes first: one switch, a plain status line, and the
  technical details under Recent folds and unfolds.
- Foldate switches between no-setup mode and the Shizuku boost by itself as Shizuku starts and stops, and falls
  back to no-setup mode (with a note in the card) if the Shizuku helper doesn't answer.
- The live animation starts again by itself after the phone restarts or Foldate updates.
- The notification says which mode is running and has a **Turn off** button.
- With Shizuku, Early wake now asks the phone's screen-state service directly (about 4 ms) instead of starting a
  command each time.
- Speed-reactive glass reads a smoothed speed measured from the animation, so it no longer flickers when the
  animation catches up with a jump in the hinge reading.
- Updates only open GitHub links over https.

### Fixed
- Only the first glass animation after the animation started could blur: later ones reused blur settings from the
  window the earlier one had closed.
- When Android refuses an update because the installed copy was signed with another key (a test build), Foldate
  now says so and what to do, instead of showing the installer's error.
- Glass blur lagged a frame behind the glass, and a held frame had no blur at all: the blur's settings were set
  while the frame was being drawn, after Android had already read them for that frame.
- The Shizuku boost never started in release builds: code shrinking removed the helper Shizuku runs, so no
  animation was drawn with Shizuku on.
- In no-setup mode the unfold animation was over before the inner screen came on, so it was barely visible. When the
  inner screen comes on late, the animation now plays over the rest of the opening.
- In no-setup mode, opening the phone straight from sleep could be read as a fold and draw the fold animation.
- Slow unfolds in no-setup mode could be dropped before the inner screen came on.
- On phones whose hinge sensor reports every angle, settling readings after closing could start a false unfold.
- With Shizuku, Foldate could reset a screen-state request another app had made. It now resets only its own, in
  both modes, and remembers its request across a crash so it can clean up.
- A request whose result never arrived was treated as failed, which left it in place without cleaning up.
- Two settings changes at the same moment could overwrite each other's status.
- Recent folds and unfolds now update when a late detail (why the animation ended) arrives.

## [0.3.0] - 2026-12-11

### Added
- Fold animation, with its own look or the same as unfolding.
- Nine styles, including real blur: Blur, Blur sweep and Frosted doors, plus Curtain and Blinds.
- Edge colour picker with presets and a custom colour.
- The screen keeps its rotation during the animation and for 1 s after (adjustable).
- Early wake speed: Instant, Fast (default) or Careful.

### Changed
- The animation pauses when your hand pauses; only a longer rest finishes it.
- Turning back while opening keeps the inner screen and plays the fold animation.

## [0.2.0] - 2026-12-11

### Added
- Unfold animation that follows the real hinge angle, with four styles, colours, feels and reveal ranges.
- Early wake: asks for the inner screen as soon as opening starts.
- Bridge test build for live mode over USB.

## [0.1.1] - 2026-12-10

### Changed
- Hinge probe groups events by screen switch.

## [0.1.0] - 2026-12-10

### Added
- First test build: Fit tab (which apps fill the inner screen) and the Hinge probe.

[Unreleased]: https://github.com/wasimahin/Foldate/compare/v0.5.0-beta.8...HEAD
[0.5.0-beta.8]: https://github.com/wasimahin/Foldate/releases/tag/v0.5.0-beta.8
[0.5.0-beta.7]: https://github.com/wasimahin/Foldate/releases/tag/v0.5.0-beta.7
[0.5.0-beta.6]: https://github.com/wasimahin/Foldate/releases/tag/v0.5.0-beta.6
[0.5.0-beta.5.1]: https://github.com/wasimahin/Foldate/releases/tag/v0.5.0-beta.5.1
[0.5.0-beta.4]: https://github.com/wasimahin/Foldate/releases/tag/v0.5.0-beta.4
[0.5.0-beta.3]: https://github.com/wasimahin/Foldate/releases/tag/v0.5.0-beta.3
[0.5.0-beta.2]: https://github.com/wasimahin/Foldate/releases/tag/v0.5.0-beta.2
[0.5.0-beta.1]: https://github.com/wasimahin/Foldate/releases/tag/v0.5.0-beta.1
[0.4.0-beta.4]: https://github.com/wasimahin/Foldate/releases/tag/v0.4.0-beta.4
[0.3.0]: https://github.com/wasimahin/Foldate/releases/tag/v0.3.0
[0.2.0]: https://github.com/wasimahin/Foldate/releases/tag/v0.2.0
[0.1.1]: https://github.com/wasimahin/Foldate/releases/tag/v0.1.1
[0.1.0]: https://github.com/wasimahin/Foldate/releases/tag/v0.1.0
