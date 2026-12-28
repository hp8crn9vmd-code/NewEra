#!/usr/bin/env bash
set -euo pipefail
mkdir -p captured-screens
adb install android/app/build/outputs/apk/debug/app-debug.apk
adb install android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
for mode in desktop launcher; do
  adb shell am instrument --no-hidden-api-checks -w -e probe "capture-$mode" com.newera.app.test/com.headswap.desk.qa.CompatibilityProbe | tee "captured-screens/$mode.log"
  grep -q 'INSTRUMENTATION_CODE: -1' "captured-screens/$mode.log"
  adb exec-out run-as com.newera.app cat "files/newera-$mode.png" > "captured-screens/newera-$mode.png"
  test -s "captured-screens/newera-$mode.png"
done
