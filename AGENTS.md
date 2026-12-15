# Herdroid

Native Android client for Herdr (coding-agent multiplexer). Package `dev.dickey.herdroid`. Read `README.md` first.

## Build and test

`./gradlew testDebugUnitTest assembleDebug assembleRelease` (CI runs the same through `ci/gradle-retry.sh`). Run the minified release before trusting a change that touches SSH or serialization: R8 strips classes JSch loads by name (`app/proguard-rules.pro`).

## Rules

- Public repo: no IPs, hostnames, tailnet names, keys or tokens in code, tests or docs (`RepoHygieneTest` checks).
- New server kinds implement `HerdrBackend` and plug into `BackendFactory`; screens never know which kind they talk to.
- Screens are stateless `*Content` composables fed plain data (so Roborazzi needs no container) plus a thin `*Route` that wires the app container.
- Design language: the shared design system (dark surfaces, one accent, Inter, 8 dp grid). Colours only from `ui/theme`. Minimal words in the UI.
- Do not tag or push unless asked. Versions come from the tag via `-PversionName` and `-PversionCode`.
