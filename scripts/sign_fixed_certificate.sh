#!/usr/bin/env bash
# Re-sign a CI-built Offline Road Tracker APK with the one fixed signing
# certificate, so the SHA-1 fingerprint registered with Google for the
# optional Drive backup never changes between builds.
#
# The keystore and its password live OUTSIDE this repository (default:
# ~/workspace/offline-road-tracker-signing/, mode 700/600) and must never
# be committed, pasted into chat, or uploaded anywhere. Override the
# location with ORT_SIGNING_DIR if the signing folder moves.
#
# Usage: scripts/sign_fixed_certificate.sh <input.apk> <output.apk>
set -euo pipefail

INPUT="${1:?usage: sign_fixed_certificate.sh <input.apk> <output.apk>}"
OUTPUT="${2:?usage: sign_fixed_certificate.sh <input.apk> <output.apk>}"
SIGNING_DIR="${ORT_SIGNING_DIR:-$HOME/workspace/offline-road-tracker-signing}"
KEYSTORE="$SIGNING_DIR/offline-road-tracker.keystore"
PASSWORD_FILE="$SIGNING_DIR/keystore-password.txt"
ALIAS="offline-road-tracker"

[ -f "$KEYSTORE" ] || { echo "keystore not found: $KEYSTORE" >&2; exit 1; }
[ -f "$PASSWORD_FILE" ] || { echo "password file not found" >&2; exit 1; }
[ -f "$INPUT" ] || { echo "input apk not found: $INPUT" >&2; exit 1; }

[ -d "$HOME/jdk/bin" ] && PATH="$HOME/jdk/bin:$PATH"
BUILD_TOOLS="$(ls -d "$HOME"/android-sdk/build-tools/*/ 2>/dev/null | sort -V | tail -1)"
ZIPALIGN="${ZIPALIGN:-${BUILD_TOOLS}zipalign}"
APKSIGNER="${APKSIGNER:-${BUILD_TOOLS}apksigner}"

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

# Strip the CI debug signature (v1 files) without touching stored entries
# such as resources.arsc, which must stay uncompressed and 4-byte aligned.
cp "$INPUT" "$WORK/stripped.apk"
zip -q -d "$WORK/stripped.apk" \
  'META-INF/*.SF' 'META-INF/*.RSA' 'META-INF/*.DSA' 'META-INF/*.EC' \
  'META-INF/MANIFEST.MF' || true

"$ZIPALIGN" -f -p 4 "$WORK/stripped.apk" "$WORK/aligned.apk"

"$APKSIGNER" sign \
  --ks "$KEYSTORE" \
  --ks-key-alias "$ALIAS" \
  --ks-pass "file:$PASSWORD_FILE" \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --v3-signing-enabled true \
  --v4-signing-enabled false \
  --out "$OUTPUT" \
  "$WORK/aligned.apk"

"$ZIPALIGN" -c -p 4 "$OUTPUT"
"$APKSIGNER" verify --verbose --print-certs "$OUTPUT" | grep -E "Verified using|certificate SHA-1"
echo "signed: $OUTPUT"
