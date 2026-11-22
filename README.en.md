# Boundless Mouse (Mouse Without Borders standalone) — with Mobile App

**English** | [中文](README.md)

A standalone build of **Mouse Without Borders** extracted from the [Microsoft PowerToys](https://github.com/microsoft/PowerToys) sources — no other PowerToys modules, a fully redesigned modern settings UI, plus a single-file portable exe. **Now with an Android companion app: use your phone as a touchpad & keyboard over Wi-Fi.**

![Settings UI](docs/modern-ui.png)

## Features

- Control multiple PCs with one keyboard/mouse: move the cursor to a screen edge to switch machines; clipboard and file drag-and-drop work across machines
- Pairing needs only a machine name + security key — TCP 15100 / 15101
- Runs standalone: no PowerToys host app, writes nothing to PowerToys settings
- Stays in the tray; double-clicking the exe again summons the running instance's settings window
- Bilingual settings UI: one-click「EN / 中文」toggle in the title bar; defaults to the system language
- Single-file build embeds the .NET 10 runtime — target machines need no extra runtime

## Mobile App (Android)

Use your phone as a touchpad & keyboard for any PC in the matrix:

- **Touchpad**: one-finger move, tap = left click, two-finger tap = right click, three-finger tap = middle click, two-finger scroll, long-press drag
- **Keyboard**: type on your phone (Chinese/emoji included) — text lands in the PC's focused window with auto-Enter; quick keys for Cut/Copy/Paste/Select-all/Esc/Del/arrows
- **Attachments**: pick images/videos/any file — transferred over LAN, saved to the PC's `Downloads\无界鼠标手机端\`, images land in the PC clipboard and are pasted into the focused window automatically
- **Multi-machine matrix**: the phone connects to every PC in the list simultaneously; screen-edge switching follows the PC, with manual chips to switch targets
- **Auto-discovery**: UDP broadcast finds PCs on the same Wi-Fi — no manual IP entry
- **UI language**: 中文 / English, switchable in-app

| 中文 UI | English UI |
| --- | --- |
| <img src="docs/mobile-touchpad-zh.png" width="270"> | <img src="docs/mobile-touchpad-en.png" width="270"> |

Build & details: [mobile/README.md](mobile/README.md) · 中文说明: [mobile/README.zh-CN.md](mobile/README.zh-CN.md)

## Download

Grab `无界鼠标-单文件版.exe` (~84 MB) from this repo's **Releases**:

- Double-click to run; first launch extracts to `%LOCALAPPDATA%\Programs\MouseWithoutBorders\app`, subsequent starts take ~0.3 s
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
mobile/                                  Android companion app (Kotlin + Compose)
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
| `src/settings-ui/.../MouseWithoutBordersProperties.cs` | `ShowOriginalUI = true` in the constructor so the standalone build uses its own tray and settings window |

## Build

See [BUILD.md](BUILD.md). In short: full PowerToys sources, .NET 10 SDK, VS Build Tools (C++ workload) and Windows SDK; build the native deps first, then `dotnet msbuild` the App project, then publish and restore the native DLLs that publish doesn't carry.

## Notes

- This repo is a **derived slice** of PowerToys — only the MWB module and changes, not full PowerToys; you can't build it standalone without the upstream tree as the base.
- Upstream copyright & license: [LICENSE](LICENSE) (MIT).
