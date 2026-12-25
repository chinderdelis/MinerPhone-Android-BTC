# MinerPhone

An Android app for Bitcoin **solo mining** (also called "lottery mining") on
ordinary phones and tablets. It runs on 32-bit ARMv7 devices and on 64-bit ARM
(ARM64) devices, including current flagships, and it does not need root.

> **Pre-release (0.2.0-r2).** The app builds, passes its automated tests and has
> mined with accepted shares on test hardware. Several areas are not validated
> yet; see [Status](#status).

![ARMv8 engine settings](docs/screenshots/settings-engine.png)

## Why solo mining on a phone

Solo mining means your phone hashes block headers and submits any result that
meets the pool's difficulty. Finding a full Bitcoin block is extremely unlikely
for a single phone: expect no income. If a block is found, the reward is paid
by the coinbase transaction of that block to the Bitcoin address you configured.
The app never holds keys, wallets or funds.

## Features

### Mining

- **Stratum V1** client over plain TCP, with a primary pool and an optional
  backup pool and automatic failover.
- **SHA-256d** mining with several worker threads. Each worker takes chunks of
  one shared nonce range, so no work is repeated.
- **Backends**, picked automatically and verified before use:
  - ARMv8 SHA-2 instructions on ARM64, in a 2-way or 3-way form;
  - NEON and ARMv8-crypto kernels for 32-bit ARMv7 devices;
  - a portable C++ path;
  - a pure-Kotlin fallback if the native library is unavailable or fails its
    self-test.
- **ARMv8 engine setting** (Settings → Mining): *Auto*, *2-way* or *3-way*.
  *Auto* runs a short benchmark at each start, alternating the two variants
  over several rounds and taking the median, and keeps 3-way only if it is at
  least 5% faster. A forced 3-way still has to pass its digest checks first.
- **Worker calibration** measures how many workers the device sustains.
- **Experimental GPU mining** (off by default) runs next to the CPU workers on
  its own thread, using its own verified OpenCL or OpenGL ES compute path. If
  the GPU fails verification, the app mines on the CPU only.

### Payout protection

- Each job's coinbase transaction is decoded and checked. Jobs that do not pay
  your address at least the **minimum payout share** (default 98%) are refused.
- Your address is validated as Base58Check (legacy) or Bech32 (native segwit),
  including a worker suffix when the pool uses one.
- The address can be read from a **Bitcoin QR code** with the camera (Camera2
  and ZXing) or typed in. BIP21 `bitcoin:` URIs are accepted.

### Keeping the device safe

- A **foreground service** keeps mining alive with a partial wake lock and a
  persistent notification. Manual stop is final; a thermal pause keeps the
  service alive.
- **Thermal protection** reads CPU and battery temperature and Android thermal
  status. It lowers the worker count, pauses mining and resumes after a
  cooldown.
- **Power guard** pauses or reduces mining on weak chargers and on unsafe
  battery discharge.
- **Adaptive workers** (optional) lower the worker count when the chip is hot
  and clocks drop.
- Optional **priority boost** for mining threads, and optional *keep screen
  on*.

### Monitoring and integration

- Dashboard with hashrate, worker status, temperatures, accepted and rejected
  shares, best difficulty and total hashes; a short hashrate history chart.
- Diagnostics: backend self-test, offline benchmark, job and share details.
- Optional **MQTT** telemetry with **Home Assistant discovery**. Plain TCP, no
  TLS, publish-only. Disabled by default.
- Optional **start on boot**, off by default.
- English user interface.

## Install

1. Download the APK from [Releases](../../releases) and check it against the
   `.sha256` file published with it.
2. Allow installation from the app you opened the file with, then install.
3. Open the app, go to the **Pool** tab and set:
   - the pool host and port (the defaults point to a public pool);
   - your **own** Bitcoin address as the user name. Do not use an example
     address from a tutorial, because its private key is public.
4. Go to **Home** and press **Start**.

Requirements: Android 6.0 or newer (`minSdk 23`), `arm64-v8a` or `armeabi-v7a`.
Application id: `com.minerphone.original.r2`.

## Build from source

You need JDK 17, Android SDK 35, NDK 27.0.12077973 and CMake 3.22.1.

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
bash ./gradlew :core:test :app:lintDebug :app:assembleRelease
ANDROID_HOME=$ANDROID_HOME bash tools/test-native.sh
```

Without a `signing.properties` file the release build is signed with the
debug key. Create your own signing configuration for any distribution.

The project is split into three modules:

- `core`: pure Kotlin, with Stratum, mining, payout, power and thermal policy,
  MQTT and the tests for them;
- `native`: JNI bridge, CMake, SHA-256 kernels and host tests;
- `app`: Compose UI, foreground service, Android sensors and persistence.

## Status

Verified:

- unit tests for `core`, host tests for the native code, lint without errors,
  debug and release builds;
- mining against a public pool with accepted shares on ARM64 test hardware;
- the 32-bit ARMv7 kernels checked on ARM64 hardware by running the 32-bit
  binaries.

Not verified yet:

- real ARMv7 hardware, and Android 6 and 7 devices;
- sustained throughput of the GPU path, and its thermal impact;
- QR scanning, reboot resume and MQTT with the shrunk release build, on more
  than one device;
- a broad range of vendors, thermal sensors and chargers.

Details are in [NOTE.md](NOTE.md) and in [docs/](docs/).

## Limits

- Solo mining is a lottery. No block, share rate or profit is guaranteed.
- Mining heats the device and uses battery. The protections may pause or slow
  mining.
- Stratum and MQTT run over plain TCP without TLS. Do not expose them to an
  untrusted network.
- There is no `x86_64` build and no wallet, key or exchange management.
- The app does not restart mining after a force-stop, and on boot only if you
  enable that option.

## Documentation

- [NOTE.md](NOTE.md): project status and next steps.
- [docs/SPEC.md](docs/SPEC.md): behaviour specification.
- [docs/PARITY.md](docs/PARITY.md): feature status.
- [docs/VALIDATION.md](docs/VALIDATION.md): validation approach.
- [docs/PLATFORM-NOTES.md](docs/PLATFORM-NOTES.md): Android platform notes.
- [docs/MQTT.md](docs/MQTT.md): MQTT and Home Assistant.
- [docs/4WAY-GO-NO-GO.md](docs/4WAY-GO-NO-GO.md): ARMv8 multi-way decision.
- [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md): libraries used.

## Licence and credits

MIT, see [LICENSE](LICENSE). Uses Eclipse Paho (MQTT) and Google ZXing (QR
codes). See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

This is an independent implementation. It is not affiliated with any mining
pool, hardware vendor or Bitcoin project.

Maintained by [Antonino Albanese (chinderdelis)](https://github.com/chinderdelis).

## In italiano

MinerPhone è un'app Android per il **solo mining Bitcoin** (lotteria) su
telefoni e tablet comuni, da ARMv7 a ARM64, senza root.

- Pool Stratum V1 con backup automatico; mining SHA-256d con più worker.
- Motori ARMv8 SHA-2 (2 o 3 vie), kernel NEON per ARMv7, fallback portabile e
  Kotlin, tutti verificati prima dell'uso. Impostazione *Auto / 2-way / 3-way*.
- Verifica della coinbase: i job che non pagano al tuo indirizzo almeno la quota
  minima (98% di default) vengono scartati.
- Indirizzo da QR code o digitato. Usa un **tuo** indirizzo, mai uno di esempio.
- Protezione termica e power guard, servizio in primo piano, MQTT/Home Assistant
  opzionale, GPU sperimentale disattivata di default.

Scarica l'APK dalle Releases; per compilare vedi la sezione *Build from source*.
Nessun dato di prestazione di un singolo dispositivo è riportato nel repository.
