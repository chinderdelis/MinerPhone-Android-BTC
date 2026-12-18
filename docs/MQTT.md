# MQTT and Home Assistant

MinerPhone Original can publish mining telemetry over MQTT and create Home
Assistant discovery entities. MQTT is optional and disabled by default.

## Transport

- Plain MQTT over TCP, for example `tcp://192.0.2.10:1883`.
- `mqtt://host:port` is accepted as an alias.
- TLS (`ssl://` and `mqtts://`) is not supported in this version.
- The default port is `1883`.
- MQTT settings are applied when mining starts. Restart mining after changing
  them.

## Settings

The **Settings** screen contains an **MQTT / Home Assistant** card:

| Field | Meaning |
|---|---|
| Publish mining telemetry | Enables the MQTT client |
| Broker host | Hostname or IP address, optionally with a scheme and port |
| Broker port | TCP port, default `1883` |
| Username | Optional MQTT username |
| Password | Optional MQTT password, stored locally in SharedPreferences |
| Client ID | Stable MQTT client ID and topic suffix |
| Topic prefix | Base topic prefix, default `minerphone` |
| Publish interval | State publish interval, default `30` seconds |
| Home Assistant discovery | Publishes retained discovery configs |

The client ID is generated as `minerphone-<8 hex>` from the Android device ID
when no custom value is saved. It is also used in topic names and Home
Assistant unique IDs.

**Test connection** performs a short TCP MQTT connect/disconnect without
starting mining.

## Topics

With the default client ID `minerphone-a1b2c3d4`:

| Topic | Retained | Purpose |
|---|---|---|
| `minerphone/minerphone-a1b2c3d4/state` | No | Mining telemetry JSON |
| `minerphone/minerphone-a1b2c3d4/status` | Yes | `online` / `offline` availability |
| `homeassistant/sensor/minerphone-a1b2c3d4/<key>/config` | Yes | Sensor discovery |
| `homeassistant/binary_sensor/minerphone-a1b2c3d4/<key>/config` | Yes | Binary sensor discovery |

The last will and testament publishes `offline` retained on an unexpected
disconnect. A clean service stop publishes `offline` before disconnecting.

## State payload

Example:

```json
{
  "device_id": "minerphone-a1b2c3d4",
  "app_version": "0.1.0-original",
  "timestamp_ms": 1760000000000,
  "state": "mining",
  "connection": "MINING",
  "backend": "armv8-sha2-2way",
  "pool": "public-pool.io:3333",
  "using_backup": false,
  "workers": 4,
  "workers_active": 4,
  "workers_configured": 6,
  "hashrate_hs": 45800000.0,
  "hashrate_khs": 45800.0,
  "session_hashes": 27970000000,
  "lifetime_hashes": 120000000000,
  "shares_submitted": 42,
  "shares_accepted": 41,
  "shares_rejected": 1,
  "session_shares_submitted": 5,
  "session_shares_accepted": 5,
  "session_shares_rejected": 0,
  "block_candidates": 0,
  "difficulty": 1.0,
  "best_diff": 12.5,
  "paused": false,
  "pause_reason": null,
  "pause_until_ms": null,
  "session_started_at_ms": 1759999900000,
  "session_uptime_s": 100
}
```

`workers` and `workers_active` are the number of worker threads that are
currently running, after thermal, power and adaptive throttling.
`workers_configured` is the effective worker count requested from the mining
engine. `shares_*` and `lifetime_hashes` are persisted lifetime counters.
`session_*` counters cover the current mining session. `best_diff` is the best
difficulty among shares submitted by this app; it is not the best difficulty of
every hash computed by the native engine.

The payload deliberately excludes the pool wallet/username, pool password,
MQTT credentials, and the last status message.

## Home Assistant entities

Discovery uses the `homeassistant` prefix and a shared device entry.

| Key | Component | Name | Notes |
|---|---|---|---|
| `hashrate` | sensor | Hashrate | kH/s |
| `workers` | sensor | Active workers | Running worker threads |
| `workers_configured` | sensor | Configured workers | Effective requested count |
| `shares_submitted` | sensor | Shares submitted | Lifetime |
| `shares_accepted` | sensor | Shares accepted | Lifetime |
| `shares_rejected` | sensor | Shares rejected | Lifetime |
| `block_candidates` | sensor | Block candidates | Lifetime |
| `difficulty` | sensor | Pool difficulty | |
| `best_diff` | sensor | Best share difficulty | |
| `session_hashes` | sensor | Session hashes | |
| `lifetime_hashes` | sensor | Lifetime hashes | |
| `session_uptime` | sensor | Session uptime | Seconds |
| `pool` | sensor | Pool | |
| `state` | sensor | Miner state | |
| `app_version` | sensor | App version | Diagnostic |
| `paused` | binary_sensor | Paused | `ON` / `OFF` |
| `using_backup` | binary_sensor | Using backup pool | `ON` / `OFF` |

All entities use the availability topic. Disabling discovery does not remove
previously retained discovery configs; delete them in Home Assistant or clear
the retained topics if the client ID changes.

## Security

TCP MQTT is plaintext. Do not expose port `1883` directly to the internet.
Use a trusted LAN, a VPN, or a broker that is only reachable from trusted
clients. Credentials and pool data are not encrypted by this transport.

## Manual validation

With Mosquitto on a local test host (documentation address used as an example):

```bash
mosquitto_sub -h 192.0.2.10 -p 1883 -t 'minerphone/#' -v
mosquitto_sub -h 192.0.2.10 -p 1883 -t 'homeassistant/#' -v
```

Then enable MQTT in the app, set the broker host, save, and start mining. Home
Assistant should discover the device automatically when the MQTT integration is
configured.

## Limitations

- No TLS.
- No remote commands; telemetry is publish-only.
- No battery or temperature entities.
- MQTT configuration changes require restarting mining.
- If the broker is unreachable when mining starts, restart mining after the
  broker is back; the initial failed connection is not retried automatically.
- Discovery configs are retained and are not automatically deleted.
