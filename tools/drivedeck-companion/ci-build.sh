#!/usr/bin/env bash
# Produces the adapted DriveDeck companion signed with the same key as NewEra.
# The companion checks that the host app has the same signature, so a DriveDeck signed by
# another key cannot embed NewEra's displays.
#
# The original DriveDeck 0.6.9 code331 release is no longer published, so this takes the
# adapted code334 APK from the HeadSwap Desktop 0.6.13 release (pinned SHA-256 below, the
# same build described in README.md), removes its signature and signs it with the NewEra key.
# Usage: ci-build.sh <keystore> <output-dir>
# Env: DRIVEDECK_KEY_ALIAS, DRIVEDECK_STORE_PASSWORD, DRIVEDECK_KEY_PASSWORD, GH_TOKEN, ANDROID_HOME, JAVA_HOME
set -euo pipefail
keystore="$1"; out="$2"
name="DriveDeck-HeadSwap-0.6.9-code334.apk"
expected="7cde71424f2d70b505033ee2e246101bc31c66f8de67493e533d5593817aa356"
bt="$ANDROID_HOME/build-tools/36.0.0"
tmp="$(mktemp -d)"

gh release download v0.6.13 -R SadykovIV/headswap_desk -p "$name" -D "$tmp"
actual=$(sha256sum "$tmp/$name" | cut -d' ' -f1)
[ "$actual" = "$expected" ] || { echo "::error::$name has SHA-256 $actual, expected $expected"; exit 1; }

cp "$tmp/$name" "$tmp/unsigned.apk"
zip -q -d "$tmp/unsigned.apk" 'META-INF/*.SF' 'META-INF/*.RSA' 'META-INF/*.EC' 'META-INF/*.DSA' 'META-INF/MANIFEST.MF' || true
"$bt/zipalign" -f -p 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
mkdir -p "$out"
"$JAVA_HOME/bin/java" -jar "$bt/lib/apksigner.jar" sign --ks "$keystore" --ks-key-alias "$DRIVEDECK_KEY_ALIAS" \
  --ks-pass env:DRIVEDECK_STORE_PASSWORD --key-pass env:DRIVEDECK_KEY_PASSWORD --out "$out/$name" "$tmp/aligned.apk"
"$JAVA_HOME/bin/java" -jar "$bt/lib/apksigner.jar" verify --print-certs "$out/$name" | grep -i "certificate SHA-256"
badging=$("$bt/aapt" dump badging "$out/$name")
grep -q "package: name='ru.drivedeck.headswap' versionCode='334'" <<<"$badging"
grep -q "uses-permission: name='com.headswap.desk.permission.EMBED_DISPLAY'" <<<"$badging"
rm -rf "$tmp"
ls -l "$out"
