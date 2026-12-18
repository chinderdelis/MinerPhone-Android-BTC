# MinerPhone Original — Specification

Status: current implementation baseline. This document describes the app as
implemented in this repository and the constraints it must keep.

## 1. Purpose

MinerPhone Original is an original Android Bitcoin solo-mining ("lottery
mining") app focused on sustained CPU efficiency, thermal stability, device
portability and a clear UI.

The primary measure of success is sustained operation without thermal
shutdowns, unsafe battery discharge or payout mistakes. Solo mining is
probabilistic; the app makes no promise of finding a block or of profit.

## 2. Non-goals

- No `x86_64` package.
- No root requirement and no dependency on device-side charging/root tooling.
- No wallet management, private-key handling, exchange or payment features.
- No cloud mining and no remote control commands.
- No hosted CI required; local scripts are the source of truth.
- No per-model settings or hardcoded assumptions about a particular device.

## 3. Functional requirements

### 3.1 Mining

- SHA-256d with per-job midstate reuse.
- Configurable CPU workers with disjoint nonce residue classes.
- Native ARMv8 SHA-2 backends with runtime verification and benchmarking:
  two-lane path as the default, three-lane path selected only if it passes
  digest/target checks and measures sufficiently faster.
- Portable native backend for other ARM devices; pure-Kotlin fallback if the
  native library cannot be loaded or fails the self-test.
- Backend self-test at startup and on demand.
- Per-worker, aggregate, CPU and (when present) GPU hashrate.
- Offline benchmark that submits nothing to a pool.

### 3.2 Stratum and payout safety

- Plain TCP Stratum V1: subscribe, authorize, suggest difficulty, job
  notifications and share submission.
- Pool-assigned difficulty is authoritative.
- Primary pool plus optional backup pool with automatic failover.
- Bounded outgoing share queue and pending-share handling.
- Job and share telemetry: connection state, job id, difficulty, submitted,
  accepted, rejected, unknown/dropped and block candidates.
- Bitcoin address validation for Base58Check and Bech32 addresses, with optional
  pool worker suffix.
- Fail-closed payout check: every job's coinbase transaction must pay at least
  the configured minimum share to the configured address; jobs below the
  threshold are refused.
- QR wallet input: Camera2 + ZXing scanner and a pure parser accepting bare
  addresses, BIP21 `bitcoin:` URIs, JSON wallet-like fields and address tokens
  in plain text; candidates are validated before use.

### 3.3 Service lifecycle and persistence

- Foreground service (`dataSync`) with persistent notification and explicit
  Stop action.
- Partial wake lock while mining; mining continues with the display off
  subject to Android/OEM restrictions.
- Thermal pause keeps the service and wake lock alive; manual Stop is
  definitive.
- No automatic restart after force-stop, reboot or process death.
- Persisted pool configuration, worker/display settings, MQTT settings and
  lifetime statistics. Pool and MQTT passwords are stored locally in
  SharedPreferences; the app does not upload them through telemetry.

### 3.4 Thermal and power control

- CPU/battery/Android thermal signals with fallbacks when a signal is missing.
- Default thresholds: throttle at 82 °C, pause at 85 °C, restore at ≤75 °C;
  battery moderate/severe/stop thresholds at 44/46/54 °C; 60 s throttle
  restore cooldown; 5 min thermal pause cooldown.
- Power guard based on charger presence, battery current and voltage; weak
  charger/unsafe discharge can throttle or pause and restore safely.
- UI and notification show paused state and reason.

### 3.5 UI

Five Material 3 sections:

- **Dashboard**: status, hashrate, workers, shares, block candidates, thermal
  pause state, lifetime hashes.
- **Mining**: worker settings, self-test, offline benchmark, per-worker rates.
- **Pool**: primary/backup pool settings, wallet address and QR scan,
  minimum payout share, live job/share state.
- **Diag**: job/share/thermal/power diagnostics and device capabilities.
- **Settings**: screen behaviour, MQTT/Home Assistant settings, runtime/about
  information and an Experimental section for the off-by-default GPU add-on.

### 3.6 Optional MQTT

- Plain TCP MQTT publish-only telemetry (`mqtt://` or `tcp://`), disabled by
  default.
- Optional Home Assistant discovery entities.
- No TLS, no remote commands.

## 4. Architecture

```text
app
  MainActivity.kt / Compose UI and QrScanActivity
  service/        foreground service, notification, wake lock
  config/         persisted settings and statistics
  device/         adaptive workers and CPU frequency monitor
  mining/         native/GPU miner factories and JNI wrappers
  thermal/        thermal monitoring and controller
  power/          power monitoring and guard controller
  mqtt/           MQTT publisher, connection tester, settings UI
core
  crypto/         SHA-256, Bitcoin address scripts, wallet QR parser
  mining/         job model, header, coinbase payout, engine, coordinator, benchmark, watchdog
  stratum/        protocol, client, session and failover
  thermal/        thermal policy
  power/          power guard
  device/         worker planner, worker budget, adaptive worker policy
  mqtt/           MQTT config, discovery and telemetry payloads
native
  C++17 JNI SHA-256d backends, portable/ARMv8 paths and experimental GPU compute path
```

The UI does not own mining state: the service owns the engine and the UI
observes snapshots/commands.

## 5. Device support

The app must work across Android devices from legacy ARMv7 to current ARM64
hardware, with throughput scaling by hardware. No single device is the
reference target. The generic path must remain functional on unknown devices;
there is no per-model settings or hardcoded device profile.

Capabilities and fallbacks:

- ABI and SHA-2 HWCAP: native ARMv8 path when available, portable native path
  otherwise, Kotlin fallback if native self-test fails.
- Available CPUs/affinity/topology: conservative worker recommendation, with
  user override.
- CPU thermal zones, battery temperature, power-supply current/voltage and
  Android thermal status: available signals are combined; missing signals use
  the fallbacks above.
- Camera: optional for QR scanning; scanning permission is requested at use.

## 6. Originality and licensing

- Original codebase; MIT licence.
- No upstream application source code is included.
- No affiliation with other miner projects, pool operators or hardware
  vendors.
- Third-party libraries are listed in [THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md).
