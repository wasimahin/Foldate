# Privacy

**Foldate collects nothing.** No analytics, no ads, no account, no crash reporting. Everything it measures stays on
your phone.

## Network

Foldate's only network use is checking for updates: it asks `api.github.com` for this project's release list and,
if you choose to update, downloads the APK from GitHub. It checks when you open Foldate and, while the animation is
on, at most once a day in the background. GitHub sees the request like any web request (your IP address and that it
came from Foldate). Turn it off in **About > Check automatically**.

## Permissions

| Permission | Why |
|---|---|
| Display over other apps | Draws the fold and unfold animation over the app you're using |
| Foreground service | Keeps following the hinge while you use other apps |
| Internet | Update checks and downloads from GitHub, nothing else |
| Install apps | Installs an update you've chosen; Android asks you to confirm each one |
| Notifications (optional) | Shows that the fold animation is on, with a Turn off button, and tells you when an update is out. Foldate asks once |
| Run in the background (optional) | Stops battery saving from closing Foldate and its animation. Only if you tap **Keep it running** |
| App list (launchable apps only) | Side Home shows your apps, and the Split tab lets you pick apps to pair |
| Accessibility service, "Foldate split screen" (optional) | For Side Home: reads where windows are, which app each belongs to (its package name) and the split divider's controls; draws a bar under each half of a split and passes a tap on a bar on to the app under it; and plays the drag or tap that places Side Home or works the divider, only when you swipe up a bar or tap the tile. It doesn't read what apps show and never types. With the bars off and the tile out of Quick Settings, it receives nothing. Only if you turn it on in Accessibility settings |
| Shizuku (optional) | Reads the fold lines of the system log and switches screens early. Nothing else. Only if you install Shizuku and allow Foldate |

## Data on your phone

Settings, your app pairs and the apps you've opened from Side Home (for its dock) are stored in Foldate's own
storage. Foldate never sends them anywhere. Android's own backup (to your Google account, or to a new phone when you
move over) includes Foldate's settings and pairs, as it does for other apps' settings, if you have backup turned on.
Uninstalling Foldate deletes them from the phone.
