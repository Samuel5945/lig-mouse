# Boundless Mouse (Mouse Without Borders standalone) — with Android app

**English** | [中文](README.md)

[![Release](https://img.shields.io/github/v/release/Samuel5945/lig-mouse?label=release)](https://github.com/Samuel5945/lig-mouse/releases) [![License](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

A standalone build of **Mouse Without Borders** extracted from the [Microsoft PowerToys](https://github.com/microsoft/PowerToys) sources — no other PowerToys modules, a fully redesigned modern settings UI, plus a single-file portable exe. An Android companion app turns your phone into a touchpad & keyboard over Wi-Fi.

Website: <https://ligdesign.win/mouse>

![Settings UI](docs/modern-ui-en.png)

## Features

- Control multiple PCs with one keyboard/mouse: move the cursor to a screen edge to switch machines; clipboard and file drag-and-drop work across machines
- Pairing needs only a machine name + security key — TCP 15100 / 15101, no account and no cloud
- Runs standalone: no PowerToys host app, writes nothing to PowerToys settings
- Lives in the tray; double-clicking the exe again summons the running instance's settings window
- Bilingual settings UI: one-click「EN / 中文」toggle in the title bar; defaults to the system language
- Single-file build embeds the .NET 10 runtime — target machines need no extra runtime
- **Automatic update check**: the launcher reads the site manifest once per launch (at most every 12 hours) and offers a newer build — postpone it, or skip that specific version
- **Pointer themes**: Default follows the system; Chibi, Pixel, Frog, Rounded and Orange Cat are hand-drawn, 17 cursor roles each; size 100%–300%, masters at 32–256 px so every DPI lands on exact pixels; import your own set (folder or zip), delete or restore built-ins
- **Shake to zoom**: shake the mouse quickly left and right and the pointer briefly grows 2.2× so you can find it; it restores about 1.2 s after you stop
- **Branded startup**: the settings window opens with a brand loading animation instead of a white flash

## Mobile App (Android)

Use your Android phone or tablet as a touchpad & keyboard for any PC in the matrix, or join the PC matrix itself as a controlled screen:

- **Two-mode connection screen**: Control PC pairs and opens the touchpad; Join Matrix runs in the background so the PC cursor can slide straight into this device — no touchpad session required
- **Touchpad**: spacious surface with matrix layout collapsed by default (expandable), one-finger move, tap = left click, two-finger tap = right click, three-finger tap = middle click, two-finger scroll, long-press drag; disconnect confirmation protects the session
- **Keyboard**: type on your phone (Chinese/emoji included) — text lands in the PC's focused window with auto-Enter; quick keys for Cut/Copy/Paste/Select-all/Esc/Del/arrows; tapping Send acts like Enter on the PC by default — turn off "Phone Send acts like PC Send" on the PC to only type without submitting
- **Attachments**: pick images/videos/any file — transferred over LAN, saved to the PC's `Downloads\无界鼠标手机端\`, images land in the PC clipboard and are pasted into the focused window automatically
- **Multi-machine matrix**: the phone connects to every PC in the list simultaneously; screen-edge switching follows the PC, with manual chips to switch targets
- **Auto-discovery**: UDP broadcast finds PCs on the same Wi-Fi — no manual IP entry
- **Quick bar**: long-press to drag, tap to remove; the manage panel shows, pins or resets keys
- **UI language**: 中文 / English, switchable in-app

| 中文 UI | English UI |
| --- | --- |
| 遥控连接页<br><img src="docs/mobile-connect-zh.png" width="270"> | Remote connection<br><img src="docs/mobile-connect-en.png" width="270"> |
| 本机被控入矩阵<br><img src="docs/mobile-node-zh.png" width="270"> | Join matrix as a controlled device<br><img src="docs/mobile-node-en.png" width="270"> |
| 触控台<br><img src="docs/mobile-touchpad-zh.png" width="270"> | Touchpad<br><img src="docs/mobile-touchpad-en.png" width="270"> |

Build & details: [mobile/README.md](mobile/README.md) · 中文说明: [mobile/README.zh-CN.md](mobile/README.zh-CN.md)

## Download

Current version **0.2**; the installers are attached to the GitHub release and mirrored on netdisks (all hold the same files):

- Download: [GitHub release](https://github.com/Samuel5945/lig-mouse/releases/tag/v0.2.0) (assets attached) · [Quark](https://pan.quark.cn/s/e34991addbf7) (no passcode) · [Baidu](https://pan.baidu.com/s/1X5WIU_VOaB0_0vDUgAraqw?pwd=x2pl) (passcode embedded in the link)
- `lig-mouse-standalone-0.2.exe` (~90 MB): double-click to run; first launch extracts to `%LOCALAPPDATA%\Programs\MouseWithoutBorders\app`, subsequent starts take ~0.3 s
- `lig-mouse-android-0.2.apk` (~9 MB): Android 8.0+, phone and PC on the same LAN

### Automatic update check

Both sides check for updates against the same manifest: <https://ligdesign.win/mouse-update.json> (format: `mouse-update.json` in the [lig-site](https://github.com/Samuel5945/lig-site) repo).

- Desktop: the launcher (the single exe) asks once per launch, at most every 12 hours. If the manifest version is newer than `Launcher.AppVersion` it shows a prompt with Download / Later / Skip this version. The check runs on a background thread — no network or a missing manifest only writes a line to `launcher.log`. Look for `update check` in `%LOCALAPPDATA%\Programs\MouseWithoutBorders\launcher.log`.
- Android: the app reads the same manifest on launch and compares with `BuildConfig.VERSION_NAME`; the prompt has the same three exits, and skipping is remembered per version on the device.
- Set `MWB_NO_UPDATE_CHECK=1` to disable the desktop check (used by the self-test).

Worth knowing before installing:

- Only needs the built-in .NET Framework 4.8 (Windows 10 1809+ / Windows 11)
- If Windows Firewall prompts on first start, click Allow — otherwise other PCs can't connect
- No code signing: SmartScreen may warn about an unknown publisher — choose "Run anyway"
- First-launch log: `%LOCALAPPDATA%\Programs\MouseWithoutBorders\launcher.log`
- If this machine once had full PowerToys installed (stale settings.json hides the tray icon and UI), v0.1.1+ bypasses it automatically

## Repository Layout

```
src/modules/MouseWithoutBorders/         MWB module sources (with this fork's changes)
src/settings-ui/Settings.UI.Library/     Only the modified MouseWithoutBordersProperties.cs
launcher/Launcher.cs                     Single-file self-extracting launcher source
launcher/UpdateCheck.cs                  Update check: fetch the manifest, compare versions
launcher/UpdateForm.cs                   The "new version available" dialog
mobile/                                  Android companion app (Kotlin + Compose)
build-local/                             Local build scripts and pointer-asset tooling
docs/                                    UI screenshots
BUILD.md                                 Build instructions
```

## Changes vs Upstream

| File | Change |
| --- | --- |
| `App/Form/Modern/ModernUI.cs` | New. Palette, rounded cards, flat buttons, switches, segmented control, machine-matrix preview |
| `App/Form/Modern/ModernSettingsForm.cs` | New. Borderless rounded window, four pages (Connect & pair / Screen layout / Options / About), DPI-aware with min size and auto-reset |
| `App/Core/MachineStuff.cs` | `ShowMachineMatrix()` now opens the new settings window; the legacy UI remains under "Advanced settings (legacy)" |
| `App/Class/PhoneDiscoveryServer.cs` | New. UDP responder so the mobile app can auto-discover this PC |
| `App/Class/PhoneFileServer.cs` | New. Receives attachments from the mobile app (saves to Downloads, images go to clipboard + auto-paste) |
| `App/Class/InputSimulation.cs` | Unicode text injection (KEYEVENTF_UNICODE) so the mobile app can type Chinese/emoji |
| `App/Class/PointerFx.cs`, `CursorSynth.cs`, `CursorThemeStore.cs` | Pointer themes (Default / Chibi / Pixel / Frog / Rounded / Orange Cat) and multi-size cursor synthesis; theme import / delete / restore built-ins |
| `src/settings-ui/.../MouseWithoutBordersProperties.cs` | `ShowOriginalUI = true` in the constructor so the standalone build uses its own tray and settings window |

## Build

See [BUILD.md](BUILD.md). In short: full PowerToys sources, .NET 10 SDK, VS Build Tools (C++ workload) and Windows SDK; build the native deps first, then `dotnet msbuild` the App project, then publish and restore the native DLLs that publish doesn't carry.

## Security & privacy

- Traffic stays on your LAN: no cloud service, no telemetry
- The pairing secret is the security key; the Android app derives an AES-256-CBC key with PBKDF2-HmacSHA512 (100k rounds), and the plaintext key only appears in the handshake
- Only machines holding the correct security key are auto-accepted; a wrong key gets the connection dropped
- Ports to allow: TCP 15100 (main channel) / 15101 (mobile channel); auto-discovery additionally uses UDP broadcast
- On an untrusted network, rotate the security key instead of keeping the default

## Notes

- This repo is a **derived slice** of PowerToys — only the MWB module and changes, not full PowerToys; you can't build it standalone without the upstream tree as the base.
- Upstream copyright & license: [LICENSE](LICENSE) (MIT, Copyright (c) Microsoft Corporation). This fork's changes are MIT as well.
- "Mouse Without Borders" is a PowerToys module name; this repo is not affiliated with or endorsed by Microsoft. See [NOTICE.md](NOTICE.md).
