#!/bin/bash
# In the GitHub build: turns the SIGNING_KEY secret back into a key file for signing the app.
set -euo pipefail
key=$(printf '%s' "${SIGNING_KEY:-}" | tr -d '[:space:]')
if [[ "$key" != *.* ]]; then
  echo "::error::The SIGNING_KEY secret is missing. Make one with scripts/make-signing-key.sh, then add it under Settings > Secrets and variables > Actions."
  exit 1
fi
echo "::add-mask::${key%%.*}"
umask 077
{ printf '%s' "${key#*.}" | base64 -d > "$RUNNER_TEMP/release.jks" 2>/dev/null; } || true
SIGNING_PASSWORD=${key%%.*} keytool -list -keystore "$RUNNER_TEMP/release.jks" -storepass:env SIGNING_PASSWORD -alias carscreen > /dev/null ||
  { echo "::error::The SIGNING_KEY secret isn't complete. Copy the whole of signing-key.txt again."; exit 1; }
{ echo "SIGNING_FILE=$RUNNER_TEMP/release.jks"; echo "SIGNING_PASSWORD=${key%%.*}"; } >> "$GITHUB_ENV"
