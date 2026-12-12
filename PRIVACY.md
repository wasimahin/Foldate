# Privacy

**Foldate collects nothing.** No analytics, no ads, no account, no crash reporting. Everything it measures stays on
your phone.

## Network

Foldate's only network use is checking for updates: it asks `api.github.com` for this project's release list and,
if you choose to update, downloads the APK from GitHub. GitHub sees the request like any web request (your IP
address and that it came from Foldate). Turn it off in **About > Check for updates when I open Foldate**.

## Permissions

| Permission | Why |
|---|---|
| Display over other apps | Draws the fold and unfold animation over the app you're using |
| Foreground service | Keeps following the hinge while you use other apps |
| Internet | Update checks and downloads from GitHub, nothing else |
| Install apps | Installs an update you've chosen; Android asks you to confirm each one |
| Wake lock | Keeps a Lab recording going while the phone is folded (only when you start one) |
| App list (launchable apps only) | The Fit tab shows which of your apps fill the inner screen |
| Shizuku (optional) | Reads the fold lines of the system log and switches screens early. Only if you install Shizuku and allow Foldate |

## Data on your phone

Settings, the Hinge probe's timeline and Lab recordings are stored in Foldate's own storage. They leave the phone
only if you copy or share them yourself. Uninstalling Foldate deletes them.
