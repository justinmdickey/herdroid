---
name: release
description: Cut a Herdroid release - rename Unreleased in CHANGELOG.md and RELEASE_NOTES.md, run the release gate (minified build signed with a throwaway key, launched on a local emulator), annotated tag, GitHub Actions signed APK. Use whenever asked to release, tag, ship or publish a Herdroid version, or to verify a release build.
---

# Release Herdroid

Full background: `docs/HANDOFF.md` sections 5 and 6. Do not push or tag unless the owner asked for a release, or gave a standing yes (`docs/agent-memory/release-automatically.md`). A pushed tag is never moved; a bad release is fixed with the next patch.

## 0. Pick the version
`git describe --tags --abbrev=0`, read `## Unreleased` in CHANGELOG.md. Features = minor, fixes only = patch. versionCode = MAJOR*10000 + MINOR*100 + PATCH (comes from the tag in CI; never edit it).

## 1. Preconditions
```bash
git status --short            # clean
git fetch --tags && git log --oneline -5
./gradlew testDebugUnitTest   # green (or ci/gradle-retry.sh testDebugUnitTest)
```
Main CI must be green for the commit you tag (check on GitHub; `gh run list --limit 3` if `gh` is set up).

## 2. Notes in both files
- `CHANGELOG.md`: rename `## Unreleased` to `## X.Y.Z`, detailed, plain English, what the user sees and what is not verified. Add a fresh empty `## Unreleased` above only if the repo's current convention does (look at git history of the file).
- `RELEASE_NOTES.md`: rename its `## Unreleased` to `## X.Y.Z`. 2-5 one-line user-facing bullets. A user-visible fix with no bullet gets one.
- `./gradlew testDebugUnitTest --tests '*ReleaseNotesTest*'` must pass (it fails when a CHANGELOG version has no notes section).
- `git commit -am "Release X.Y.Z"` (keep the repo-local git identity; do not change it).

## 3. Release gate (about 3 minutes; never skip)
After a full `scripts/docker-gradle.sh`, `scripts/gate/install.sh` does all of this up to the crash check. By hand:
```bash
./gradlew assembleRelease
APK=$(ls app/build/outputs/apk/release/*.apk | head -1)
scripts/check-release-dex.sh app/build/outputs/apk/release app/build/outputs/mapping/release/seeds.txt \
  dev/dickey/herdroid/update/UpdateInstallReceiver dev/dickey/herdroid/notify/AlertReceiver dev/dickey/herdroid/notify/WatchService \
  dev/dickey/herdroid/widget/HerdroidWidgetReceiver androidx/work/impl/WorkDatabase_Impl
# throwaway key, never the release key
T=$(mktemp -d); BT=$ANDROID_HOME/build-tools/37.0.0
keytool -genkeypair -keystore $T/t.jks -alias t -keyalg RSA -keysize 2048 -validity 30 -storepass throwaway -keypass throwaway -dname CN=throwaway
$BT/zipalign -f 4 "$APK" $T/aligned.apk
$BT/apksigner sign --ks $T/t.jks --ks-pass pass:throwaway --key-pass pass:throwaway --out $T/signed.apk $T/aligned.apk
adb devices                                   # a local emulator must be up (HANDOFF section 4)
adb uninstall dev.dickey.herdroid || true     # release applicationId has no .debug suffix
adb install -g $T/signed.apk
adb logcat -c; scripts/emu.sh launch dev.dickey.herdroid; sleep 6
adb logcat -b crash -d                        # must be empty
adb logcat -d | grep -E "FATAL|E AndroidRuntime" # must be empty
scripts/emu.sh shot $T/first.png              # LOOK at it: the first screen rendered
```
Then drive the app a little: Spaces tab, open the demo from the empty state, open an agent, Settings. If the change touched SSH, serialization, notifications or the terminal, also connect to a throwaway Herdr test host (AGENTS.md) on the release build. Any crash: stop, fix, restart the gate.
Use the `.apk` produced by the same commit you will tag. Delete `$T` afterwards.

## 4. Tag and push (on the owner's go or standing yes)
```bash
awk '/^## X.Y.Z/{f=1;next} /^## /{f=0} f' RELEASE_NOTES.md | sed '/./,$!d' > /tmp/notes.txt   # the bullets of that section; check them
git tag -a vX.Y.Z --cleanup=verbatim -F /tmp/notes.txt
git push origin main vX.Y.Z
```
The tag message is the RELEASE_NOTES section body (it becomes the GitHub release body that the in-app updater shows), not the CHANGELOG.

## 5. Watch it
`release.yml` builds the signed APK from the Actions secrets (the keystore exists nowhere else) and creates the release with `herdroid-X.Y.Z.apk` and `.sha256`. A flaky plugin download: re-run the job. Report "out" only when the release page shows both assets and is not a prerelease. If no run started after the first push into a new repo, re-push the tag.
