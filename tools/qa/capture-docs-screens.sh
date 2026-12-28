#!/usr/bin/env bash
set -euo pipefail
mkdir -p captured-screens
adb install android/app/build/outputs/apk/debug/app-debug.apk
adb install android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell "pm disable-user --user 0 'com.newera.app.test/com.headswap.desk.qa.FullscreenCallerFixture'"
adb shell "pm disable-user --user 0 'com.newera.app.test/com.headswap.desk.qa.VdmImeFixture'"
adb shell "pm disable-user --user 0 'com.newera.app.test/com.headswap.desk.qa.VirtualDeviceLockFixture'"
adb shell "pm disable-user --user 0 'com.newera.app.test/com.headswap.desk.qa.VoiceFixture\$Search'"
adb shell "pm disable-user --user 0 'com.newera.app.test/com.headswap.desk.qa.VoiceFixture\$Chat'"
adb shell "pm disable-user --user 0 'com.newera.app.test/com.headswap.desk.qa.MixToneActivity'"
adb shell "pm disable-user --user 0 'com.newera.app.test/com.headswap.desk.qa.DesktopKnobTarget'"
adb shell "pm disable-user --user 0 'com.newera.app.test/com.headswap.desk.qa.KnobTarget01'"
adb shell "pm disable-user --user 0 'com.newera.app.test/com.headswap.desk.qa.KnobTarget02'"
adb shell "pm disable-user --user 0 'com.newera.app.test/com.headswap.desk.qa.KnobTarget03'"
adb shell "pm disable-user --user 0 'com.newera.app.test/com.headswap.desk.qa.KnobTarget04'"
adb shell "pm disable-user --user 0 'com.newera.app.test/com.headswap.desk.qa.KnobTarget05'"
adb shell "pm disable-user --user 0 'com.newera.app.test/com.headswap.desk.qa.KnobTarget06'"
adb shell "pm disable-user --user 0 'com.newera.app.test/com.headswap.desk.qa.KnobTarget07'"
adb shell "pm disable-user --user 0 'com.newera.app.test/com.headswap.desk.qa.KnobTarget08'"
adb shell "pm disable-user --user 0 'com.newera.app.test/com.headswap.desk.qa.KnobTarget09'"
adb shell "pm disable-user --user 0 'com.newera.app.test/com.headswap.desk.qa.KnobTarget10'"
adb shell "pm disable-user --user 0 'com.newera.app.test/com.headswap.desk.qa.KnobTarget11'"
adb shell "pm disable-user --user 0 'com.newera.app.test/com.headswap.desk.qa.KnobTarget00'"
for mode in desktop launcher; do
  adb shell am instrument --no-hidden-api-checks -w -e probe "capture-$mode" com.newera.app.test/com.headswap.desk.qa.CompatibilityProbe | tee "captured-screens/$mode.log"
  grep -q 'INSTRUMENTATION_CODE: -1' "captured-screens/$mode.log"
  adb exec-out run-as com.newera.app cat "files/newera-$mode.png" > "captured-screens/newera-$mode.png"
  test -s "captured-screens/newera-$mode.png"
done
