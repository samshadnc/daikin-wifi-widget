# Changelog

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
