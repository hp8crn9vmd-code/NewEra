#!/usr/bin/env bash
# Builds the adapted DriveDeck companion in CI, signed with the same key as NewEra.
# The companion checks that the host app has the same signature, so a DriveDeck signed by
# another key cannot embed NewEra's displays.
# Usage: ci-build.sh <keystore> <output-dir>
# Env: DRIVEDECK_KEY_ALIAS, DRIVEDECK_STORE_PASSWORD, DRIVEDECK_KEY_PASSWORD, GH_TOKEN, ANDROID_HOME, JAVA_HOME
set -euo pipefail
keystore="$1"; out="$2"
here="$(cd "$(dirname "$0")" && pwd)"
tmp="$(mktemp -d)"
original_sha=$(python3 -c "import sys; sys.path.insert(0, '$here'); import profiles; print(profiles.CURRENT.original_sha256)")

# The original DriveDeck 0.6.9 code331 from its author's release; picked by its pinned SHA-256.
gh release download stable-code331 -R RotkivKiv/DriveDeck-Updates -p '*.apk' -D "$tmp/original"
original=""
for f in "$tmp"/original/*.apk; do
  if [ "$(sha256sum "$f" | cut -d' ' -f1)" = "$original_sha" ]; then original="$f"; fi
done
[ -n "$original" ] || { echo "::error::No DriveDeck APK in stable-code331 matches $original_sha"; exit 1; }

curl -fsSL -o "$tmp/apktool_3.0.3.jar" https://github.com/iBotPeaches/Apktool/releases/download/v3.0.3/apktool_3.0.3.jar

python3 "$here/build.py" --original "$original" --work "$tmp/work" --jdk "$JAVA_HOME" \
  --sdk "$ANDROID_HOME" --apktool "$tmp/apktool_3.0.3.jar" --keystore "$keystore"
mkdir -p "$out"
cp "$tmp"/work/DriveDeck-HeadSwap-*-code*.apk "$out"/
rm -rf "$tmp"
ls -l "$out"
