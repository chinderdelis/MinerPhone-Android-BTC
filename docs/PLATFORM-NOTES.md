# MinerPhone Original — Platform Notes

Android platform behaviours relevant to MinerPhone Original. These notes are
generic: the app targets Android devices across the ARMv7 and ARM64 range and
does not use per-model profiles, device-specific settings or root tooling.

## Thermal signals and fallbacks

The thermal controller combines the signals that are available on the device:

- CPU thermal zones exposed by Android sysfs interfaces, when readable.
- Battery temperature from the Android battery API.
- Android thermal status (`PowerManager` thermal API) on supported versions.

If a CPU thermal sensor is unavailable, the policy falls back to battery
temperature and Android thermal status. If the battery current or voltage is
unavailable, the power guard is disabled while the thermal guard remains
active. Missing signals never enable more aggressive mining than the default
limits.

Default policies include worker throttling before a thermal pause, a pause
cooldown before automatic resume, and a lower restore threshold. With a
thermal pause the foreground service and wake lock stay alive, so mining can
resume without restarting the service. Manual Stop is definitive.

## Weak chargers and power guard

The power guard watches battery current and voltage while the device is
plugged in. An inadequate charger can cause throttling or a pause to protect
the battery; mining resumes when the charger becomes safe or is unplugged.

Use a charger that can sustain the selected worker count. Do not lower the
power-guard thresholds without accepting battery risk. Some Android devices
and charging stacks may temporarily clamp charging current after sustained
load; if a cooled device on a known-good charger does not charge, reboot the
device before assuming a hardware fault.

## Screen off, Doze and OEM battery management

Mining runs in a foreground service with a partial wake lock, so it can
continue with the display off subject to Android and OEM background policies.
The app defaults to following the system screen timeout; the **Keep screen
on** setting only keeps the display awake while the activity is visible.

Some ROMs wake the screen periodically for their own Doze/always-on-display
paths, independent of the miner. Restricting background activity or battery
optimisation for the app can also affect long-running sessions depending on
the Android version and vendor policy. Behaviour in these areas is controlled
by the platform/ROM and is not required by the app.

## Unsupported device-side tooling

Root access, custom kernels, charging-control modules and other device-side
tools are not required and are outside the scope of MinerPhone Original.
Do not commit device preferences or tooling configuration to the repository.

Kernel or ROM suspend warnings unrelated to the app should be reported to the
device vendor/ROM maintainer; they are not handled by the app.
