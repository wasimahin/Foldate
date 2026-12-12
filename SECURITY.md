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

It resets the screen state if the app stops responding, dies or disconnects. Anything that lets it do more is a
security bug.
