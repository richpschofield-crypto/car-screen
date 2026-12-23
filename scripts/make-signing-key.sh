#!/bin/bash
# Makes a new, private signing key for the app. Run it once, outside the project folder:
#   bash scripts/make-signing-key.sh /some/private/folder
# It writes signing-key.txt (add its contents to GitHub as the secret SIGNING_KEY, keep the file private
# and never add it to the project) and prints the fingerprint that Google's map key needs.
set -euo pipefail
out=${1:?Give a private folder to put the key in}
mkdir -p "$out"
test ! -e "$out/signing-key.txt" || { echo "There's already a key in $out"; exit 1; }
umask 077
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
export KEYPASS; KEYPASS=$(openssl rand -hex 24)
keytool -genkeypair -keystore "$tmp/release.jks" -storetype PKCS12 -alias carscreen -keyalg RSA -keysize 4096 \
  -validity 18250 -dname "CN=Car Screen" -storepass:env KEYPASS -keypass:env KEYPASS 2>/dev/null
printf '%s.%s' "$KEYPASS" "$(base64 < "$tmp/release.jks" | tr -d '\n')" > "$out/signing-key.txt"
keytool -list -v -keystore "$tmp/release.jks" -storepass:env KEYPASS 2>/dev/null | grep -E 'SHA1:|SHA256:'
