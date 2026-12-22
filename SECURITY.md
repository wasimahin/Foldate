# Security policy

Foldate draws over other apps and, with the optional Shizuku boost, runs a helper with shell access. Security
reports are taken seriously.

## Report a vulnerability

Please **don't** open a public issue. Use GitHub's private reporting instead:
[Report a vulnerability](https://github.com/wasimahin/Foldate/security/advisories/new).

Include what an attacker could do, the steps to reproduce, and the Foldate version. You'll get a reply within a
week. Fixes ship as a new release, and the advisory is published once most users can update.

## Supported versions

Only the latest release gets security fixes. Foldate offers updates in the app.

## What the Shizuku helper may do

The helper (`app/src/main/java/app/foldate/power/ShellService.kt`) only:

- reads the system log, filtered to the fold lines (`lid_angle_fusion`, device-state commits), and
- runs `cmd device_state` with an allowlist: `print-states`, `print-state`, `state <id>`, `state reset`.

It resets the screen state if the app stops responding, dies or disconnects. The helper itself enforces both
limits: it refuses any other log filter or command. Anything that lets it do more is a security bug.

## What the accessibility service may do

**Foldate split screen** (`app/src/main/java/app/foldate/split/SplitAccess.kt`, configured in
`app/src/main/res/xml/split_access.xml`) is optional and only:

- listens for window changes, and only while the bars are on (Split tab) or the Side Home tile is in Quick Settings;
- reads where windows are, which app each belongs to, and the split divider's controls (for Full screen and Swap);
- draws a bar under each half of a split, and passes a tap on a bar on to the app under it, at the same spot;
- when you swipe up a bar or tap the Side Home tile, plays the drag that places Side Home, or taps the divider's
  control you chose.

For Side Home it doesn't read what apps show; it never types, and sends nothing anywhere. Only with the **Your app**
cover screen chosen, it takes at most one picture of the screen per opening or fold, kept in memory until the phone is fully
open or shut and never saved or sent. Anything else is a security bug.

## Releases

Releases are built, tested and signed by GitHub Actions from a version tag
([release.yml](.github/workflows/release.yml)). The workflow refuses an APK signed with any key but Foldate's
release key, and every action it uses is pinned to an exact commit. Each release lists its APK's SHA-256, and the
app checks downloads against it before handing them to Android, which only accepts updates signed with the same key.
