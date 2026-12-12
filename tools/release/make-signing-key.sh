#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Creates Foldate's release signing key outside the repository, then copies it (base64) to the clipboard for the
# FOLDATE_KEYSTORE_BASE64 GitHub secret. keytool asks for the password itself: this script never sees or stores it.
#
# Usage: tools/release/make-signing-key.sh [path]      (default: ~/foldate-release.jks)
set -euo pipefail

KEY="${1:-$HOME/foldate-release.jks}"
REPO_URL="https://github.com/wasimahin/Foldate/settings/secrets/actions/new"

if [ -e "$KEY" ]; then
  echo "$KEY already exists. Not overwriting it: replacing a published key breaks updates for everyone."
  exit 1
fi

# Find a keytool that works. On a Mac without Java, /usr/bin/keytool is only a placeholder that asks you to install
# Java, so try JAVA_HOME and Android Studio's own Java first, and anything on the PATH only if it actually runs.
KEYTOOL=""
for candidate in \
  "${JAVA_HOME:+$JAVA_HOME/bin/keytool}" \
  "/Applications/Android Studio.app/Contents/jbr/Contents/Home/bin/keytool" \
  "$(command -v keytool || true)"; do
  if [ -n "$candidate" ] && [ -x "$candidate" ] && "$candidate" -help >/dev/null 2>&1; then
    KEYTOOL="$candidate"
    break
  fi
done
if [ -z "$KEYTOOL" ]; then echo "keytool not found. Install Android Studio or a JDK, then run this again."; exit 1; fi

echo "Creating $KEY."
echo "Choose a long password and save it in your password manager first. keytool asks for it twice."
echo
# The certificate says only "Foldate": it's readable from every APK, so it carries no personal name.
"$KEYTOOL" -genkeypair -keystore "$KEY" -storetype PKCS12 -alias foldate \
  -keyalg RSA -keysize 4096 -validity 36500 -dname "CN=Foldate, O=Foldate"
chmod 600 "$KEY"

if command -v pbcopy >/dev/null; then
  base64 -i "$KEY" | tr -d '\n' | pbcopy
  where="It's on your clipboard now"
else
  where="Get it with: base64 -w0 \"$KEY\""
fi

cat <<MSG

Done. Now:

1. Back up $KEY (a password manager attachment and an offline copy).
   If it's lost, nobody can update Foldate; they'd have to uninstall and reinstall.

2. Add four secrets at $REPO_URL
     FOLDATE_KEYSTORE_BASE64     the key, base64-encoded. $where.
     FOLDATE_KEYSTORE_PASSWORD   the password you chose
     FOLDATE_KEY_ALIAS           foldate
     FOLDATE_KEY_PASSWORD        the same password

3. Clear the clipboard afterwards: pbcopy < /dev/null
MSG
