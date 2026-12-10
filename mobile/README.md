# Boundless Mouse · Mobile

Turn your Android phone into a touchpad & keyboard for the PCs in your [Boundless Mouse](../README.en.md) matrix. **中文说明: [README.zh-CN.md](README.zh-CN.md)**

## Automatic update check

Each launch reads the site manifest <https://ligdesign.win/mouse-update.json> and compares it with BuildConfig.VERSION_NAME.
A newer build opens a prompt with Download / Later / Skip this version; checks happen at most every 12 hours,
skipping is remembered per version on the device, and any network failure is silent.

## Features

- **Touchpad**: one finger moves the cursor, tap = left click, two-finger tap = right click, three-finger tap = middle click, two-finger scroll, long-press drag, press-and-tap = right click
- **Keyboard**: type on the phone (Chinese & emoji included) — text lands in the PC's focused window with auto-Enter; quick keys for Cut / Copy / Paste / Select-all / Esc / Del / Home / End / Tab / arrows
- **Attachments**: images, videos and any files transfer over LAN to the PC's `Downloads\无界鼠标手机端\`; images are placed in the PC clipboard and pasted into the focused window automatically; after transfer, the file path is injected so your message carries it
- **Multi-machine matrix**: the phone connects to every PC in the list at once; screen-edge switching on a PC follows to the next machine automatically, with manual chips to switch targets
- **Auto-discovery**: UDP broadcast finds PCs on the same Wi-Fi — no manual IP entry
- **Background persistence**: a foreground service keeps the connections alive while you browse the file picker, lock the screen or switch apps
- **UI language**: 中文 / English, switchable in-app (defaults to system language)

| 中文 UI | English UI |
| --- | --- |
| <img src="../docs/mobile-touchpad-zh.png" width="270"> | <img src="../docs/mobile-touchpad-en.png" width="270"> |

## Connecting

1. On the PC, open Boundless Mouse settings and copy the **security key**
2. In the app: Settings → **Discover** picks up PCs on the same Wi-Fi automatically (or add an IP manually) — tap **Add**
3. Tap **Connect all** — every PC in the list connects; the touchpad page shows which machine you're controlling
4. 📎 attachments and the text field are routed to the currently selected machine (chip row on top)

Protocol notes (for implementers): fixed-size packets (32/64 B, little-endian) with a checksum byte and a SHA-512-iterated magic number; per-connection keys derived via PBKDF2-HMAC-SHA512 (100k iterations) from the shared security key, then AES-256-CBC streaming. The PC accepts unknown machines that complete the challenge-handshake with the correct key. The PC needs **v2026.11.22.9+** for auto-discovery and **v2026.11.22.13+** for attachments & Chinese input.

## Building

Requires Android SDK (Platform 34) + JDK 17.

```bash
cd mobile
./gradlew :app:assembleDebug
# output: app/build/outputs/apk/debug/app-debug.apk
```

Android Studio: open the `mobile/` folder directly.

## Notes

- The phone never touches Tailscale/VPN networks — it connects over whatever IP path reaches the PC (LAN Wi-Fi is the normal case)
- Device name is ASCII, up to 32 chars (protocol constraint)
- The PC's pairing key is pre-shared: the phone must enter the same key shown in the PC settings
