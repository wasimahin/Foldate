# Security policy

Foldate draws over other apps and has an optional accessibility service. Security reports are taken seriously.

## Report a vulnerability

Please **don't** open a public issue. Use GitHub's private reporting instead:
[Report a vulnerability](https://github.com/wasimahin/Foldate/security/advisories/new).

Include what an attacker could do, the steps to reproduce, and the Foldate version. You'll get a reply within a
week. Fixes ship as a new release, and the advisory is published once most users can update.

## Supported versions

Only the latest release gets security fixes. Foldate offers updates in the app, and installs them by itself for people who
turn that on (**About > Updates > Update by itself**).

## What Foldate may do to the screens

To turn the inner screen on early and to keep both screens lit, Foldate asks Android's own screen-state service, as any
app may. It only asks for states the phone itself offers, only ever resets a request it made itself, and remembers that
request so it can clean up after a crash. It has no shell access and runs no helper. Anything that lets it, or another
app through it, do more is a security bug.

## What the accessibility service may do

**Foldate split screen** (`app/src/main/java/app/foldate/split/SplitAccess.kt`, configured in
`app/src/main/res/xml/split_access.xml`) is optional and only:

- listens for window changes, and only while the bars are on (**Split > Opening it**) or the Side Home tile is in Quick Settings;
- reads where windows are, which app each belongs to, and the split divider's controls (for Full screen and Swap);
- draws a bar under each half of a split, and passes a tap on a bar on to the app under it, at the same spot;
- when you swipe up a bar or tap the Side Home tile, plays the drag that places Side Home, or taps the divider's
  control you chose.

For Side Home it doesn't read what apps show; it never types, and sends nothing anywhere. Only with the **Your app**
cover screen chosen, it takes at most one picture of the screen per opening or fold, kept in memory until the phone is fully
open or shut and never saved or sent. Anything else is a security bug.

## What Foldate may do with sound

The Microphone permission is optional and there for one thing: Android's `Visualizer`, which looks at what the phone plays, for
the cover screen's Music modes (`app/src/main/java/app/foldate/sound/SoundSource.kt`). It runs only while the cover screen or
its preview is on and something plays. Foldate never opens the microphone, and never records, saves or sends sound. Anything
else is a security bug.

## Releases

Releases are built, tested and signed by GitHub Actions from a version tag
([release.yml](.github/workflows/release.yml)). Building and signing are separate jobs: the one that runs the build and
its plugins never sees the signing key, and the one with the key runs only Android's signing tools. The workflow refuses
an APK signed with any key but Foldate's release key, and every action it uses is pinned to an exact commit. Each release
lists its APK's SHA-256. The app checks downloads against the one GitHub records, refuses an update that has none, and
hands the rest to Android, which only accepts updates signed with the same key. Installing by itself is off until turned on,
waits a day after a release so a bad one can be taken back first, and asks GitHub again right before installing.
