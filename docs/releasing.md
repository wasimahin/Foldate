# Releasing Foldate

Releases are built and signed by GitHub Actions when a version tag is pushed. The app's in-app updater reads
[GitHub Releases](https://github.com/wasimahin/Foldate/releases): it offers the newest release whose APK is newer
than the installed version, and pre-releases (tags with a hyphen, like `v0.5.0-beta.1`) only to people who keep
**Include beta versions** on in About.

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

Without `keystore.properties` or the secrets, release builds fall back to the debug key. Those are fine for testing
but can't update, or be updated by, properly signed releases.

## Each release

1. Update `versionCode` (always +1) and `versionName` in `app/build.gradle.kts`.
2. Move the `Unreleased` notes in `CHANGELOG.md` under the new version and date.
3. Commit, then tag and push:

   ```bash
   git tag v0.4.0-beta.1
   git push origin main --tags
   ```

4. The **Release** workflow tests, builds and signs the APK, and creates a **draft** release with
   `Foldate-<version>.apk` and `SHA256SUMS.txt`. Check it, paste the changelog notes, and publish. The app sees it
   only once it's published.

The tag (without the `v`) must match `versionName`: the updater compares the tag with the installed version.
