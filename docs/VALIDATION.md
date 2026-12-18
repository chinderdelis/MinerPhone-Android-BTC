# MinerPhone Original — Validation Notes

This document records automated checks and historical device observations for
MinerPhone Original. It is about the app, not about a particular phone, tablet
or vendor configuration. Measurements from one development device describe
that hardware only and are not guarantees for other devices.

## Build and test commands

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
bash ./gradlew :core:test :app:lintDebug :app:assembleDebug
```

Native host tests (portable path):

```bash
ANDROID_HOME=/path/to/android-sdk bash tools/test-native.sh
```

The native script can also be run through Gradle:

```bash
bash ./gradlew testNative
```

Device checks are performed with a debug APK installed over ADB:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Automated coverage

- `:core:test` covers SHA-256d/header logic, Stratum protocol/session behavior,
  share handling, coinbase payout parsing, Bitcoin address validation, wallet
  QR parsing, thermal policy, power guard, worker planning, adaptive worker
  policy, watchdog and MQTT payload/discovery code.
- `:app:lintDebug` checks the Android app and manifest. The current baseline
  passes with 0 lint errors; remaining warnings are informational (dependency
  update notices, intentionally excluded ABI/ChromeOS notice, hardware-ID use
  for the MQTT client ID and string literals in the QR scanner).
- Native host suites: 3/3 suites pass (SHA-256 vectors, Bitcoin header vectors
  and mining differential/target vectors).
- ARM64 device tests (cross-compiled native test binaries run on a development
  ARM64 device) previously passed SHA-256 compression/round differentials and
  prefilter differentials.

## QR wallet input

Automated tests cover `WalletQrParser` for legacy Base58Check addresses,
Bech32 addresses, worker suffixes, BIP21 `bitcoin:` URIs, JSON payloads, plain
text and invalid/non-Bitcoin input. Candidates are validated through
`AddressScript` before being accepted.

On-device checks confirmed:

- the Pool screen exposes **Scan wallet QR code**;
- the scanner activity requests camera permission and opens the Camera2
  preview/ZXing decode loop;
- a real Bitcoin wallet QR code scanned with the camera populated the pool
  username field;
- the SharedPreferences fallback path parses a scanned payload, updates the
  field, shows a status message and removes the temporary preference after use.

Remaining QR validation: other devices/cameras, degraded or rotated QR codes
in poor lighting, and the camera-permission-denied flow on device.

## Payout and Stratum validation

- Address validation covers mainnet Base58Check and Bech32 formats, including
  pool worker suffixes.
- `CoinbasePayout` parses the coinbase transaction outputs and compares the
  payout to the configured script. The coordinator refuses jobs whose payout
  is below the configured minimum share; the service refuses to start with an
  invalid username/address.
- Historical validation against a public Stratum V1 solo pool:
  - after fixing Stratum `prevhash` 4-byte word ordering, a transparent proxy
    capture and a direct pool connection accepted 5/5 submitted shares at
    difficulty 1 with 0 rejected;
  - a sampled job's coinbase contained the configured P2WPKH payout output
    plus the witness-commitment `OP_RETURN`;
  - no private key or wallet management is involved; the operator must control
    the configured receive address.

Re-checking share acceptance and coinbase payout against other Stratum V1
pools is still useful; only one pool family has been validated.

## Thermal and power validation

- Unit tests cover thermal throttling/pause/resume, pause cooldown, battery
  thresholds and power-guard throttle/pause/restore logic.
- Historical on-device checks used the Android thermal-service override to
  force MODERATE and SEVERE statuses: worker counts stepped down, a thermal
  pause held for the full cooldown without stopping the service, and mining
  resumed and restored workers when the override was cleared.
- Weak-charger behaviour was observed on a development device: with too many
  workers a USB charger could not sustain the load, the power guard paused
  mining and resumed after the current recovered. The behaviour depends on the
  charger, cable and device power path; use an adequate charger.

## Performance measurements

Throughput depends on the device, its thermal state and its power path, so no
measured numbers from individual devices are kept in this repository. Validate
performance on your own hardware with the built-in offline benchmark and
diagnostics.

The GPU add-on is experimental and off by default. The end-to-end effect of the
GPU sidecar (sustained rate, accepted GPU-found share, thermal behaviour) still
needs validation on several devices before any claim is made.

## MQTT telemetry validation

Unit tests cover broker URI parsing, topic construction, telemetry JSON,
Home Assistant discovery payloads, worker fields and best-share difficulty.

Manual validation against a real MQTT broker confirmed QoS 1 publish and
`PUBACK`, retained `online`/`offline` availability, live state JSON updates and
Home Assistant discovery/config topics. The retained discovery burst required
raising the Paho inflight window from 10 to 50 so the initial QoS 1 messages
were delivered. The broker was on a local/trusted network; MQTT transport in
the app is plaintext TCP without TLS.

## Remaining validation

- `armeabi-v7a` startup and mining on a real ARMv7 device through the portable
  backend.
- Additional ARM64 devices across vendors/OEMs, including thermal sensor
  variations and different charger behaviour.
- Experimental GPU sidecar: sustained rate, accepted share from a GPU batch,
  thermal/power gate behavior and clean fallback.
- The postponed local mock-pool test for the native pair/mining path.
- Release signing decision and a signed release smoke test.

## Known limitations

- Solo mining is probabilistic; no block or profit is guaranteed.
- The release APK is unsigned by default.
- Stratum V1 and MQTT are plaintext TCP without TLS; do not expose them to
  untrusted networks.
- The app does not automatically restart after reboot/force-stop.
- No fiat price/pool-stats screen, `x86_64` package, translations or widgets
  are included in this baseline.
