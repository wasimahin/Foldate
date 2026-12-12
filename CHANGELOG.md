# Changelog

All notable changes to Foldate. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and
versions follow [Semantic Versioning](https://semver.org/).

## [Unreleased]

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

[Unreleased]: https://github.com/wasimahin/Foldate/compare/v0.4.0-beta.4...HEAD
[0.4.0-beta.4]: https://github.com/wasimahin/Foldate/releases/tag/v0.4.0-beta.4
[0.3.0]: https://github.com/wasimahin/Foldate/releases/tag/v0.3.0
[0.2.0]: https://github.com/wasimahin/Foldate/releases/tag/v0.2.0
[0.1.1]: https://github.com/wasimahin/Foldate/releases/tag/v0.1.1
[0.1.0]: https://github.com/wasimahin/Foldate/releases/tag/v0.1.0
