# ARMv8 Multi-Way Backends — Decision Record

Decision: **4-way is a no-go for the v1 baseline.** The two-lane ARMv8 SHA-2
path remains the default fast path.

## Current state

- The portable native backend and the ARMv8 SHA-2 two-lane backend are
  implemented and tested.
- A three-lane ARMv8 backend is implemented, including per-lane digest/target
  verification and a startup micro-benchmark. The app selects it only when it
  passes verification and measures clearly faster than the two-lane path
  (required margin: more than 3%); otherwise the two-lane path is used.
- On development ARM64 hardware the three-lane path was slower than the
  two-lane path in repeated benchmarks, so the two-lane path was selected by
  default. The three-lane path remains available as a verified candidate for
  hardware where its benchmark wins.
- No four-lane implementation is enabled in the shipped mining path.
- The optional GPU sidecar is a separate experimental path (off by default);
  it does not change the CPU backend decision.

## Why 4-way is no-go

The release criteria require a multi-way candidate to pass correctness,
sustained-throughput and thermal tests on device. Adding a four-lane path
would increase register pressure and code complexity in the already validated
ARMv8 path, and no four-lane candidate has been measured to improve sustained
throughput without thermal throttling.

The validated two-lane path meets the sustained-operation goal and preserves
the thermal safety behaviour. Enabling an unmeasured four-lane path would risk
regressions in exactly the metric that matters most: sustained hashrate
without thermal shutdowns.

## Consequences

- The baseline keeps the portable and two-lane ARMv8 paths plus the verified
  three-lane option selected only by benchmark.
- Four-lane work remains a post-v1 candidate.
- Revisit only after device validation can compare candidates for:
  - identical digests over the same nonce ranges;
  - sustained hashrate at multiple worker counts;
  - CPU temperature, throttling and pause behaviour;
  - power draw with a weak charger.
