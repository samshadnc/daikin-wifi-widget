# Daikin Control

An Android app and home-screen widget that controls Daikin air conditioners **directly over your home Wi-Fi**,
using the local API of the Daikin **BRP072C** Wi-Fi adapter: no cloud account, no internet connection needed.

> **Personal and educational project.** Not affiliated with, endorsed or supported by Daikin Industries, Ltd.
> See [USAGE_POLICY.md](USAGE_POLICY.md) and [LICENSE](LICENSE) before using it.

<p align="center">
  <img src="docs/screenshots/widget-bedroom.png" alt="Home-screen widget with power, temperature, fan and preset buttons" width="480">
</p>

<p align="center">
  <img src="docs/screenshots/control-bedroom.png" alt="Control screen" width="260">
  &nbsp;
  <img src="docs/screenshots/energy-bedroom.png" alt="Energy screen with daily and monthly charts" width="260">
  &nbsp;
  <img src="docs/screenshots/schedule-bedroom.png" alt="Schedule screen with holiday mode" width="260">
</p>

**[⬇ Download the latest APK](https://github.com/samshadnc/daikin-wifi-widget/releases/latest)**

## Features

**Home-screen widget**
- Power, temperature −/+ (0.5° steps) and fan speed
- Up to 3 preset buttons (shown when the widget is 3 rows tall), active preset highlighted
- **Boost**: e.g. Quick cool for 10, 20 or 30 minutes, then automatically Sleep (works with the screen off)
- Shows set temperature, mode and room temperature/humidity
- Instant feedback; a burst of taps is sent as one command

**App**
- Power, all modes (auto, cool, dry, heat, fan), temperature, fan speed (auto, quiet, 1–5), swing (off, up/down, left/right, 3D)
- Room temperature and humidity, outdoor temperature, compressor activity
- Presets: save the current settings and apply them with one tap
- Energy: today, last 7 days, monthly charts, cost estimate at your electricity price
- Weekly schedules and holiday mode *(schedule editing is experimental)*
- Several air conditioners, found automatically on your Wi-Fi

## Requirements

- A Daikin indoor unit with a **BRP072C** Wi-Fi adapter (tested: BRP072C42, firmware 1.16.0). Other adapters
  (e.g. BRP069) use a different protocol and are not supported.
- The **KEY** printed on the adapter sticker (13 digits), used once to register the phone.
- Android 8.0 or newer, on the same Wi-Fi network as the air conditioner.

## Download

Get the latest APK from **[Releases](https://github.com/samshadnc/daikin-wifi-widget/releases/latest)**
(file `daikin-control-vX.Y.Z.apk`), on your phone:

1. Tap the APK to download it, then open it.
2. If asked, allow **Install unknown apps** for your browser or file app.
3. If Google Play Protect warns that the app is from an unknown developer, tap **More details → Install anyway**.
   This appears for any app not installed from the Play Store.

**Updates:** from version 1.0.2 the app checks for a new version about once a month and installs it with one tap
(Settings → About → Check for updates to check now). Updates install over the old version and keep your settings.

## Setup

1. Install the app (see [Download](#download), or [Building](#building) to build it yourself).
2. Open it on your home Wi-Fi. It scans and lists the units it finds. Tap yours, enter the **KEY** and tap
   **Register & add**. The official Daikin app keeps working alongside it.
3. Add the widget: long-press the home screen → Widgets → Daikin Control.
4. **Allow background use:** Settings → Apps → Daikin Control → Battery → **Unrestricted**
   (or tap **Allow** on the banner in the app).

> **Why step 4?** Many phones (Samsung, Android 15+) block network access for apps in the background, which is
> where a widget runs. Without it, the widget shows *Offline* even though the app works.

### Using it away from home

The app talks only to the adapter on your local network. To use it elsewhere, connect your phone to your home
network through a VPN (for example Tailscale with a subnet router, or WireGuard on your router).

## Building

Requires JDK 17+ and the Android SDK (platform 35).

```sh
./gradlew assembleRelease
adb install -r --user 0 app/build/outputs/apk/release/app-release.apk
```

`--user 0` installs only to the main profile; without it, phones with a Work profile or Samsung's Dual Messenger
get a second copy.

Release builds are signed with the key described by the properties file in `$DAIKIN_KEYSTORE` or
`~/.config/daikin-control/keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`).
If neither exists, they fall back to your local debug key. Never commit a signing key.

## Command-line tool

`tools/daikin.sh` controls a unit from Linux or macOS (needs `curl`):

```sh
export DAIKIN_IP=192.168.x.x
tools/daikin.sh register <KEY>   # once
tools/daikin.sh status
tools/daikin.sh on | off | temp 24 | mode cool | fan silent | swing 1
```

## How it works

The adapter serves a small HTTPS API secured by a client id that is registered with the adapter's KEY. The app
discovers adapters with a UDP broadcast, registers itself, then reads and writes settings directly.
Protocol details, quirks and the schedule format: [docs/PROTOCOL.md](docs/PROTOCOL.md).

```
app/src/main/java/app/daikinctl/
├── data/     DaikinClient (HTTPS + discovery), models, local storage
├── ui/       Compose screens: control, energy, schedule, settings, about
└── widget/   widget provider, foreground service for widget taps, widget settings
```

## Privacy

Your air conditioners, keys and settings stay on your phone and your local network. The app has no analytics,
ads or accounts and sends nothing to the developer or to Daikin.

The only internet request is the update check: at most once a month (or when you tap *Check for updates*) the app
asks GitHub for the latest release, and downloads it if you choose to update. Nothing about you or your air
conditioner is sent. You can switch the monthly check off in Settings → About.

## Developer

**Mohamed Samshad** · [samshadnc@pm.me](mailto:samshadnc@pm.me) · [samshadnc.com](https://samshadnc.com)

## License

Copyright © 2026 Mohamed Samshad. **All rights reserved.** You may view the source and build it for your own
personal, non-commercial, educational use. Any other use (redistribution, publishing modified versions,
commercial use or making money from it in any way) requires prior written permission. See [LICENSE](LICENSE)
and [USAGE_POLICY.md](USAGE_POLICY.md). Bundled open-source components and their licenses:
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

"Daikin" is a trademark of Daikin Industries, Ltd., used here only to describe compatible hardware.
