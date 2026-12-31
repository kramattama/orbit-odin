# Orbit 2.0

A fast, lightweight, gamepad-first Android gaming frontend built specifically for the **AYN Odin 2** (and compatible Android handhelds). Zero Gradle bloat — pure Android SDK Java compiled directly to a compact APK (~100 KB).

## Highlights

- **Multi-Language UI** — **English (default)** and **Bahasa Indonesia**, switchable live inside Settings.
- **High-FPS Custom Canvas UI** — Locked smooth rendering with off-thread thumbnail decoding, pre-blurred ambient backdrops, dynamic accent colors extracted from the active cover, and theme presets (`Orbit Slate`, `Pure OLED`, `Midnight Blue`).
- **Smart Cover Framing** — Top-biased smart crop keeps box-art titles intact, with automatic letterbox-over-blur fallback for mismatched aspect ratios (`Smart`, `Fit`, `Center Crop` — global or per game).
- **Rich Cards & Hero** — 2-line wrapped titles, platform badges (`PS2`, `3DS`, `SW`, `NUP`, `AND`, `EMU`), favorite heart indicators, duplicate (`DUP`) badges, 2-line description preview, ROM size, play count, and total playtime.
- **Odin 2 Telemetry Header** — Live clock, battery percentage & charging state, Wi-Fi indicator, free storage readout, and overflow-aware scrollable tabs.
- **Multi-Source Scraper** — Fetches artwork & metadata from **SteamGridDB** (optional API key), **Libretro Thumbnails**, and **Wikipedia REST API** with `429` backoff and batch missing-cover downloads.
- **Library Scanner & Emulator Launcher** — 70+ system definitions (including Azahar, Eden, ARMSX2, AetherSX2, PPSSPP, Dolphin, Cemu, DuckStation, Flycast, Peanuts `.nup` bridge), ISO header sniffing, curated clean titles for popular native ports/recomps, custom collections, quick filters, and duplicate management.
- **Playtime Tracking & Safe Backups** — Automatic session duration tracking plus full JSON + cover backup/restore at `/sdcard/Orbit/backup/`.
- **Odin 2 Focus Integration** — On-device `EXCLUDE_KEY_FOCUS_LIST` audit, optional direct sync (via `Modify System Settings`), and exportable `Orbit-Focus.ps1` companion script.
- **Optional Home Launcher** — Registered as both `LEANBACK_LAUNCHER` and `HOME`.

## Controller Map

| Button | Action |
| :--- | :--- |
| D-Pad / Left Stick | Navigate |
| Right Stick | Jump page |
| `L1` / `R1` | Switch tab |
| `L2` / `R2` | Sort / Search |
| `L3` | Category picker |
| `R3` | Random game |
| `SELECT` | Toggle Shelf / Grid view |
| `START` | Settings |
| `A` / `B` | Play / Back (swappable) |
| `X` | Toggle Favorite |
| `Y` | Game Details |

## Building

Requires JDK 17+ and Android SDK `build-tools/34.0.0` + `platforms/android-34`.

```powershell
.\build.ps1
```

Output APK is written to `build\Orbit-2.0.0.apk`.

## Upgrading from Orbit 1.x

If upgrading from an APK signed with a different key, back up `/sdcard/Android/data/id.orbit.odin/files/covers` before uninstalling the old package, install Orbit 2.0, and restore the covers back into that directory. Future updates signed with the same key install in-place without losing settings or covers.
