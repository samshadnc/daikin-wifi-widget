# BRP072C local API notes

Notes on the local HTTPS API of Daikin **BRP072C** Wi-Fi adapters, as observed while building this app
(firmware `1_16_0`). The API is unofficial and undocumented: it may differ on other adapters or firmware.

## Connection

| | |
|---|---|
| Transport | HTTPS on port 443 (port 80 is closed) |
| Certificate | Self-signed, issued by `CN=CA.daikindev.com, O=DAIKIN INDUSTRIES, LTD` |
| TLS | TLS 1.2, `ECDHE-RSA-AES128-GCM-SHA256`. The adapter does **not** support secure renegotiation (RFC 5746), so OpenSSL 3 refuses to connect unless `UnsafeLegacyRenegotiation` is enabled (see `tools/openssl-legacy.cnf`). Android's TLS stack connects without changes. |
| Auth | Header `X-Daikin-uuid: <32 hex chars>` on every request. Without a registered id the adapter answers `403`. |
| Speed | A full TLS handshake takes ~1.5 s on the adapter's CPU; resumed sessions ~0.6 s per request. |
| Concurrency | Handle one request at a time. A request sent right after a `set_` command often gets an empty reply or a dropped connection — wait ~1 s. |

### Registration (once per client)

```
GET /common/register_terminal?key=<KEY>     (with X-Daikin-uuid: <your new uuid>)
→ ret=OK
```

`KEY` is the 13-digit number printed on the adapter sticker. The client chooses its own uuid; registering one does
not affect other clients (such as the official app).

### Discovery

Send the UDP datagram `DAIKIN_UDP/common/basic_info` to broadcast port **30050** from local port **30000**.
Each adapter replies with its `basic_info` (includes `mac`, `name`, `ver`).

## Responses

Plain text `key=value` pairs separated by commas, starting with `ret=OK` (errors: `ret=PARAM NG`, `ret=ADV_NG`, …).
`name` is percent-encoded.

## Endpoints

| Endpoint | Purpose |
|---|---|
| `common/basic_info` | Adapter info: name, MAC, firmware, power, error. ⚠ Also contains the adapter's cloud login (`id`, `pw`) in plain text: never log or display it. |
| `aircon/get_model_info` | Capabilities: `s_fdir` (swing directions), `en_frate`, `en_spmode`, `humd`, … |
| `aircon/get_control_info` | Current settings plus per-mode memory |
| `aircon/set_control_info` | Change settings (see below) |
| `aircon/get_sensor_info` | `htemp` room °C, `hhum` room %RH, `otemp` outdoor °C, `cmpfreq` compressor Hz, `err` |
| `aircon/get_week_power` | `today_runtime` (minutes), `datas` = 7 daily values in **Wh**, oldest first (last = today) |
| `aircon/get_year_power` | `this_year` / `previous_year`: monthly values in **kWh**, January first |
| `aircon/get_day_power_ex` | Hourly heat/cool energy (all zeros on the tested unit) |
| `aircon/get_scdltimer_info` | Schedule format, number of sets (`scdl_num`), `active_no` |
| `aircon/get_scdltimer_body?target=N` | Weekly schedule set N |
| `aircon/set_scdltimer_body` | Write a schedule set (same fields as the get) |
| `common/get_holiday`, `common/set_holiday?en_hol=0\|1` | Holiday mode (pauses schedules) |
| `aircon/get_price` | Electricity price setting |

## Control parameters

`set_control_info` needs **all** of: `pow`, `mode`, `stemp`, `shum`, `f_rate`, `f_dir`.

| Field | Values |
|---|---|
| `pow` | `0` off, `1` on |
| `mode` | `0`/`1`/`7` auto, `2` dry, `3` cool, `4` heat, `6` fan only |
| `stemp` | Target °C in 0.5 steps (cool 18–32, heat 10–30, auto 18–30); `M` in dry, `--` in fan |
| `shum` | Target humidity; `0`, `AUTO` or `--` depending on mode |
| `f_rate` | `A` auto, `B` indoor-unit quiet, `3`–`7` = speed 1–5 |
| `f_dir` | `0` off, `1` vertical swing, `2` horizontal, `3` both (3D) |

`get_control_info` also returns per-mode memory: `dtN` (temperature), `dhN` (humidity), `dfrN` (fan), `dfdN`
(swing) for mode N. When switching mode, send that mode's remembered values.

## Schedules

`get_scdltimer_body` returns `moc`/`tuc`/… (event count per day) and events `mo1`, `mo2`, … (max 6 per day).
Each event is 18 characters, per the adapter's `f_detail`:

| Field | Length | Example | Meaning |
|---|---|---|---|
| enabled | 1 | `1` | event active |
| power | 1 | `0` | turn off (`1` on) |
| mode | 1 | `-` | `-` = unchanged |
| temp | 4 | `----` | unchanged (format for a value unverified) |
| time | 4 | `0330` | **minutes after midnight** (0330 = 05:30) |
| fan | 1 | `-` | |
| swing | 1 | `-` | |
| humidity | 3 | `---` | |
| special mode | 2 | `--` | |

Example: `mo1=10-----0330-------` → Monday 05:30, turn off.
Writing schedules is implemented in the app but was not verified against the adapter; the app reads the schedule
back after saving and warns if it differs.
