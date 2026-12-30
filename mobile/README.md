<div align="center">

<h1>Boundless Mouse · Android</h1>

**Turn your Android phone or tablet into both a wireless touchpad for your PCs and a controlled screen inside the PC matrix.**

<a href="../README.en.md">← Back to project home</a> · <a href="README.zh-CN.md">中文说明</a><br>

<img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 8.0+">
<img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose">
<img src="https://img.shields.io/badge/License-MIT-22c55e.svg" alt="MIT">

</div>

## Features

Two independent roles live side by side in one app:

- **Control PC (remote touchpad & keyboard)**
  - **Touchpad**: spacious surface by default with an expandable matrix layout. One-finger move, tap = left click, two-finger tap = right click, three-finger tap = middle click, two-finger scroll and long-press drag. Disconnect asks for confirmation.
  - **Unicode typing**: Chinese and emoji typed on the phone land directly in the PC's focused window. Send acts like Enter by default — turn off "Phone Send acts like PC Send" on the PC to type without submitting.
  - **Editable quick bar**: 30 presets covering Cut/Copy/Paste/Select-all, Undo/Redo/Save/Paste-plain (Ctrl+Shift+V), Shift+Enter, Alt+Tab, Alt+F4, Win, Win+D/L/E, Task Manager and more. Long-press to reorder, tap to remove; manage panel supports show/hide, pin and reset to defaults.
  - **Attachments**: images, videos and any file transfer over LAN to `Downloads\无界鼠标手机端\` on the PC; images go straight to the clipboard and auto-paste into the focused window.
  - **Multi-PC matrix**: connects to all listed PCs simultaneously and follows screen-edge switching across PCs, with manual target switching.
- **Join Matrix (this device as a controlled screen)**
  - Joins the PC matrix in the background so a PC cursor can slide straight into the Android screen to move, click and type — **no touchpad session required first**.
  - Dedicated tab with a single consolidated status bar plus sensitivity and permission controls (Accessibility service + Draw-over-other-apps).
  - Leaving the touchpad only ends remote control; if Join Matrix is still enabled, background controlled mode resumes automatically.
- **Shared experience**
  - **UDP auto-discovery** on the same Wi-Fi — no manual IP typing (manual IP/device-name fields remain in a collapsible panel).
  - **Foreground-service persistence** keeps connections alive while picking files or switching apps.
  - **Bilingual UI**: one-tap `中文 / EN` switch in the top bar (defaults to system language).
  - **Automatic update check**: reads `https://ligdesign.win/mouse-update.json` on launch (at most every 12 hours) with **Download / Later / Skip this version** choices remembered locally; network errors are silent.

## Screenshots

| Control PC | Join Matrix | Touchpad |
| --- | --- | --- |
| <img src="../docs/mobile-connect-en.png" width="250" alt="Control PC screen"> | <img src="../docs/mobile-node-en.png" width="250" alt="Join Matrix screen"> | <img src="../docs/mobile-touchpad-en.png" width="250" alt="Touchpad screen"> |

<details>
<summary>查看中文界面截图（Chinese UI）</summary>
<br>
<table>
  <tr>
    <td align="center"><strong>遥控电脑</strong><br><img src="../docs/mobile-connect-zh.png" width="250" alt="中文遥控连接页"></td>
    <td align="center"><strong>本机被控入矩阵</strong><br><img src="../docs/mobile-node-zh.png" width="250" alt="本机被控入矩阵"></td>
    <td align="center"><strong>触控台</strong><br><img src="../docs/mobile-touchpad-zh.png" width="250" alt="中文触控台"></td>
  </tr>
</table>
</details>

## Quick Start

**Prerequisites**: run Boundless Mouse **v0.3+** on the PC (security key visible on the settings page; auto-discovery and port 15101 enabled) and connect your Android device to the **same Wi-Fi / LAN**.

### Mode A — Control PC

1. Open the app on **Control PC**. Nearby PCs appear via auto-discovery (tap **Find more PCs** to rescan; expand manual add if a PC is hidden from broadcast).
2. Enter the PC's 16-character security key.
3. Tap **Connect & open touchpad** to enter the touchpad console. Attachment (`+`) and text input go to the currently selected machine.
4. Tap `X` (top-right) to disconnect remote control; use **Layout** to view or switch online PCs in the matrix.

### Mode B — Join Matrix (controlled screen)

1. Switch to the **Join Matrix** tab and fill in the security key and device name (saved as you type).
2. Grant **Accessibility** and **Display over other apps** permissions as prompted (used to render the remote cursor and inject clicks/keys).
3. Tap **Enable & join matrix**. A PC mouse can now cross the screen edge straight into this Android device.
4. Tap **Turn off** in the status bar to leave the matrix completely.

### Mode C — Android-to-Android Control (via PC relay)

1. On the controlled Android device, enable **Join Matrix** per Mode B and keep **Accessibility** and **Display over other apps** permissions turned on. If the peer discovers this device but touches don't register, re-check Accessibility first — Android can revoke it after app force-stop, cleanup or power-saving restrictions.
2. On the controlling Android device, connect to the **same PC** on the **Control PC** tab. Nearby controllable Android nodes appear as cards automatically; tap **Control** to open a touchpad session.
3. Data path: mouse/keyboard packets from the controller go to the PC over TCP `15101`, and the PC relays them to the target Android node by `machineId`; controlled Android nodes answer discovery on UDP `15105`.

## Permissions

| Permission | Purpose |
| --- | --- |
| Accessibility service (`PhoneNodeAccessibilityService`) | Executes clicks, gestures and text injection in Join Matrix mode; not needed for pure remote control of a PC |
| Draw over other apps | Renders the cursor overlay on this Android screen when a PC controls it |
| Foreground service & notifications | Keeps background matrix connections alive under system memory pressure |
| Network / local LAN | TCP 15100 / 15101 control channels, UDP broadcast discovery and UDP `15105` Android node discovery |

## Building

Requirements: **JDK 17** and **Android SDK Platform 34**.

```bash
cd mobile
./gradlew :app:assembleDebug
# output: app/build/outputs/apk/debug/app-debug.apk
```

Or open the `mobile/` folder directly in **Android Studio**.

<details>
<summary><strong>Protocol & implementation notes</strong></summary>

Reuses the native Mouse Without Borders TCP control channel (default `15101`) — no extra service needed on the PC:

1. **Handshake & key derivation**: connect to `PC:15101` → exchange 32-byte salts/IVs → `PBKDF2-HmacSHA512(securityKey, salt, 100000 rounds, 32B)` derives an AES-256-CBC stream key → exchange 16-byte random blocks over the encrypted stream, then exchange 32/64-byte fixed-size packets (little-endian, checksum byte, SHA-512-iterated magic). PCs auto-accept unknown devices that pass the challenge with the right key.
2. **Mouse packet `Mouse(123)`**: relative motion uses ±100000 axis offset encoding (`WM_MOUSEMOVE`); clicks/scroll use the PC's in-place injection branch so the host cursor isn't yanked around.
3. **Keyboard packet `Keyboard(122)`**: text is sent as UTF-16 code units with flag `0x100` in `wVk`; the PC's `InputSimulation.SendKey` converts it to `KEYEVENTF_UNICODE` (requires `wVk == 0`). Shortcuts and modifier combos emit standard virtual-key press/release sequences.
4. **Keepalive & auth**: periodic `Heartbeat(20)`; wrong keys cause the PC to drop the connection and the app to report a security-key mismatch.

**Constraints & notes**:
- Device names are ASCII up to 32 bytes by protocol specification.
- Traffic follows the direct IP route to the PC; the app does not tunnel traffic through Tailscale/VPN interfaces on its own.
- Pair with desktop **v0.3+** for auto-discovery, file receiving, Chinese input, Android controlled-node support and Android-to-Android relay control.
</details>

## License

Released under the [MIT License](../LICENSE), same as the main repository.
