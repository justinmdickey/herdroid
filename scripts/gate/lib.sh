# Helpers for driving the app on an emulator and a throwaway Herdr host. Source it: . scripts/gate/lib.sh
# Output (screenshots, the signed APK, the throwaway key) goes to build/gate, which git ignores.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}" ANDROID_SERIAL="${ANDROID_SERIAL:-emulator-5554}"
export PATH="$ANDROID_HOME/platform-tools:$PATH"
OUT="$ROOT/build/gate"; mkdir -p "$OUT"
APP=dev.dickey.herdroid
HOST="${GATE_HOST:-herdroid-gate-core}" PORT="${GATE_PORT:-22025}"

emu() { "$ROOT/scripts/emu.sh" "$@"; }
# every text on the screen with its bounds, one per line
list() { emu ui | python3 -c "
import re,sys
for n in re.findall(r'<node [^>]*>',sys.stdin.read()):
  t=re.search(r' text=\"([^\"]*)\"',n)[1] or re.search(r'content-desc=\"([^\"]*)\"',n)[1]
  e='EditText' in n
  if t or e: print(('[edit] ' if e else '')+t[:110], re.search(r'bounds=\"([^\"]+)\"',n)[1])"; }
# centre of the Nth thing whose text starts with $1
at() { emu ui | python3 -c "
import re,sys
k=int(sys.argv[2])
for n in re.findall(r'<node [^>]*>',sys.stdin.read()):
  if re.search(r'(text|content-desc)=\"%s'%re.escape(sys.argv[1]),n):
    k-=1
    if k==0:
      a=list(map(int,re.findall(r'\d+',re.search(r'bounds=\"([^\"]+)\"',n)[1]))); print((a[0]+a[2])//2,(a[1]+a[3])//2); break" "$1" "${2:-1}"; }
tap() { local p; p="$(at "$@")"; echo "tap $1 -> ${p:-NOT FOUND}"; [ -n "$p" ] || return 0; emu tap $p; sleep 2; }   # NOT FOUND = you are on another screen
hold() { local p; p="$(at "$@")"; echo "hold $1 -> ${p:-NOT FOUND}"; [ -n "$p" ] || return 0; adb shell input swipe $p $p 900; sleep 3; }
typed() { emu text "$1"; sleep 1; }
key() { emu key "$1"; sleep 1; }
shot() { emu shot "$OUT/$1.png"; }   # then LOOK at it
home() { key HOME; sleep 1; }
back() { adb shell am start -n $APP/.MainActivity >/dev/null 2>&1; sleep 2; }
# from any screen to a tab: the app comes back where it was left, so step back until the tabs show
tab() { local i; back; for i in 1 2 3 4; do list | grep -q '^Machines ' && break; key BACK; done; back; tap "$1"; }
crash() { echo "crash: [$(adb logcat -b crash -d)]"; echo "fatal: [$(adb logcat -d | grep -E 'FATAL|E AndroidRuntime' || true)]"; }

# the app's notifications: title, text, buttons
alerts() { adb shell dumpsys notification --noredact | python3 -c "
import re,sys
t=sys.stdin.read().split('Notification List:')[-1].split('mArchive')[0]
for r in t.split('NotificationRecord(')[1:]:
  if 'pkg=$APP' not in r: continue
  g=lambda k:(re.search(k+r'=String \((.*?)\)\n',r) or [0,''])[1]
  print('   alert:',g('android.title'),'|',g('android.text'),'|',re.findall(r'\"([^\"]+)\" -> PendingIntent',r))"; }
shade() { adb shell cmd statusbar expand-notifications; sleep 2; }
unshade() { adb shell cmd statusbar collapse; }
# a button in the open shade; with two alerts Android folds them together and the buttons are not there
press() { local p; p="$(emu ui | python3 -c "
import re,sys
for m in re.finditer(r'<node [^>]*?text=\"([^\"]*)\"[^>]*?bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"',sys.stdin.read()):
  if m[1].lower()==sys.argv[1].lower(): print((int(m[2])+int(m[4]))//2,(int(m[3])+int(m[5]))//2); break" "$1")"; echo "press $1 -> ${p:-NOT FOUND}"; [ -z "$p" ] || emu tap $p; sleep 1; }

# a command on the throwaway host, as its user
on() { docker exec -u tester -w /home/tester "$HOST" bash -c "$1"; }
answers() { on 'cat /tmp/answers 2>/dev/null' | sed 's/^/   /'; }
