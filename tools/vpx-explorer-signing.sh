#!/usr/bin/env bash
# Run on your trusted SSH host; do not commit the generated key or password.
set -euo pipefail
umask 077
repo=frostaz6/vpinball
dir="${VPX_EXPLORER_SIGNING_DIR:-$HOME/.local/share/vpx-explorer/signing}"
key="$dir/vpx-explorer.p12"
pass="$dir/keystore-password"
for tool in keytool openssl gh base64; do
  command -v "$tool" >/dev/null || { echo "Missing required command: $tool" >&2; exit 1; }
done
gh auth status >/dev/null
mkdir -p "$dir"
chmod 700 "$dir"
if [[ -e "$key" && ! -s "$pass" ]]; then
  echo "Existing key has no password file; recover the original password, do not generate a replacement." >&2
  exit 1
fi
if [[ ! -s "$pass" ]]; then
  openssl rand -hex 32 > "$pass"
fi
chmod 600 "$pass"
if [[ ! -e "$key" ]]; then
  keytool -genkeypair -storetype PKCS12 -keystore "$key" -alias vpx-explorer \
    -keyalg RSA -keysize 3072 -validity 10000 -storepass:file "$pass" \
    -dname "CN=VPX Explorer, O=VPX Explorer"
fi
chmod 600 "$key"
keytool -list -keystore "$key" -storepass:file "$pass" -alias vpx-explorer
base64 < "$key" | tr -d '\n' | gh secret set VPX_EXPLORER_KEYSTORE --repo "$repo"
# keytool reads the password file's first line; send exactly the password, not the file's newline.
tr -d '\r\n' < "$pass" | gh secret set VPX_EXPLORER_KEYSTORE_PASSWORD --repo "$repo"
echo "Persistent signing key retained in $dir (back up both files securely)."
echo "Repository secrets configured. Starting release workflow."
gh workflow run vpinball.yml --repo "$repo" --ref mobile-table-explorer
