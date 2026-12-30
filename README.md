# 无界鼠标 · 独立版（含安卓手机端）

[English](README.en.md) | 中文

[![Release](https://img.shields.io/github/v/release/Samuel5945/lig-mouse?label=release)](https://github.com/Samuel5945/lig-mouse/releases) [![License](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

从 [Microsoft PowerToys](https://github.com/microsoft/PowerToys) 源码里单独拆出来的 **Mouse Without Borders（无界鼠标）**：不带 PowerToys 其余模块，设置界面整套重做成现代风格，另有免安装单文件 exe；配套安卓 App 能把手机变成电脑的触控板和键盘。

官网：<https://ligdesign.win/mouse>

| 中文界面 | English UI |
| --- | --- |
| <img src="docs/modern-ui.png" width="430"> | <img src="docs/modern-ui-en.png" width="430"> |

## 功能

- 一套键鼠控制多台电脑：光标移到屏幕边缘自动切到另一台机器，剪贴板、文件拖拽也能跨机使用
- 配对只要「机器名 + 安全码」，走 TCP 15100 / 15101，不依赖账号或云服务
- 独立运行，不依赖 PowerToys 主程序，也不写 PowerToys 的设置项
- 常驻托盘；再次双击 exe 会唤出已运行实例的设置界面，不会重复启动
- 设置界面中英双语，标题栏一键「EN / 中文」，默认跟随系统语言
- 单文件版自带 .NET 10 运行时，目标机不用另装运行库
- **自动检查更新**：启动器每次启动读一次官网清单（12 小时内不重复），有新版本弹窗提示，可「以后再说」或跳过某一版
- **指针主题**：默认跟随系统，另有猫咪 / 像素复古 / 青蛙 / 圆润 / 橘猫五套自绘，每套 17 个指针角色；尺寸 100%–300% 可调，母版 32–256 px 多档，任意 DPI 都命中精确像素；支持导入自己的主题（文件夹 / zip）、删除与恢复内置
- **晃动放大**：屏幕上快速左右晃动鼠标，指针临时放大 2.2 倍方便找回；停晃约 1.2 秒自动还原
- **冷启动**：设置窗口启动显示品牌加载动画，不再灰白闪一帧

## 手机端（安卓）

把安卓设备变成电脑的触控板和键盘，也能作为被控屏加入电脑矩阵；手机、平板通用，UI 支持中英文切换。

- **双模式连接页**：「遥控电脑」选电脑、填安全码后进入触控台；「本机被控入矩阵」在后台直接加入电脑矩阵让电脑鼠标滑入本机，无需先进入触控台
- **触控板**：大触控区单指移动，点按=左键，双指点按=右键，三指点按=中键，双指滚动，长按拖拽；矩阵布局默认收起可展开，断开有确认保护
- **键盘**：手机打字（中文 / emoji 直输）进电脑焦点窗口并自动回车；剪切 / 复制 / 粘贴 / 全选 / 方向键快捷键；点「发送」默认等同电脑回车，可在电脑端关掉「手机上发送等同电脑发送」改为只输入不提交
- **附件直传**：图片 / 视频 / 任意文件局域网传输，落盘 `下载\无界鼠标手机端\`；图片自动进电脑剪贴板并粘贴到焦点窗口
- **多机矩阵**：手机同时连接矩阵内全部电脑，跟随 PC 屏幕边缘切换，也可点 chips 手动切换目标
- **自动发现**：UDP 广播免手输 IP；前台服务保活，选视频 / 锁屏不断连
- **快捷栏**：长按拖动排序、点按移除，管理面板可显隐 / 置顶 / 恢复默认

| 中文界面 | English UI |
| --- | --- |
| 连接页 · 遥控电脑<br><img src="docs/mobile-connect-zh.png" width="270"> | Remote connection<br><img src="docs/mobile-connect-en.png" width="270"> |
| 本机被控入矩阵<br><img src="docs/mobile-node-zh.png" width="270"> | Join matrix as a controlled device<br><img src="docs/mobile-node-en.png" width="270"> |
| 触控台<br><img src="docs/mobile-touchpad-zh.png" width="270"> | Touchpad<br><img src="docs/mobile-touchpad-en.png" width="270"> |

详见 [mobile/README.zh-CN.md](mobile/README.zh-CN.md)（[English](mobile/README.md)）。

## 下载

当前版本 **0.2**，安装包在 GitHub Release 与网盘都有一份（同一套文件）：

- 下载：[GitHub Release](https://github.com/Samuel5945/lig-mouse/releases/tag/v0.2.0)（附件直下）· [夸克网盘](https://pan.quark.cn/s/e34991addbf7)（无需提取码）· [百度网盘](https://pan.baidu.com/s/1X5WIU_VOaB0_0vDUgAraqw?pwd=x2pl)（提取码已拼在链接里）
- `lig-mouse-standalone-0.2.exe`（约 90 MB）：双击即用，首次启动把运行文件解压到 `%LOCALAPPDATA%\Programs\MouseWithoutBorders\app`，之后启动约 0.3 秒
- `lig-mouse-android-0.2.apk`（约 9 MB）：安卓 8.0+，手机与电脑需在同一局域网

### 自动检查更新

两端都会自动检查更新，读的是同一份清单：<https://ligdesign.win/mouse-update.json>（格式见 [lig-site](https://github.com/Samuel5945/lig-site) 仓库根目录的 `mouse-update.json`）。

- 电脑端：启动器（单文件 exe）在每次启动时顺手问一次，12 小时内不重复；发现比 `Launcher.AppVersion` 新的版本就弹窗，可以「去下载」「以后再说」「跳过此版本」。检查在后台线程做，没网 / 清单不可达只写 `launcher.log`，不影响启动。想看细节：`%LOCALAPPDATA%\Programs\MouseWithoutBorders\launcher.log` 里搜 `update check`。
- 手机端：App 启动时同样读这份清单，跟 `BuildConfig.VERSION_NAME` 比，弹窗同样是三个出口，跳过按版本号记在本机。
- 环境变量 `MWB_NO_UPDATE_CHECK=1` 可关掉电脑端的检查（自检用）。

装机前值得知道的几件事：

- 只依赖 Windows 自带的 .NET Framework 4.8（Win10 1809+ / Win11 均内置）
- 首次启动若弹防火墙提示，请点「允许」，否则其他电脑连不进来
- 未做代码签名，SmartScreen 可能提示「未知发布者」，选「仍要运行」
- 启动过程写在 `%LOCALAPPDATA%\Programs\MouseWithoutBorders\launcher.log`
- 这台机器若装过完整版 PowerToys（遗留 settings.json 会让界面和托盘图标都不出现），v0.1.1 及以上版本会自动绕过

## 仓库结构

```
src/modules/MouseWithoutBorders/         MWB 模块源码（含本仓库的改动）
src/settings-ui/Settings.UI.Library/     只放被改动的 MouseWithoutBordersProperties.cs
launcher/Launcher.cs                     单文件版自解压启动器源码
launcher/UpdateCheck.cs                   自动检查更新：读官网清单、比版本
launcher/UpdateForm.cs                    「发现新版本」提示窗
mobile/                                  安卓手机端 app（Kotlin + Jetpack Compose）
build-local/                             本机构建脚本与指针资源生成工具
docs/                                    界面截图
BUILD.md                                 编译说明
```

## 相对上游的改动

| 文件 | 改动 |
| --- | --- |
| `App/Form/Modern/ModernUI.cs` | 新增。调色板、圆角卡片、扁平按钮、开关、分段控件、机器矩阵预览等自绘控件 |
| `App/Form/Modern/ModernSettingsForm.cs` | 新增。无边框圆角窗口，四个页面：连接与配对 / 屏幕布局 / 选项 / 关于；按窗口 DPI 缩放，带最小尺寸和自动复位 |
| `App/Core/MachineStuff.cs` | `ShowMachineMatrix()` 改为打开新的设置窗口，旧界面仍可从「高级设置（旧界面）」进入 |
| `App/Class/PhoneDiscoveryServer.cs` | 新增。UDP 广播应答，手机端免手输 IP |
| `App/Class/PhoneFileServer.cs` | 新增。接收手机附件，落盘并支持图片入剪贴板 + 自动粘贴 |
| `App/Class/InputSimulation.cs` | 新增 Unicode 文本注入分支，手机端才能直输中文与 emoji |
| `App/Class/PointerFx.cs`、`CursorSynth.cs`、`CursorThemeStore.cs` | 指针主题（默认 / 猫咪 / 像素复古 / 青蛙 / 圆润 / 橘猫）与多档尺寸合成；主题导入 / 删除 / 恢复内置 |
| `src/settings-ui/.../MouseWithoutBordersProperties.cs` | 构造函数里 `ShowOriginalUI = true`，让独立版使用自带托盘和设置窗口 |

## 编译

见 [BUILD.md](BUILD.md)。简单说：需要 PowerToys 完整源码、.NET 10 SDK、VS Build Tools（C++ 工作负载）和 Windows SDK；先编原生依赖，再用 `dotnet msbuild` 编 App 项目，最后 publish 并补齐 publish 不会带上的原生 DLL。

## 安全与隐私

- 传输只发生在局域网内，不连任何云端服务，也没有遥测
- 配对凭据是「安全码」：手机端用 PBKDF2-HmacSHA512（10 万轮）派生 AES-256-CBC 密钥，明文只在握手包里出现
- 只有持正确安全码的机器会被自动接受；密钥错误时 PC 直接断开
- 需要放行的端口：TCP 15100（主控通道）/ 15101（手机端主控）；手机端自动发现另用 UDP 广播
- 若在不可信网络里使用，请自行更换安全码，不要长期沿用默认值

## 说明

- 本仓库是 PowerToys 的**派生片段**，只包含 MWB 模块和改动，不是完整 PowerToys，不能单独 clone 后直接编译；编译需要以上游源码为底座
- 上游版权与许可见 [LICENSE](LICENSE)（MIT，Copyright (c) Microsoft Corporation）；本仓库的改动同样以 MIT 发布
- 「Mouse Without Borders / 无界鼠标」是微软 PowerToys 的模块名，本仓库与微软无隶属或背书关系，详见 [NOTICE.md](NOTICE.md)
