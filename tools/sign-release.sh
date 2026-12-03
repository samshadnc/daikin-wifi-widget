#!/usr/bin/env bash
# Re-sign the release APK with signing-key rotation, so installs signed with an older key update in place
# (keeping their data). Reads the private properties file used by the Gradle build:
#   $DAIKIN_KEYSTORE or ~/.config/daikin-control/keystore.properties
# Needs: storeFile, storePassword, keyAlias, keyPassword; for rotation also lineageFile, oldStoreFile,
# oldStorePassword, oldKeyAlias, oldKeyPassword. Without rotation entries it just verifies the APK.
#
# Usage: tools/sign-release.sh [path/to/app-release.apk]
#
# Copyright (c) 2026 Mohamed Samshad. All rights reserved. See LICENSE.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
APK="${1:-$ROOT/app/build/outputs/apk/release/app-release.apk}"
PROPS="${DAIKIN_KEYSTORE:-$HOME/.config/daikin-control/keystore.properties}"
SDK="${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' "$ROOT/local.properties" 2>/dev/null)}"
APKSIGNER="$(ls -d "$SDK"/build-tools/*/apksigner | sort -V | tail -1)"
[ -f "$APK" ] || { echo "APK not found: $APK (run ./gradlew assembleRelease first)"; exit 1; }
[ -f "$PROPS" ] || { echo "Signing properties not found: $PROPS"; exit 1; }
prop() { sed -n "s/^$1=//p" "$PROPS"; }

if [ -n "$(prop lineageFile)" ]; then
  "$APKSIGNER" sign \
    --ks "$(prop oldStoreFile)" --ks-key-alias "$(prop oldKeyAlias)" \
      --ks-pass "pass:$(prop oldStorePassword)" --key-pass "pass:$(prop oldKeyPassword)" \
    --next-signer \
    --ks "$(prop storeFile)" --ks-key-alias "$(prop keyAlias)" \
      --ks-pass "pass:$(prop storePassword)" --key-pass "pass:$(prop keyPassword)" \
    --lineage "$(prop lineageFile)" --rotation-min-sdk-version 28 \
    "$APK"
  echo "Signed with key rotation: $APK"
fi
"$APKSIGNER" verify --print-certs "$APK" | grep -E "Signer .*(DN|SHA-256)"
sha256sum "$APK"
