# Project status

Read this file and [AGENTS.md](AGENTS.md) before changing the project.

## Current state

- Branch `main`. App id `com.minerphone.original.r2`, version `0.2.0-r2`,
  `minSdk 23`, `targetSdk 35`, ABIs `armeabi-v7a` and `arm64-v8a`.
- Features: Stratum V1 with failover, verified ARMv7 and ARMv8 backends, payout
  check against the coinbase, QR wallet scanning, thermal and power protection,
  foreground service, MQTT and Home Assistant telemetry, experimental GPU
  sidecar, ARMv8 engine choice (Auto / 2-way / 3-way).
- The UI is English only.

## Verification

```bash
bash ./gradlew :core:test :app:lintDebug :app:assembleDebug :app:assembleRelease
bash tools/test-native.sh
```

Automated tests pass. The release APK is minified (R8) and signed with the
release key of the project maintainer; see the release notes.

## Open items

1. Validate on real ARMv7 hardware and on Android 6 and 7.
2. Validate the GPU sidecar: sustained throughput, accepted GPU-found shares,
   thermal behaviour. Keep it off by default until then.
3. Validate QR scanning, reboot resume and MQTT with the minified release build
   on more than one device.
4. Align the older documents in `docs/` with the current behaviour.

## Notes for contributors

- Keep device model names, local paths, IP addresses and credentials out of the
  repository and out of commit messages.
- Do not add per-device settings or hardcoded device assumptions.
- Do not lower the power guard or thermal thresholds without a battery-risk
  review.
- Use your own Bitcoin address for any real mining; never commit one.
