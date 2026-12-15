#!/usr/bin/env bash
# Drive an emulator whose adb lives INSIDE a container on the build host (see start-emu-container.sh). Same verbs as emu.sh; `install`
# first copies the APK there (scp + docker cp), because adb in the container cannot see local files.
#   BUILD_HOST=user@host EMU_CONTAINER=<app>-emu scripts/remote-emu.sh install app/build/outputs/apk/debug/app-debug.apk
#   scripts/remote-emu.sh ui | shot out.png | tap X Y | text WORD | key BACK | launch PKG | log [PKG] | adb <any adb args>
# Every remote command goes through `bash -s` on stdin (the build host's login shell may be fish). NEVER point this at a shared
# or pre-existing emulator container (e.g. the owner's pi-emu): start your own with start-emu-container.sh.
set -eu
: "${BUILD_HOST:?set BUILD_HOST=user@build-host}"
C=${EMU_CONTAINER:-$(basename "$(cd "$(dirname "$0")/.." && pwd)")-emu}
SDK=${EMU_SDK_DIR:-/opt/sdkx}
ADB="$SDK/platform-tools/adb"
PORT=${ADB_SERVER_PORT:-15037}
rsh() { ssh "$BUILD_HOST" bash -s; }
dx() { # docker exec with properly quoted args, sent over stdin
  { printf 'docker exec -i -e ANDROID_ADB_SERVER_PORT=%q %q' "$PORT" "$C"; printf ' %q' "$@"; printf '\n'; } | rsh; }
case "${1:-}" in
  install)
    scp -q "$2" "$BUILD_HOST:/tmp/$C-install.apk"
    printf 'docker cp /tmp/%s-install.apk %s:/tmp/install.apk && rm -f /tmp/%s-install.apk\n' "$C" "$C" "$C" | rsh
    dx "$ADB" install -r -t -g /tmp/install.apk ;;
  adb) shift; dx "$ADB" "$@" ;;
  shot) dx "$ADB" exec-out screencap -p > "$2" ;;
  ui)   dx "$ADB" shell uiautomator dump /sdcard/ui.xml >/dev/null; dx "$ADB" exec-out cat /sdcard/ui.xml ;;
  launch) dx "$ADB" shell monkey -p "$2" -c android.intent.category.LAUNCHER 1 >/dev/null && echo "launched $2" ;;
  tap)    dx "$ADB" shell input tap "$2" "$3" ;;
  text)   dx "$ADB" shell input text "$2" ;;      # spaces -> %s; "%23" does not decode (no #); sleep 1 after TAB/focus changes
  key)    dx "$ADB" shell input keyevent "KEYCODE_$2" ;;
  log)    if [ -n "${2:-}" ]; then dx "$ADB" logcat -d -t 400 --pid="$(dx "$ADB" shell pidof "$2" | tr -d '\r')"; else dx "$ADB" logcat -d -t 400; fi ;;
  clear)  dx "$ADB" shell pm clear "$2" ;;
  uninstall) dx "$ADB" uninstall "$2" ;;
  *) sed -n 2,6p "$0"; exit 2 ;;
esac
