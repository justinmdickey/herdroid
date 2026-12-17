#!/usr/bin/env bash
# The release gate, first half: check the minified APK, sign it with a throwaway key, install it, launch it, look for a crash.
# Needs a finished build (scripts/docker-gradle.sh), a running emulator, build-tools 37.0.0 and a JDK 17 or 21.
set -euo pipefail
. "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
cd "$ROOT"
BT="$ANDROID_HOME/build-tools/37.0.0"
scripts/check-release-dex.sh app/build/outputs/apk/release app/build/outputs/mapping/release/seeds.txt \
  dev/dickey/herdroid/update/UpdateInstallReceiver dev/dickey/herdroid/notify/AlertReceiver dev/dickey/herdroid/notify/WatchService \
  dev/dickey/herdroid/widget/HerdroidWidgetReceiver androidx/work/impl/WorkDatabase_Impl
[ -f "$OUT/throwaway.jks" ] || keytool -genkeypair -keystore "$OUT/throwaway.jks" -alias t -keyalg RSA -keysize 2048 -validity 365 \
  -storepass throwaway -keypass throwaway -dname CN=throwaway 2>/dev/null
"$BT/zipalign" -f 4 app/build/outputs/apk/release/app-release-unsigned.apk "$OUT/aligned.apk"
"$BT/apksigner" sign --ks "$OUT/throwaway.jks" --ks-pass pass:throwaway --key-pass pass:throwaway --out "$OUT/signed.apk" "$OUT/aligned.apk"
adb uninstall $APP >/dev/null 2>&1 || true
adb install -g "$OUT/signed.apk" | tail -1
adb logcat -c; emu launch $APP | tail -1; sleep 8
crash
