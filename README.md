<div align="center">
  <a href="https://ligdesign.win/mouse"><img src="docs/banner.jpg" alt="无界鼠标 Boundless Mouse" width="100%"></a>

  <h1>无界鼠标 · Boundless Mouse</h1>

  **一套键鼠，穿梭多块屏幕；一只橘猫，连接电脑与安卓。**

  从 Microsoft PowerToys「Mouse Without Borders」独立重制的开源版本：现代化设置界面、免安装单文件、6 套指针主题，以及可遥控也可作为被控屏加入矩阵的安卓端。

  [![Release](https://img.shields.io/github/v/release/Samuel5945/lig-mouse?label=Release&color=3b6ff6)](https://github.com/Samuel5945/lig-mouse/releases)
  [![Windows](https://img.shields.io/badge/Windows-10%20%2F%2011-0078D4?logo=windows11&logoColor=white)](https://github.com/Samuel5945/lig-mouse/releases/tag/v0.3.0)
  [![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](https://github.com/Samuel5945/lig-mouse/releases/tag/v0.3.0)
  [![License](https://img.shields.io/badge/License-MIT-22c55e.svg)](LICENSE)

  **中文** · <a href="README.en.md">English</a><br>
  <a href="https://ligdesign.win/mouse">官网</a> · <a href="#download">立即下载</a> · <a href="#quickstart">快速上手</a> · <a href="#android">安卓端</a> · <a href="#developer">开发者专区</a>

</div>

<a id="download"></a>

## 下载与安装

当前版本 **0.3**。GitHub Release 与网盘附件内容一致，任选其一即可：

| 安装包 | 适用平台 | 大小 | 说明 |
| --- | --- | --- | --- |
| `lig-mouse-standalone-0.3.exe` | Windows 10 1809+ / Windows 11 | 约 90 MB | 免安装单文件，内置 .NET 10 运行时；首次启动自解压，之后启动约 0.3 秒 |
| `lig-mouse-android-0.3.apk` | Android 8.0+（手机 / 平板） | 约 9 MB | 安卓遥控与触控台、本机被控入矩阵、安卓互控；需与电脑在同一局域网 |

**下载渠道**：
- [GitHub Release v0.3.0](https://github.com/Samuel5945/lig-mouse/releases/tag/v0.3.0)（推荐，附件直下）
- [夸克网盘](https://pan.quark.cn/s/e34991addbf7)（无需提取码）
- [百度网盘](https://pan.baidu.com/s/1X5WIU_VOaB0_0vDUgAraqw?pwd=x2pl)（提取码已拼在链接中，密码 `x2pl`）

> **装机前请注意**
> - 桌面程序仅依赖 Windows 自带的 .NET Framework 4.8；单文件内置运行时解压到 `%LOCALAPPDATA%\Programs\MouseWithoutBorders\app`。
> - 首次启动若弹出 Windows 防火墙提示，请点击**允许**，否则其他电脑无法连入。
> - 程序未做代码签名，SmartScreen 若提示「未知发布者」，点击**仍要运行**即可。
> - 若系统曾装过完整版 PowerToys 且残留旧配置导致托盘图标不显示，v0.1.1 及以上版本已自动兼容绕过。

<a id="quickstart"></a>

## 快速上手

1. **两台电脑配对**：分别运行无界鼠标，在「连接与配对」页复制其中一台的安全码填到另一台（或两端填相同安全码），点击**连接**。
2. **确认屏幕方位**：进入「布局」页调整屏幕相对位置；鼠标移到屏幕边缘即可切到另一台电脑，剪贴板与文件拖拽同步可用。
3. **接入安卓设备**：安卓端与电脑连同一 Wi-Fi，App 会自动发现局域网电脑。填安全码后可选「遥控电脑」进入触控台，或切到「本机被控入矩阵」让电脑鼠标直接滑入这台安卓设备。

## 桌面端特性

- **跨屏矩阵协同**：光标移到屏幕边缘自动切换电脑；剪贴板、文件拖拽跨机使用；配对只需「机器名 + 安全码」（TCP 15100 / 15101），不依赖账号或云端服务。
- **独立轻量运行**：不依赖 PowerToys 主程序，不写 PowerToys 设置项；常驻系统托盘，再次双击 exe 唤出已有实例而不重复启动。
- **现代化双语界面**：无边框圆角窗口，连接与配对 / 布局 / 选项 / 指针 / 关于分栏；标题栏一键切换 `中文 / EN`，默认跟随系统语言；冷启动带品牌加载动画，不再灰白闪屏。
- **自动检查更新**：启动器每次启动检查一次官网清单（12 小时内不重复），后台线程请求、断网不影响启动；发现新版本提供「去下载 / 以后再说 / 跳过此版本」。
- **指针主题与手感**：
  - 5 套自绘主题 + 默认跟随系统，每套 17 个标准指针角色。
  - 尺寸 100%–300% 可调，母版覆盖 32–256 px 多档，任意 DPI 下点击热点命中精确像素。
  - 支持导入自定义主题（文件夹 / zip）、删除自定义主题或一键恢复内置主题。
- **晃动放大**：找不到鼠标时快速左右晃动，指针临时放大 2.2 倍，停晃约 1.2 秒自动还原。

### 指针主题一览

<table>
  <tr>
    <td align="center"><strong>橘猫 · Orange Cat</strong><br><img src="docs/themes/theme-cat.png" width="240" alt="橘猫指针主题"></td>
    <td align="center"><strong>猫咪 · Chibi</strong><br><img src="docs/themes/theme-chibi.png" width="240" alt="猫咪指针主题"></td>
    <td align="center"><strong>青蛙 · Frog</strong><br><img src="docs/themes/theme-frog.png" width="240" alt="青蛙指针主题"></td>
  </tr>
  <tr>
    <td align="center"><strong>圆润 · Rounded</strong><br><img src="docs/themes/theme-round.png" width="240" alt="圆润指针主题"></td>
    <td align="center"><strong>像素 · Pixel</strong><br><img src="docs/themes/theme-pixel.png" width="240" alt="像素指针主题"></td>
    <td align="center"><strong>默认 · 跟随系统</strong><br><img src="docs/themes/theme-system.png" width="240" alt="默认系统指针主题"></td>
  </tr>
</table>

### 桌面界面预览

| 中文界面 | English UI |
| --- | --- |
| <img src="docs/modern-ui.png" width="430" alt="中文设置界面"> | <img src="docs/modern-ui-en.png" width="430" alt="English settings UI"> |

旧版经典界面仍保留，可从左下角「旧界面 / Classic UI」进入。

<a id="android"></a>

## 安卓端（手机 / 平板）

安卓 App 支持**两种角色**：既能把安卓设备当作电脑的无线触控板与键盘，也能让这台安卓设备**作为被控屏加入电脑矩阵**（电脑光标跨屏滑入安卓屏幕并点击）。界面支持中英文切换。

- **双模式连接页**：
  - 「遥控电脑」：分步选电脑、填安全码，连接后自动进入触控台。
  - 「本机被控入矩阵」：后台直接加入电脑矩阵，**无需先进入触控台**；独立状态栏与权限/灵敏度设置，手机、平板通用。
- **触控台**：默认展开大触控区（矩阵布局收起可展开）；单指移动、点按左键、双指点按右键、三指点按中键、双指滚动、长按拖拽；右上角一键断开且带确认保护。
- **键盘与快捷栏**：支持中文与 emoji 直接输入电脑焦点窗口；30 个快捷预设覆盖剪切/复制/粘贴/全选、撤销/重做/保存/纯粘贴、Alt+Tab、Win+D、任务管理器等组合键；长按拖动排序、点按移除，编辑面板可显隐/置顶/恢复默认。
- **发送行为可控**：App 端点「发送」默认等同电脑回车；在电脑设置页关闭「手机上发送等同电脑发送」后，只输入文字到当前输入框而不提交。
- **附件直传**：图片、视频与任意文件走局域网直传电脑 `下载\无界鼠标手机端\`；图片自动写入电脑剪贴板并粘贴到焦点窗口。
- **多机与保活**：同时连接矩阵内多台电脑并跟随边缘切换；UDP 广播自动发现免输 IP；前台服务保活，选文件或切后台不断连。
- **安卓互控（经电脑中继）**：控制端「遥控电脑」连接页会自动列出同一局域网内已开启「本机被控」的安卓设备，点卡片即可经电脑中继进入触控台操控另一台安卓。被控端需开启「本机被控」并保持**无障碍服务与悬浮窗权限开启**（系统回收无障碍权限时触控不会生效），且两端连接同一台电脑中继（检索走 UDP `15105`）。

### 手机界面预览

| 连接页 · 遥控电脑 | 本机被控入矩阵 | 触控台 |
| --- | --- | --- |
| <img src="docs/mobile-connect-zh.png" width="250" alt="中文遥控连接页"> | <img src="docs/mobile-node-zh.png" width="250" alt="中文本机被控入矩阵页"> | <img src="docs/mobile-touchpad-zh.png" width="250" alt="中文触控台"> |

<details>
<summary>查看英文界面截图（English UI）</summary>
<br>
<table>
  <tr>
    <td align="center"><strong>Remote connection</strong><br><img src="docs/mobile-connect-en.png" width="250" alt="Remote connection"></td>
    <td align="center"><strong>Join matrix as a controlled device</strong><br><img src="docs/mobile-node-en.png" width="250" alt="Join matrix"></td>
    <td align="center"><strong>Touchpad</strong><br><img src="docs/mobile-touchpad-en.png" width="250" alt="Touchpad"></td>
  </tr>
</table>
</details>

安卓端使用说明、权限配置与协议细节见 [mobile/README.zh-CN.md](mobile/README.zh-CN.md)（[English](mobile/README.md)）。

## 安全与隐私

- **纯局域网通信**：不连接任何云端服务，没有遥测，传输只发生在同一局域网内。
- **加密握手**：配对凭据为安全码；手机端用 PBKDF2-HmacSHA512（10 万轮）派生 AES-256-CBC 密钥，明文安全码只出现在握手包中。
- **严格校验**：只有持正确安全码的设备会被自动接受，密钥错误时电脑端直接断开连接。
- **防火墙端口**：需放行 TCP `15100`（电脑主控通道）与 `15101`（手机主控通道）；自动发现使用 UDP 广播（安卓互控的被控检索另用 UDP `15105`）。在不可信网络中使用时请自行更换默认安全码。

## 常见问题与进阶设置

<details>
<summary><strong>自动检查更新的具体机制</strong></summary>

两端读取同一份官网清单：<https://ligdesign.win/mouse-update.json>（格式见 [lig-site](https://github.com/Samuel5945/lig-site) 仓库根目录 `mouse-update.json`）。

- **电脑端**：单文件启动器每次启动读一次清单（12 小时内不重复），版本高于 `Launcher.AppVersion` 时弹窗；检查在后台线程执行，无网络或清单不可达只写入日志不影响启动，日志位于 `%LOCALAPPDATA%\Programs\MouseWithoutBorders\launcher.log`（搜索 `update check`）。
- **安卓端**：App 启动时比对 `BuildConfig.VERSION_NAME`，弹窗同样提供三个出口，跳过记录按版本号保存在本机。
- 设置环境变量 `MWB_NO_UPDATE_CHECK=1` 可关闭电脑端自动检查（供自检使用）。
</details>

<details>
<summary><strong>启动日志与故障排查</strong></summary>

- 启动日志：`%LOCALAPPDATA%\Programs\MouseWithoutBorders\launcher.log`
- 一直连不上时优先检查：两台设备是否同一局域网、Windows 防火墙是否放行 15100/15101、两端安全码是否完全一致。
- 完整版 PowerToys 遗留的 `settings.json` 可能导致托盘图标或界面不出现，v0.1.1+ 已自动处理。
</details>

<a id="developer"></a>

## 开发者专区

> **仓库性质说明**：本仓库是 PowerToys 的**派生片段**，只包含 Mouse Without Borders 模块与相关改动，并非完整 PowerToys；不能单独 clone 后直接编译，需以上游源码为底座（见 [BUILD.md](BUILD.md)）。

<details>
<summary><strong>仓库目录结构</strong></summary>

```text
src/modules/MouseWithoutBorders/         MWB 模块源码（含本仓库的改动）
src/settings-ui/Settings.UI.Library/     只放被改动的 MouseWithoutBordersProperties.cs
launcher/Launcher.cs                     单文件版自解压启动器源码
launcher/UpdateCheck.cs                  自动检查更新：读官网清单、比版本
launcher/UpdateForm.cs                   「发现新版本」提示窗
mobile/                                  安卓端 App（Kotlin + Jetpack Compose）
build-local/                             本机构建脚本与指针资源生成工具
docs/                                    README 截图与主题预览图
BUILD.md                                 编译说明
```
</details>

<details>
<summary><strong>相对上游 PowerToys 的主要改动</strong></summary>

| 文件 | 改动 |
| --- | --- |
| `App/Form/Modern/ModernUI.cs` | 新增。调色板、圆角卡片、扁平按钮、开关、分段控件、机器矩阵预览等自绘控件 |
| `App/Form/Modern/ModernSettingsForm.cs` | 新增。无边框圆角窗口，连接与配对 / 布局 / 选项 / 指针 / 关于等页面；按窗口 DPI 缩放，带最小尺寸与自动复位 |
| `App/Core/MachineStuff.cs` | `ShowMachineMatrix()` 打开新设置窗口；保留旧版经典界面入口；安卓被控节点自动补入矩阵槽位 |
| `App/Class/PhoneDiscoveryServer.cs` | 新增。UDP 广播应答，手机端免手输 IP |
| `App/Class/PhoneFileServer.cs` | 新增。接收手机附件并落盘，支持图片写入剪贴板并自动粘贴 |
| `App/Class/InputSimulation.cs` | 新增 Unicode 文本注入分支（`KEYEVENTF_UNICODE`），支持手机直输中文与 emoji |
| `App/Class/PointerFx.cs`、`CursorSynth.cs`、`CursorThemeStore.cs` | 指针主题、多尺寸精确像素合成、自定义主题导入/删除/恢复内置 |
| `src/settings-ui/.../MouseWithoutBordersProperties.cs` | 构造函数中设 `ShowOriginalUI = true`，使独立版使用自带托盘与设置窗口 |
</details>

<details>
<summary><strong>编译环境要求</strong></summary>

需要 PowerToys 完整上游源码、.NET 10 SDK、VS Build Tools（C++ 工作负载）和 Windows SDK。先编原生依赖，再用 `dotnet msbuild` 编 App 项目，最后 publish 并补齐 publish 不会带出的原生 DLL。详细步骤见 [BUILD.md](BUILD.md)。

安卓端：JDK 17 + Android SDK（Platform 34），在 `mobile/` 下执行 `gradlew :app:assembleDebug`（或用 Android Studio 直接打开 `mobile/`）。
</details>

## 开源许可与声明

- 上游版权与许可证：[LICENSE](LICENSE)（MIT，Copyright (c) Microsoft Corporation）；本仓库的改动同样以 MIT 发布。
- 「Mouse Without Borders / 无界鼠标」源自微软 PowerToys 模块；本仓库为社区独立重制，与微软无隶属或背书关系，详见 [NOTICE.md](NOTICE.md)。
- 项目主页：<https://ligdesign.win/mouse>
