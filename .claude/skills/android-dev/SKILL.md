---
name: android-dev
description: Build, test and verify Herdroid on a local machine - Gradle tasks, Robolectric/Roborazzi screenshot tests, fixtures and fake servers, local emulator and adb checks, R8 keep rules, the Compose rules this app follows. Use for any code change, bug fix, failing build or UI verification in this repo.
---

# Android development in Herdroid

Read `AGENTS.md` and the relevant part of `docs/HANDOFF.md` first. Stack: Kotlin, Compose + Material 3, AGP with built-in Kotlin, version catalog (`gradle/libs.versions.toml`), manual DI (`AppContainer`, no Hilt), kotlinx.serialization, JSch for SSH, ConnectBot termlib for the terminal, Glance widget, JUnit4 + Robolectric + Roborazzi.

## Absolute rules
1. Do not touch the Gradle wrapper, signing, `applicationId`, the versionCode scheme or tool versions (AGP, Gradle, Kotlin, Compose BOM, compileSdk) unless the task is about that.
2. Compile after every change; fix the first error only; three failures on one error means stop and rethink.
3. Never delete or loosen a test to get green.
4. Never commit secrets, keystores, tokens, IPs, hostnames, real names or real data. The repo is public.
5. Never contact a real Herdr machine from tests or agent sessions: fixtures and the fakes in `app/src/test/java/dev/dickey/herdroid/testing/`, or a throwaway container.
6. Ask before adding a dependency, a Google/Firebase SDK or a permission; put the reason in the commit message.
7. Unit tests run unminified and cannot see R8. If you add anything created by name (manifest component, `Class.forName`, Worker, widget receiver) add a keep rule in `app/proguard-rules.pro` and run the release gate (`release` skill).
8. "Done" for UI means measured on an emulator; for a release, the minified build launched. Write "not verified: needs a phone" for the rest.

## The loop
1. Read only the functions you will change. State the cause or plan in one sentence.
2. Wire shape for a Herdr call: find it in the fake servers/fixtures (`FakeCoreServer`, `FakeTuiServer`, `Fixtures`), or capture it from a throwaway Herdr host. Never guess.
3. Branching logic goes in a pure Kotlin file with a JVM test; composables only draw (`*Content` stateless, thin `*Route`). Effect and `remember` keys must be value-equal; `AndroidView` factories run once.
4. Narrow runs while iterating, then the full set:
   ```bash
   ./gradlew testDebugUnitTest --tests '*SpacesTest'
   ./gradlew testDebugUnitTest assembleDebug assembleRelease -Proborazzi.test.verify=true
   ```
   With Docker: `scripts/docker-gradle.sh quick` while iterating, `scripts/docker-gradle.sh` before a merge (HANDOFF section 4).
5. UI changes: add or update a Roborazzi test (both themes), re-record only intended goldens (`-Proborazzi.test.record=true`), open the PNGs and look. Demo mode (`demo/DemoBackend`) must show the feature.
6. Emulator check: `scripts/emu.sh install|launch|ui|shot|log` (plain adb, see HANDOFF section 4). Measure from `ui.xml` bounds; Pixel 6 is 1080x2400 at 2.625 px/dp.
7. Add bullets under `## Unreleased` in CHANGELOG.md (detail) and RELEASE_NOTES.md (brief) for anything a user sees. Commit small; do not push.
8. Report: cause, files, commands and last output line, emulator numbers, what is not verified.

## Rules of thumb that cost us before
- Insets: edge-to-edge, `adjustResize`, one root `safeDrawing` padding. A root `Surface` is needed or text defaults to black on black.
- Roborazzi/Robolectric do not model keyboard, insets, touch, Doze, Keystore or launcher widgets; Robolectric reports the IME visible from first composition. Use the emulator.
- Keystore: let `Cipher` choose the GCM IV (a caller IV is rejected on a real device; JVM tests hide it).
- Android drops activity launches from the background: hold the intent, notify, launch on foreground.
- `PendingIntent` for install sessions: explicit component, `FLAG_MUTABLE`. Notification actions use private explicit intents.
- Glance sessions do not re-run `provideGlance`; read a `StateFlow` inside `provideContent`.
- Android 17 needs `ACCESS_LOCAL_NETWORK` for any LAN host, including `10.0.2.2`.
- Remote scripts the app runs must leave stderr empty on success (the SSH reader discards the answer otherwise) and work under dash and bash; every variable value is a separate quoted argument (`ShellQuote`).
- Debug builds have per-machine signing keys: `adb uninstall` before installing a differently signed build.
- A small machine OOMs on parallel Gradle plus emulator: one build at a time, `--max-workers=4`; a cancelled CI run is an OOM.
- Compiler warnings: grep `^w:` after a screen and clean the new ones.

## Optional remote build host
`BUILD_HOST=user@host scripts/remote-gradle.sh <gradle args>` runs Gradle in the CI image on a Docker machine over SSH; `scripts/start-emu-container.sh` and `scripts/remote-emu.sh` do the same for an emulator container. Remote commands always go through `ssh host bash -s` (the remote login shell may not be bash). Start your own emulator container, never use one you did not create. On a laptop skip all of this.
