<div align="center">
  <a href="https://ligdesign.win/mouse"><img src="docs/banner.jpg" alt="Boundless Mouse" width="100%"></a>

  <h1>Boundless Mouse (Mouse Without Borders Standalone)</h1>

  **One keyboard and mouse across every screen — with an Android companion that both controls and gets controlled.**

  A standalone fork of **Mouse Without Borders** from [Microsoft PowerToys](https://github.com/microsoft/PowerToys): modern redesigned settings UI, portable single-file exe, 6 cursor themes, and an Android app for remote touchpad or matrix controlled-screen mode.

  [![Release](https://img.shields.io/github/v/release/Samuel5945/lig-mouse?label=Release&color=3b6ff6)](https://github.com/Samuel5945/lig-mouse/releases)
  [![Windows](https://img.shields.io/badge/Windows-10%20%2F%2011-0078D4?logo=windows11&logoColor=white)](https://github.com/Samuel5945/lig-mouse/releases/tag/v0.3.0)
  [![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](https://github.com/Samuel5945/lig-mouse/releases/tag/v0.3.0)
  [![License](https://img.shields.io/badge/License-MIT-22c55e.svg)](LICENSE)

  <a href="README.md">中文</a> · **English**<br>
  <a href="https://ligdesign.win/mouse">Website</a> · <a href="#download">Download</a> · <a href="#quickstart">Quick Start</a> · <a href="#android">Android App</a> · <a href="#developer">For Developers</a>

</div>

<a id="download"></a>

## Download

Current version: **0.3**. GitHub Release and netdisk mirrors contain the exact same files:

| Package | Platform | Size | Notes |
| --- | --- | --- | --- |
| `lig-mouse-standalone-0.3.exe` | Windows 10 1809+ / Windows 11 | ~90 MB | Portable single file with bundled .NET 10 runtime; self-extracts on first launch, starts in ~0.3 s afterwards |
| `lig-mouse-android-0.3.apk` | Android 8.0+ (phone / tablet) | ~9 MB | Remote touchpad & matrix controlled-screen mode, plus Android-to-Android control; must share the same LAN with the PC |

**Download mirrors:**
- [GitHub Release v0.3.0](https://github.com/Samuel5945/lig-mouse/releases/tag/v0.3.0) (recommended, direct assets)
- [Quark Netdisk](https://pan.quark.cn/s/e34991addbf7) (no passcode required)
- [Baidu Netdisk](https://pan.baidu.com/s/1X5WIU_VOaB0_0vDUgAraqw?pwd=x2pl) (passcode embedded, `x2pl`)

> **Before you install**
> - The app only requires Windows' built-in .NET Framework 4.8; the single-file runtime extracts to `%LOCALAPPDATA%\Programs\MouseWithoutBorders\app`.
> - Click **Allow** if Windows Firewall prompts on first launch, otherwise other PCs cannot connect.
> - The binary is unsigned — SmartScreen may show an unknown publisher warning; choose **Run anyway**.
> - If a previous full PowerToys installation left a stale `settings.json` that hides the tray icon, v0.1.1+ bypasses it automatically.

<a id="quickstart"></a>

## Quick Start

1. **Pair two PCs**: run Boundless Mouse on both machines. Copy the security key from one PC's **Connection & pairing** page into the other (both must match), then click **Connect**.
2. **Arrange screens**: open **Layout** to position the screens; moving the cursor across a screen edge switches machines, with clipboard and file drag-and-drop working across them.
3. **Add an Android device**: connect it to the same Wi-Fi — the app discovers nearby PCs automatically. Enter the security key to either **Control PC** (open the touchpad) or **Join Matrix** as a controlled screen (let a PC cursor slide right into the Android screen).

## Desktop Features

- **Cross-screen matrix**: cursor edge switching, shared clipboard and drag-and-drop file transfer. Pairing only needs a machine name + security key over TCP 15100 / 15101 — no account, no cloud.
- **Standalone & lightweight**: no PowerToys host required and writes nothing to PowerToys settings. Lives in the system tray; launching the exe again summons the running window instead of starting a duplicate.
- **Modern bilingual UI**: borderless rounded window with Connect, Layout, Options, Pointer and About pages. One-click `中文 / EN` toggle in the title bar (defaults to system language), plus a branded startup animation instead of a blank flash.
- **Automatic update check**: launcher checks the site manifest at most once every 12 hours on a background thread. Prompts **Download / Later / Skip this version**; offline failures never block startup.
- **Pointer themes & ergonomics**:
  - 5 hand-drawn themes plus Default (follows system), each with 17 standard cursor roles.
  - Size adjustable from 100% to 300%, with master bitmaps from 32 to 256 px so hotspots land on exact pixels at any DPI.
  - Import custom theme folders or `.zip` archives, delete them, or restore built-in themes.
- **Shake to zoom**: shake the mouse left and right to temporarily enlarge the pointer by 2.2×, restoring ~1.2 s after you stop.

### Cursor Themes

<table>
  <tr>
    <td align="center"><strong>Orange Cat</strong><br><img src="docs/themes/theme-cat.png" width="240" alt="Orange Cat cursor theme"></td>
    <td align="center"><strong>Chibi</strong><br><img src="docs/themes/theme-chibi.png" width="240" alt="Chibi cursor theme"></td>
    <td align="center"><strong>Frog</strong><br><img src="docs/themes/theme-frog.png" width="240" alt="Frog cursor theme"></td>
  </tr>
  <tr>
    <td align="center"><strong>Rounded</strong><br><img src="docs/themes/theme-round.png" width="240" alt="Rounded cursor theme"></td>
    <td align="center"><strong>Pixel</strong><br><img src="docs/themes/theme-pixel.png" width="240" alt="Pixel cursor theme"></td>
    <td align="center"><strong>Default · System</strong><br><img src="docs/themes/theme-system.png" width="240" alt="System cursor theme"></td>
  </tr>
</table>

### Settings UI Preview

| English UI | 中文界面 |
| --- | --- |
| <img src="docs/modern-ui-en.png" width="430" alt="English settings UI"> | <img src="docs/modern-ui.png" width="430" alt="中文设置界面"> |

The classic legacy UI remains available via **Classic UI** in the bottom-left corner.

<a id="android"></a>

## Android App

Turn a phone or tablet into a wireless touchpad & keyboard for your PCs, **or join it to the PC matrix as a controlled screen** so a PC cursor can slide straight into it. UI is available in English and Chinese.

- **Two-mode connection screen**:
  - **Control PC**: two-step PC selection and key entry, opening the touchpad right after connecting.
  - **Join Matrix**: joins the matrix in the background as a controlled device — **no touchpad session required first**. Single status bar plus permission & sensitivity controls; works on phones and tablets.
- **Touchpad**: spacious surface with matrix layout collapsed by default (expandable). One-finger move, tap = left click, two-finger tap = right click, three-finger tap = middle click, two-finger scroll, long-press drag; disconnect button with confirmation dialog.
- **Keyboard & quick bar**: direct Chinese and emoji text input into the PC's focused window. 30 preset shortcuts include Cut/Copy/Paste/Select-all, Undo/Redo/Save/Paste-plain, Alt+Tab, Win+D, Task Manager and more. Long-press to drag-reorder, tap to remove; manage panel supports show/hide, pin and reset to defaults.
- **Controlled Send behavior**: Send acts like Enter on the PC by default. Turn off "Phone Send acts like PC Send" on the PC to type text without submitting.
- **Attachments**: images, videos and any file transfer over LAN into `Downloads\无界鼠标手机端\` on the PC; images land on the clipboard and auto-paste into the focused window.
- **Multi-machine & persistence**: connects to all listed PCs simultaneously and follows edge switching; UDP auto-discovery removes manual IP entry; foreground service keeps links alive while picking files or switching apps.
- **Android-to-Android control (via PC relay)**: on the Control PC tab, nearby Android devices with **Join Matrix** enabled appear automatically as controllable node cards — tap one to open a touchpad session relayed through the PC. The controlled device needs **Accessibility and Draw-over-other-apps permissions** enabled (touch injection stops if the OS revokes accessibility), and both devices must connect to the same relaying PC (node discovery uses UDP `15105`).

### Mobile Screenshots

| Remote connection | Join Matrix (controlled device) | Touchpad |
| --- | --- | --- |
| <img src="docs/mobile-connect-en.png" width="250" alt="Remote connection"> | <img src="docs/mobile-node-en.png" width="250" alt="Join matrix as controlled device"> | <img src="docs/mobile-touchpad-en.png" width="250" alt="Touchpad"> |

<details>
<summary>查看中文界面截图（Chinese UI）</summary>
<br>
<table>
  <tr>
    <td align="center"><strong>遥控电脑</strong><br><img src="docs/mobile-connect-zh.png" width="250" alt="中文遥控连接页"></td>
    <td align="center"><strong>本机被控入矩阵</strong><br><img src="docs/mobile-node-zh.png" width="250" alt="本机被控入矩阵"></td>
    <td align="center"><strong>触控台</strong><br><img src="docs/mobile-touchpad-zh.png" width="250" alt="触控台"></td>
  </tr>
</table>
</details>

See [mobile/README.md](mobile/README.md) ([中文](mobile/README.zh-CN.md)) for setup, permissions and protocol details.

## Security & Privacy

- **LAN-only traffic**: no cloud services and no telemetry; data never leaves your local network.
- **Encrypted handshake**: the Android app derives an AES-256-CBC key from the security key using PBKDF2-HmacSHA512 (100,000 iterations); plaintext key appears only inside the handshake.
- **Strict authentication**: only devices with the correct security key are auto-accepted; wrong keys are dropped by the PC.
- **Firewall ports**: allow TCP `15100` (PC control) and `15101` (mobile control); discovery additionally uses UDP broadcast (Android-to-Android node discovery also uses UDP `15105`). Rotate the default key on untrusted networks.

## FAQ & Advanced Options

<details>
<summary><strong>How automatic updates work</strong></summary>

Both apps read the same manifest: <https://ligdesign.win/mouse-update.json> (schema: `mouse-update.json` in the [lig-site](https://github.com/Samuel5945/lig-site) repo).

- **Desktop**: the launcher checks at most once every 12 hours and prompts if the manifest version exceeds `Launcher.AppVersion`. Failures only write a log line to `%LOCALAPPDATA%\Programs\MouseWithoutBorders\launcher.log` (search `update check`).
- **Android**: the app compares against `BuildConfig.VERSION_NAME` at launch, with the same Download / Later / Skip choices stored locally per version.
- Set environment variable `MWB_NO_UPDATE_CHECK=1` to disable desktop update checks (used by self-tests).
</details>

<details>
<summary><strong>Logs & troubleshooting</strong></summary>

- Launcher log: `%LOCALAPPDATA%\Programs\MouseWithoutBorders\launcher.log`
- If devices can't connect: confirm both are on the same LAN, TCP 15100/15101 are allowed in Windows Firewall, and security keys match exactly.
- Stale PowerToys `settings.json` from a full PowerToys install can hide the tray icon; handled automatically in v0.1.1+.
</details>

<a id="developer"></a>

## For Developers

> **Repository scope**: this is a **derived slice** of PowerToys — only the MWB module and fork changes. Cloning it alone cannot build a binary without the upstream PowerToys tree as the base (see [BUILD.md](BUILD.md)).

<details>
<summary><strong>Repository layout</strong></summary>

```text
src/modules/MouseWithoutBorders/         MWB module sources (with this fork's changes)
src/settings-ui/Settings.UI.Library/     Only the modified MouseWithoutBordersProperties.cs
launcher/Launcher.cs                     Single-file self-extracting launcher source
launcher/UpdateCheck.cs                  Update check: fetch manifest and compare versions
launcher/UpdateForm.cs                   "New version available" dialog
mobile/                                  Android app (Kotlin + Jetpack Compose)
build-local/                             Local build scripts and cursor-asset tooling
docs/                                    README screenshots and theme previews
BUILD.md                                 Build instructions
```
</details>

<details>
<summary><strong>Changes vs upstream PowerToys</strong></summary>

| File | Change |
| --- | --- |
| `App/Form/Modern/ModernUI.cs` | New. Palette, rounded cards, flat buttons, switches, segmented controls, machine-matrix preview |
| `App/Form/Modern/ModernSettingsForm.cs` | New. Borderless rounded window with Connect / Layout / Options / Pointer / About pages; DPI-aware with minimum size and auto-reset |
| `App/Core/MachineStuff.cs` | `ShowMachineMatrix()` opens the modern settings window; legacy UI still accessible; Android controlled nodes auto-fill matrix slots |
| `App/Class/PhoneDiscoveryServer.cs` | New. UDP responder for automatic phone discovery |
| `App/Class/PhoneFileServer.cs` | New. Receives attachments from the app (saves to Downloads; images go to clipboard + auto-paste) |
| `App/Class/InputSimulation.cs` | Unicode text injection (`KEYEVENTF_UNICODE`) for Chinese and emoji input from the phone |
| `App/Class/PointerFx.cs`, `CursorSynth.cs`, `CursorThemeStore.cs` | Cursor themes, multi-size pixel-exact synthesis, and custom theme import/delete/restore |
| `src/settings-ui/.../MouseWithoutBordersProperties.cs` | `ShowOriginalUI = true` in constructor so the standalone build uses its own tray and settings window |
</details>

<details>
<summary><strong>Building from source</strong></summary>

Desktop: full PowerToys sources, .NET 10 SDK, VS Build Tools (C++ workload) and Windows SDK. Build native deps first, then `dotnet msbuild` the App project, then publish and copy the native DLLs that publish omits. Full guide: [BUILD.md](BUILD.md).

Android: JDK 17 + Android SDK (Platform 34). Run `gradlew :app:assembleDebug` inside `mobile/`, or open `mobile/` directly in Android Studio.
</details>

## License & Notice

- Upstream license: [LICENSE](LICENSE) (MIT, Copyright (c) Microsoft Corporation). Changes in this repository are MIT-licensed as well.
- "Mouse Without Borders" is a Microsoft PowerToys module name; this standalone project is not affiliated with or endorsed by Microsoft. See [NOTICE.md](NOTICE.md).
- Project website: <https://ligdesign.win/mouse>
