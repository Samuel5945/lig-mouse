# 无界鼠标·手机端（Android）

把手机屏幕变成 PC 端「无界鼠标」的触控板和键盘：单指滑动控制鼠标、点按/双指点按/三指点按
对应左键/右键/中键、双指滑动滚轮，底部输入框打字（含中文、emoji）直接注入到电脑当前焦点窗口。

## 自动检查更新

App 每次启动读一次官网清单 <https://ligdesign.win/mouse-update.json>，跟 BuildConfig.VERSION_NAME 比；
有新版本弹窗给「去下载 / 以后再说 / 跳过此版本」，12 小时内不重复问，跳过按版本号记在本机。
没网或清单不可达就静默跳过，不打扰使用。

## 协议对接说明（无需 PC 端开任何额外服务）

复用无界鼠标既有的 TCP 主控通道（默认 `15101`）：

1. TCP 连接 PC:15101 → 双方各发 32 字节明文（16B salt + 16B IV）→
   `PBKDF2-HmacSHA512(安全码, salt, 100000 轮, 32B)` 派生 AES-256-CBC 流密钥 →
   双向各先过加密流发 16 字节随机块 → 之后全部为 32/64 字节定长包。
2. 握手：各发 10 个 `Handshake(126)`（随机 Machine1..4），收到对方 Handshake 回
   `HandshakeAck(127)`（Machine1..4 取反），Ack 校验一致即受信；
   PC 端对持正确安全码的陌生机器**自动接受**并学习进机器池。
3. 鼠标包 `Mouse(123)`：相对移动 = X/Y 双轴同时加 ±100000 偏移、dwFlags=0x200（WM_MOUSEMOVE）；
   点击/滚轮 = X/Y 带 100000 偏移走 PC 端「就地注入」分支（不拉光标）。
4. 键盘包 `Keyboard(122)`：文本按 UTF-16 码元逐字符发送，dwFlags 自定义位 `0x100` 表示
   wVk 为码元，PC 端（v2026.11.22.8+，`InputSimulation.SendKey` Unicode 分支，注意
   KEYEVENTF_UNICODE 时 wVk 必须为 0，填 VK_PACKET 会退化成低字节 ANSI 字符）转
   `KEYEVENTF_UNICODE` 注入；快捷键走标准 VK 码。
5. 心跳 `Heartbeat(20)` 每 60 秒；密钥错误 → PC 回 Invalid 包/断开，App 提示「安全码不匹配」。

## 构建

要求：JDK 17、Android SDK（platform 34）。本仓库构建命令（gradle 用系统缓存发行版）：

```bash
cd mobile
JAVA_HOME="C:\Users\PC\.jdks\temurin-17" gradle :app:assembleDebug
# 产物: app/build/outputs/apk/debug/app-debug.apk
```

Android Studio 直接打开 `mobile/` 目录亦可。

| 中文界面 | English UI |
| --- | --- |
| <img src="../docs/mobile-touchpad-zh.png" width="270"> | <img src="../docs/mobile-touchpad-en.png" width="270"> |

## 使用

1. PC 端无界鼠标设置页复制安全码；
2. 手机与 PC 同一局域网，App 填 PC 的局域网 IP（`ipconfig` 查看 IPv4）、端口 15101、安全码；
3. 连接成功后进入触控板页：
   - 单指滑动 = 移动鼠标；点按 = 左键；双指点按 = 右键；三指点按 = 中键；
   - 双指滑动 = 滚轮（横竖都支持）；长按 450ms 后拖动 = 左键拖拽；
   - 底部输入框打字点「发送」（回车/退格/方向键等走快捷键行）；
   - 触控板页期间屏幕保持常亮；断线自动重连（密钥错误除外）。

## 已知限制

- 不做屏幕切换/剪贴板同步（PC 间的核心能力保持不变）；
- 设备名仅 ASCII（协议规定 32 字节 ASCII 机器名）；
- 快捷键目前无 Ctrl/Alt/Win 组合（后续可加粘滞修饰键）。
