# Releasing Foldate

Releases are built and signed by GitHub Actions when a version tag is pushed. The app's in-app updater reads
[GitHub Releases](https://github.com/wasimahin/Foldate/releases): it offers the newest release whose APK is newer
than the installed version, and pre-releases (tags with a hyphen, like `v0.5.0-beta.1`) only to people who keep
**Include betas** on in About.

## One-time setup: the signing key

Android only installs an update if it's signed with the same key as the installed app. **Lose the key and nobody
can update; they'd have to uninstall and reinstall.** Make it once, keep it out of the repository, and back it up
(a password manager and an offline copy).

1. Create the key. The script runs `keytool`, which asks for a password (use a long one), saves the key as
   `~/foldate-release.jks`, and copies it base64-encoded for step 3:

   ```bash
   tools/release/make-signing-key.sh
   ```

2. For local release builds, create `keystore.properties` in the project folder (it's gitignored):

   ```properties
   storeFile=/Users/you/foldate-release.jks
   storePassword=...
   keyAlias=foldate
   keyPassword=...
   ```

3. For GitHub Actions, add four repository secrets (Settings > Secrets and variables > Actions > New repository
   secret):

   | Secret | Value |
   |---|---|
   | `FOLDATE_KEYSTORE_BASE64` | the output of `base64 -i ~/foldate-release.jks` |
   | `FOLDATE_KEYSTORE_PASSWORD` | the keystore password |
   | `FOLDATE_KEY_ALIAS` | `foldate` |
   | `FOLDATE_KEY_PASSWORD` | the key password (the same as the keystore password unless you chose another) |

4. After the first release, pin the key: the workflow's summary shows the signing certificate's SHA-256. Add it as
   a repository **variable** (Settings > Secrets and variables > Actions > Variables) named `FOLDATE_CERT_SHA256`.
   From then on the workflow refuses to publish an APK signed with any other key.

Without `keystore.properties`, local release builds fall back to the debug key. Those are fine for testing
but can't update, or be updated by, properly signed releases: anyone with a debug-signed copy uninstalls it once and
installs a release, and from then on updates install in place.

## Each release

1. Update `versionCode` (always +1) and `versionName` in `app/build.gradle.kts`.
2. Move the `Unreleased` notes in `CHANGELOG.md` under a heading for the new version, `## [0.4.0] - 2026-12-20`.
   Those notes become the release's notes, which the app shows when it offers the update, and again as **What's new**
   once it's installed (the build copies them into the app). Start them with a sentence or two on what matters most to
   someone who uses Foldate: that's what the update notification says, up to about 180 characters.
3. Commit, then tag and push:

   ```bash
   git tag v0.4.0
   git push origin main v0.4.0
   ```

4. The **Release** workflow checks that the tag matches `versionName` and that the changelog has the version's
   notes, then runs three jobs. **build** runs the unit tests and makes an unsigned APK (`-Pfoldate.unsigned`), with no
   secrets. **sign** signs it with Android's own tools and checks the key; it's the only job that gets the key, and it
   runs none of this repository's code. **publish** makes the release, with `Foldate-<version>.apk` and `SHA256SUMS.txt`.
   If any check fails, nothing is published.

Tags with a hyphen (`v0.5.0-beta.1`) are published as pre-releases, which the app offers only to people who keep
**Include betas** on in About.

## How people get it

- Foldate looks for updates when it's opened or comes back to the front, and about twice a day in the background. When a
  newer release is out it shows a notification with an **Update** button (one, and one reminder five days later), a line in
  Side Home and on the Fold animation tile, and the update prompt when the app opens.
- **Update** downloads the APK from the release, checks it against the SHA-256 GitHub records for it, and hands it to
  Android's installer. The first time, Android asks to let Foldate install apps; after that it doesn't ask. Foldate opens
  again on **What's new**.
- With **Update by itself** on, a release at least 24 hours old installs while the phone lies idle, and a notification says
  what's new. If it hasn't after four days, or Android wants a tap, Foldate shows the usual notification instead.
- Android installs it only if it's signed with the same key as the installed copy.

## Taking a release back

If a release turns out bad, within the first 24 hours nobody has it by itself yet: delete the release on GitHub, or edit it
and delete its APK. Foldate asks GitHub again right before installing, so it reaches no one else. Android doesn't go back to
an older version, so people who have it already need a fix with a higher `versionCode`.
