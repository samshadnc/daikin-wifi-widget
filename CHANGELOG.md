# Changelog

## 1.1.0 — 2026-12-07

- Widget **Boost** button: runs a preset (default *Quick cool*) for 10 minutes, tap again for 20 or 30, then switches
  to another preset (default *Sleep*) by itself, also while the phone sleeps. A 4th tap switches now; any other
  control cancels the timer. Set it up in the widget's settings.

## 1.0.4 — 2026-12-03

- Update card shows the download size and the main points of what's new

## 1.0.3 — 2026-12-03

- Update card: *What's new* opens the release notes of that version
- Settings → About shows when updates were last checked
- The downloaded update file is deleted after installing

## 1.0.2 — 2026-12-03

- In-app updates: the app checks GitHub for a new version at most once a month when opened (or on demand from
  Settings → About → Check for updates), then downloads, verifies and installs it with one tap. The monthly check
  can be switched off.
- Faster widget: commands go out 0.3 s sooner after the last tap, and the widget no longer re-reads room readings
  after every command.
- Timing logs for commands (`adb logcat -s AcWidget AcApp`).

## 1.0.1 — 2026-12-03

- Open-source license notices for bundled libraries (About → Open-source licenses, THIRD_PARTY_NOTICES.md)

## 1.0.0 — 2026-12-03

First public version.

- Local control of Daikin BRP072C adapters: power, mode, temperature, fan, swing
- UDP discovery and KEY registration; multiple air conditioners
- Room, humidity, outdoor and compressor readings
- Presets
- Energy view: daily, monthly and yearly use with cost estimate
- Weekly schedules and holiday mode (schedule editing experimental)
- Home-screen widget: power, temperature, fan, up to 3 presets; taps coalesced into one command
- Widget taps run as a short foreground service, so they work when the phone restricts background network
- Banner asking for "Unrestricted" battery usage when needed
- About screen with source-code and check-for-updates links, and usage policy
- Command-line tool `tools/daikin.sh`
