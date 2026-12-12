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
| Wake lock | Keeps a Lab recording going while the phone is folded (only when you start one) |
| App list (launchable apps only) | The Fit tab shows which of your apps fill the inner screen, and the Split tab lets you pick apps to pair |
| Shizuku (optional) | Reads the fold lines of the system log and switches screens early. Only if you install Shizuku and allow Foldate |

## Data on your phone

Settings, your app pairs, the Hinge probe's timeline and Lab recordings are stored in Foldate's own storage. They leave the phone
only if you copy or share them yourself. Uninstalling Foldate deletes them.
