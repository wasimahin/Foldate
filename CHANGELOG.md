# Changelog

All notable changes to Foldate. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and
versions follow [Semantic Versioning](https://semver.org/).

## [Unreleased]

### Added
- Works with no setup: the live animation runs on any Fold 8 without Shizuku or a computer. The hinge angle is
  paced between the checkpoints Android gives every app (median error about 9° on a Fold 8).
- Optional **Shizuku boost**, with step-by-step setup in the app: the phone's own hinge reading and Early wake.
- **In-app updates** from GitHub releases: a prompt when a new version is out, a checksum-verified download, and
  Android's own installer. Can be turned off in About.
- About screen with update settings, the licence, open-source notices and project links.
- Lab tab: records what a normal app can see of the hinge (screen states, motion and magnetic sensors) and tests
  asking for the inner screen.
- Open source under the GNU GPL v3 or later.

### Changed
- The normal build now has internet access, used only for update checks and downloads.
- Early wake needs the Shizuku boost (the Fold 8 refuses screen switches from normal apps).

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

[Unreleased]: https://github.com/wasimahin/Foldate/compare/v0.3.0...HEAD
[0.3.0]: https://github.com/wasimahin/Foldate/releases/tag/v0.3.0
[0.2.0]: https://github.com/wasimahin/Foldate/releases/tag/v0.2.0
[0.1.1]: https://github.com/wasimahin/Foldate/releases/tag/v0.1.1
[0.1.0]: https://github.com/wasimahin/Foldate/releases/tag/v0.1.0
