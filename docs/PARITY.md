# MinerPhone Original — Feature and Parity Status

Status values used below:

- **Implemented**: present in the codebase.
- **Validated**: covered by automated tests and/or on-device checks as noted
  in [Validation](VALIDATION.md).
- **Needs validation**: implemented but validation is still incomplete,
  especially across the ARMv7-to-ARM64 device range.
- **Experimental**: available behind an off-by-default switch.
- **Deferred / Not planned**: outside the current baseline.

This document tracks the current app status; earlier parity migration tables
are superseded.

## Mining and crypto

| Feature | Status |
| --- | --- |
| SHA-256d mining with per-job midstate reuse | Implemented, validated |
| Portable native backend (ARMv7 fallback) | Implemented, needs device validation |
| ARMv8 SHA-2 2-way backend | Implemented, validated on ARM64 hardware |
| ARMv8 SHA-2 3-way backend | Implemented, validated; selected only if benchmarked faster |
| ARMv8 SHA-2 4-way backend | Deferred (no-go; see [decision record](4WAY-GO-NO-GO.md)) |
| Pure-Kotlin fallback miner | Implemented, unit tested |
| Backend self-test and runtime selection | Implemented |
| Offline benchmark | Implemented |
| Disjoint worker nonce classes | Implemented, tested |
| Per-worker and aggregate hashrate | Implemented |
| CPU/GPU hashrate split in UI and telemetry | Implemented (GPU is experimental) |
| Experimental GPU sidecar (OpenCL/GLES compute) | Experimental, off by default; needs validation |
| Measured worker/lane auto-tuning | Not included (experiment discarded; see NOTE.md) |
| OpenCL/GPU as default mining path | Not planned for baseline |
| Hexagon/DSP backend | Not planned |

## Stratum, shares and payout

| Feature | Status |
| --- | --- |
| Plain TCP Stratum V1 subscribe/authorize/suggest difficulty | Implemented |
| Pool-assigned difficulty authoritative | Implemented |
| Primary and backup pool with automatic failover | Implemented |
| Bounded share queue and pending-share handling | Implemented |
| Job and share telemetry | Implemented |
| Share accepted/rejected/unknown outcomes | Implemented |
| Block-candidate detection | Implemented |
| Bitcoin address validation (Base58Check, Bech32, worker suffix) | Implemented, unit tested |
| Coinbase payout verification with minimum share threshold | Implemented, unit tested |
| Wallet QR scan (Camera2 + ZXing) and parser | Implemented, unit tested and on-device checked |
| Real-pool share acceptance | Validated historically against a Stratum V1 solo pool |
| TLS / Stratum V2 | Not planned |

## Thermal and power

| Feature | Status |
| --- | --- |
| Battery temperature policy | Implemented, unit tested |
| CPU thermal sensor via sysfs | Implemented with fallback |
| Android thermal status | Implemented with fallback |
| 82 °C throttle, 85 °C pause, restore at ≤75 °C | Implemented, unit tested |
| 5-minute pause cooldown | Implemented, unit tested |
| Throttle restore cooldown | Implemented, unit tested |
| Service survives thermal pause | Implemented |
| Power guard for weak chargers and unsafe discharge | Implemented, unit tested |
| Power-guard worker restore | Implemented, unit tested |
| Adaptive worker controller | Implemented; multi-device behaviour needs validation |
| CPU frequency monitoring | Implemented |
| Root/charging-module thermal control | Not planned / unsupported |

## Device support

| Feature | Status |
| --- | --- |
| `arm64-v8a` package | Implemented |
| `armeabi-v7a` package | Implemented, startup/mining validation pending |
| `x86_64` package | Not planned |
| CPU detection and worker recommendation | Implemented, generic |
| Missing thermal/power sensor fallbacks | Implemented |
| Per-device profiles or hardcoded model assumptions | Not included |
| Multi-device validation across vendors/OEMs | Pending |

## UI and product

| Feature | Status |
| --- | --- |
| Material 3 UI with Dashboard, Mining, Pool, Diag, Settings | Implemented |
| Worker controls (max/auto/priority boost) | Implemented |
| Screen auto / keep-screen-on setting | Implemented |
| Offline benchmark and self-test UI | Implemented |
| QR wallet scan button and status message | Implemented |
| Foreground service, wake lock and notifications | Implemented |
| Persistent Stop action | Implemented |
| Thermal pause countdown and reason | Implemented |
| Lifetime statistics and best-share difficulty | Implemented |
| Block-candidate notification/UI | Implemented |
| Pool statistics fetch and fiat price display | Not included |
| Multi-language UI and widgets | Deferred |

## Telemetry

| Feature | Status |
| --- | --- |
| Optional MQTT TCP telemetry (publish only) | Implemented, unit tested and manually checked |
| Home Assistant discovery | Implemented, manually checked |
| TLS / remote commands | Not planned |

## Service and persistence

| Feature | Status |
| --- | --- |
| Settings and lifetime statistics persistence | Implemented |
| Last block candidate persistence | Implemented |
| Watchdog for stalled mining/pool | Implemented, unit tested |
| Restart after reboot or force-stop | Not planned |
| Local build/test scripts | Implemented |
| Hosted CI | Not required |

## Release criteria and open validation

- No per-model settings or hardcoded device assumptions.
- No root or device-side tooling dependency.
- Automated checks pass for core, native host and lint/build.
- Validation remaining: ARMv7 startup/mining, broader ARM64/OEM coverage,
  experimental GPU sidecar end-to-end, postponed local mock-pool test and a
  release signing decision.

See [Validation notes](VALIDATION.md) for evidence and open items.
