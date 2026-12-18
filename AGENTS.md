# AGENTS.md

Read [NOTE.md](NOTE.md) first: current state, verification and open items.
Keep it updated at the end of every session so any coding agent can resume.

## Fixed rules

- The app UI is **English only**; do not add translated `res/values-*` strings.
- Commit messages and notes must be readable without chat history.

## Build and test

Use JDK 17 and Android SDK 35:

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
bash ./gradlew :app:assembleDebug :core:test :app:lintDebug
```

Native host tests:

```bash
ANDROID_HOME=/path/to/android-sdk bash tools/test-native.sh
```

Before committing, run the Gradle command above (or at least `:core:test` and
`:app:lintDebug`) and check `git status` so no build artifacts or secrets are
staged.

## Device testing

The app is generic: it must run from legacy 32-bit ARMv7 phones to current
ARM64 flagships, with throughput scaling by hardware. No single device is the
project reference and the app must not gain per-model settings, profiles or
hardcoded device assumptions. Validate on whatever test devices are available
across that range (ARMv7 portable path and ARM64 SHA-2 paths).

- App id: `com.minerphone.original.r2`.
- Service: `.service.MiningService` (foreground, `specialUse` on Android 14+, `dataSync` before).
- Connect over USB or wireless ADB: `adb connect <host>:<port>` and use
  `adb -s <serial>`.
- Useful read-only commands:
  - `adb shell dumpsys activity services com.minerphone.original.r2`
  - `adb shell dumpsys power | grep -i MinerPhone`
  - `adb shell dumpsys notification --noredact | grep -A80 com.minerphone.original.r2`
  - `adb logcat -b events -v epoch | grep -E 'screen_toggled|power_screen_state'`
- The service is not exported; start/stop it from the app UI.
- App settings live in the app's private storage (`shared_prefs`). Never commit
  them. Root access is not required or assumed.

## Documentation

- `README.md` is the user-facing app guide: overview/how it works, strengths,
  supported hardware, requirements, build/install steps, usage, known
  limitations/TODO, licence and credits, plus a short Italian section at the end.
- `docs/` documents the app, not a particular phone/tablet model, ROM or device
  configuration. Do not add device model names, personal paths, private IP
  addresses, credentials or device-side tooling instructions.
- Keep docs and `NOTE.md` updated when app behavior or validation status changes.
- Only document features, commands and results verified in the repository or
  measured locally. Distinguish verified facts from pending validation.

## Conventions

- Kotlin official style, Compose Material 3.
- Do not add comments unless they explain non-obvious constraints.
- Keep foreground-service and wake-lock semantics intact: thermal pause keeps
  the service alive; manual stop is definitive.
- Never commit pool credentials, keystores, tokens, device preferences or
  measurements of a single device.
- No per-model settings or hardcoded device assumptions.

## Commit style

Use a short imperative subject, for example:

- `Document QR wallet validation`
- `Rewrite project documentation for the Android app`

Commit only when the user asks. Do not push unless explicitly requested, and
never change repository visibility without explicit confirmation.
