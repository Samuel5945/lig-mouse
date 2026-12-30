<div align="center">

<h1>无界鼠标 · 安卓端</h1>

**让安卓手机与平板，既是电脑的无线触控台，也是矩阵里的一块被控屏。**

<a href="../README.md">← 返回项目主页</a> · <a href="README.md">English</a><br>

<img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 8.0+">
<img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose">
<img src="https://img.shields.io/badge/License-MIT-22c55e.svg" alt="MIT">

</div>

## 功能概览

安卓端提供**两种独立角色**，在同一个 App 内切换：

- **遥控电脑（Control PC）**
  - **触控板**：默认大触控区，矩阵布局收起可展开；单指移动、点按 = 左键、双指点按 = 右键、三指点按 = 中键、双指滚动、长按拖拽；断开操作带确认弹窗。
  - **中文与文本直输**：输入框支持中文、emoji 直接注入电脑当前焦点窗口；发送行为默认等同电脑回车，电脑端关闭「手机上发送等同电脑发送」后只输入不提交。
  - **可编辑快捷栏**：30 个预设按键，含剪切 / 复制 / 粘贴 / 全选、撤销 / 重做 / 保存 / 纯粘贴（Ctrl+Shift+V）、换行（Shift+Enter）、Alt+Tab、Alt+F4、Win、Win+D、Win+L、Win+E、任务管理器等；长按拖动排序、点按移除，管理面板可显隐、置顶、恢复默认。
  - **附件直传**：图片、视频与任意文件局域网传到电脑 `下载\无界鼠标手机端\`；图片自动进电脑剪贴板并粘贴到焦点窗口。
  - **多机矩阵跟随**：同时连接列表中的多台电脑，跟随电脑屏幕边缘切换自动跟随目标，也可手动切换。
- **本机被控入矩阵（Join Matrix）**
  - 安卓设备作为被控屏加入电脑矩阵，电脑鼠标跨屏滑入后直接操控本机（移动光标、点击、输入等），**无需先进入触控台**。
  - 独立标签页一键开启/关闭，合并状态栏显示连接状态；提供灵敏度调节与权限快捷入口（无障碍服务 + 悬浮窗权限）。
  - 触控台会话断开只结束遥控连接；只要「本机被控入矩阵」仍处于开启状态，后台被控连接会自动恢复，不会退回连接页。
- **通用体验**
  - **UDP 自动发现**：同一 Wi-Fi 下自动搜到电脑，免手输 IP（手动添加 IP 入口保留在折叠面板中）。
  - **后台保活**：前台服务保持连接，选文件、切应用或锁屏不易断连。
  - **中英文切换**：顶栏一键切换 `中文 / EN`，默认跟随系统语言。
  - **自动检查更新**：启动时读取官网清单 `https://ligdesign.win/mouse-update.json`（12 小时内不重复），发现新版本提示「去下载 / 以后再说 / 跳过此版本」，跳过按版本号记忆，网络失败静默跳过。

## 界面预览

| 遥控电脑 | 本机被控入矩阵 | 触控台 |
| --- | --- | --- |
| <img src="../docs/mobile-connect-zh.png" width="250" alt="中文遥控连接页"> | <img src="../docs/mobile-node-zh.png" width="250" alt="中文本机被控入矩阵"> | <img src="../docs/mobile-touchpad-zh.png" width="250" alt="中文触控台"> |

<details>
<summary>查看英文界面截图（English UI）</summary>
<br>
<table>
  <tr>
    <td align="center"><strong>Control PC</strong><br><img src="../docs/mobile-connect-en.png" width="250" alt="Control PC"></td>
    <td align="center"><strong>Join Matrix</strong><br><img src="../docs/mobile-node-en.png" width="250" alt="Join Matrix"></td>
    <td align="center"><strong>Touchpad</strong><br><img src="../docs/mobile-touchpad-en.png" width="250" alt="Touchpad"></td>
  </tr>
</table>
</details>

## 快速开始

**通用准备**：电脑端安装并运行无界鼠标 v0.3+（设置页可查看/复制安全码，开启自动发现与 15101 端口）；安卓设备与电脑连接**同一局域网 Wi-Fi**。

### 模式 A：遥控电脑

1. 打开 App，默认停在「**遥控电脑**」标签，等待自动搜索列出电脑（点「重新搜索电脑」可刷新；找不到时展开「手动添加与设备设置」填 IP 和设备名）。
2. 在「输入安全码」填入电脑端的安全码（16 位）。
3. 点击「**连接并进入触控台**」即可开始控制；附件按钮（`+`）与输入框默认作用于当前选中电脑。
4. 右上角 `X` 断开遥控连接；顶部布局按钮可展开矩阵查看全部在线电脑。

### 模式 B：本机被控入矩阵

1. 切到「**本机被控入矩阵**」标签，填好安全码与设备名（输入即保存，可与电脑端安全码保持一致以直接入矩阵）。
2. 按提示开启**无障碍服务**与**悬浮窗**权限（用于在被控屏上绘制指针与接收点击注入）。
3. 点击「**开启被控并加入矩阵**」：App 在后台连接矩阵，电脑鼠标滑到对应屏幕边缘即可进入本机。
4. 要彻底退出矩阵，回到该标签点击状态栏右侧的「**关闭**」即可。

### 模式 C：安卓互控（经电脑中继）

1. 被控安卓先按「模式 B」开启「本机被控」，并保持**无障碍服务**与**悬浮窗**权限开启（系统更新、清理后台或省电策略可能回收无障碍权限，若对方能发现本机但操控无反应，优先检查这两项是否仍为开启状态）。
2. 控制安卓在「遥控电脑」标签连接**同一台电脑**，连接页会自动列出「可操控的安卓设备」卡片，点击「控制」即可进入触控台操控对方。
3. 数据链路：控制端的鼠标/键盘包发往已连接的电脑 TCP `15101`，由电脑按目标 `machineId` 中继转发给被控安卓；被控安卓通过 UDP `15105` 应答检索。

## 权限说明

| 权限 | 用途 |
| --- | --- |
| 无障碍服务（`PhoneNodeAccessibilityService`） | 「本机被控入矩阵」模式下执行点击、手势与文字输入；纯遥控电脑模式无需开启 |
| 悬浮窗（Draw over other apps） | 在被控屏上显示电脑光标滑入时的指针位置（如橘猫光标） |
| 前台服务与通知 | 保活后台连接，避免系统清理后台进程导致断连 |
| 网络 / 局域网访问 | TCP 15100 / 15101 通信、UDP 广播自动发现与 UDP `15105` 安卓被控检索 |

## 构建

要求：**JDK 17**、**Android SDK Platform 34**。

```bash
cd mobile
./gradlew :app:assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

Windows 若未配置全局 `JAVA_HOME`，可显式指定 JDK 路径（PowerShell）：

```powershell
$env:JAVA_HOME = "C:\Users\PC\.jdks\temurin-17"
gradle :app:assembleDebug
```

也可以直接用 **Android Studio** 打开 `mobile/` 目录构建运行。

<details>
<summary><strong>协议与实现细节（开发者参考）</strong></summary>

复用无界鼠标既有 TCP 主控通道（默认 `15101`），电脑端**无需额外开启服务**：

1. **握手与密钥派生**：TCP 连接 PC:15101 → 双方各发 32 字节明文（16B salt + 16B IV）→ `PBKDF2-HmacSHA512(安全码, salt, 100000 轮, 32B)` 派生 AES-256-CBC 流密钥 → 双向先通过加密流互发 16 字节随机块，之后全部为带校验字节的 32/64 字节定长包（小端，魔数经 SHA-512 迭代）。PC 对持正确安全码完成握手的陌生机器自动接受并学习进机器池。
2. **鼠标包 `Mouse(123)`**：相对移动走 X/Y 偏移编码（±100000）发送 `WM_MOUSEMOVE`；点击/滚轮带偏移走 PC 端「就地注入」分支，不强行拉走光标位置。
3. **键盘包 `Keyboard(122)`**：文本按 UTF-16 码元逐字符发送，自定义标志位 `0x100` 表示 `wVk` 为码元；PC 端 `InputSimulation.SendKey` Unicode 分支转 `KEYEVENTF_UNICODE` 注入（注意 `wVk` 必须为 0，否则退化为 ANSI）。快捷键与组合键走标准虚拟键码序列（先按下修饰键、发送主键、再依次释放）。
4. **心跳与鉴权**：`Heartbeat(20)` 周期保活；密钥错误时 PC 返回 Invalid 包或直接断开，App 提示安全码不匹配。

**协议限制与已知约束**：
- 设备名仅支持 ASCII、最长 32 字节（协议规定）；中文设备名请在电脑端矩阵设置中处理或改用英文名称。
- 连接路径走能直达 PC 的网络接口，App 本身不主动接管 Tailscale / VPN 隧道。
- 建议搭配电脑端 **v0.3** 及以上版本使用，以获得自动发现、附件接收、中文直输、安卓被控入矩阵与安卓互控中继的完整支持。
</details>

## 许可

与主项目一致，以 [MIT](../LICENSE) 发布。
