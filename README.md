# 无界鼠标（Mouse Without Borders）独立版

[English](README.en.md) | 中文

从 [Microsoft PowerToys](https://github.com/microsoft/PowerToys) 源码里单独编译出来的 **Mouse Without Borders（无界鼠标）**，不带 PowerToys 其余模块；设置界面整套重做为现代风格，并额外提供免安装的单文件 exe。

![设置界面](docs/modern-ui.png)

## 功能

- 一套键鼠控制多台电脑：鼠标移到屏幕边缘自动切到另一台机器，剪贴板、文件拖拽也能跨机使用
- 两机配对只需要「机器名 + 安全码」，TCP 15100 / 15101
- 独立运行，不依赖 PowerToys 主程序、不写 PowerToys 的设置项
- 程序常驻后台；再次双击 exe 会唤出已运行实例的设置界面，不会重复启动
- 设置界面中英双语：标题栏一键「EN / 中文」切换，默认跟随系统语言
- 单文件版自带 .NET 10 运行时，目标机不用另装运行库
- **手机端（安卓）**：手机变触控板+键盘，局域网附件直传，UI 支持中英文

## 手机端（安卓）

配套安卓 app：把手机屏幕变成电脑的触控板和键盘，支持中文/英文切换。

- **触控板**：单指移动，点按=左键，双指点按=右键，三指点按=中键，双指滚动，长按拖拽；触摸涟漪反馈
- **键盘**：手机打字（中文/emoji 直输）进电脑焦点窗口并自动回车；剪切/复制/粘贴/全选/方向键快捷键
- **附件直传**：图片/视频/任意文件局域网传输，落盘 `下载\无界鼠标手机端\`；图片自动进电脑剪贴板并粘贴到焦点窗口
- **多机矩阵**：手机同时连接矩阵内全部电脑，跟随 PC 屏幕边缘切换，也可点 chips 手动切换目标
- **自动发现**：UDP 广播免手输 IP；**后台驻留**：前台服务保活，选视频/锁屏不断连

| 中文界面 | English UI |
| --- | --- |
| <img src="docs/mobile-touchpad-zh.png" width="270"> | <img src="docs/mobile-touchpad-en.png" width="270"> |

详见 [mobile/README.zh-CN.md](mobile/README.zh-CN.md)（[English](mobile/README.md)）。

## 下载

到本仓库的 **Releases** 下载 `无界鼠标-单文件版.exe`（约 84 MB）：

- 双击即用；首次启动把运行文件解压到 `%LOCALAPPDATA%\Programs\MouseWithoutBorders\app`，之后启动约 0.3 秒
- 只依赖 Windows 自带的 .NET Framework 4.8（Win10 1809+ / Win11 均内置）
- 首次启动若弹防火墙提示，请点「允许」，否则其他电脑连不进来
- 未做代码签名，SmartScreen 可能提示「未知发布者」，选「仍要运行」
- 启动过程写在 `%LOCALAPPDATA%\Programs\MouseWithoutBorders\launcher.log`
- 若这台机器装过完整版 PowerToys（遗留 settings.json 会让界面和托盘图标都不出现），用 v0.1.1 及以上版本即可自动绕过

## 仓库结构

```
src/modules/MouseWithoutBorders/         MWB 模块源码（含本仓库的改动）
src/settings-ui/Settings.UI.Library/     只放被改动的 MouseWithoutBordersProperties.cs
launcher/Launcher.cs                     单文件版自解压启动器源码
mobile/                                  安卓手机端 app（Kotlin + Jetpack Compose）
docs/                                    界面截图
BUILD.md                                 编译说明
```

## 相对上游的改动

| 文件 | 改动 |
| --- | --- |
| `App/Form/Modern/ModernUI.cs` | 新增。调色板、圆角卡片、扁平按钮、开关、分段控件、机器矩阵预览等自绘控件 |
| `App/Form/Modern/ModernSettingsForm.cs` | 新增。无边框圆角窗口，四个页面：连接与配对 / 屏幕布局 / 选项 / 关于；按窗口 DPI 缩放，带最小尺寸和自动复位 |
| `App/Core/MachineStuff.cs` | `ShowMachineMatrix()` 改为打开新的设置窗口，旧界面仍可从「高级设置（旧界面）」进入 |
| `src/settings-ui/.../MouseWithoutBordersProperties.cs` | 构造函数里 `ShowOriginalUI = true`，让独立版使用自带托盘和设置窗口 |

## 编译

见 [BUILD.md](BUILD.md)。简单说：需要 PowerToys 完整源码、.NET 10 SDK、VS Build Tools（C++ 工作负载）和 Windows SDK；先编原生依赖，再用 `dotnet msbuild` 编 App 项目，最后 publish 并补齐 publish 不会带上的原生 DLL。

## 说明

- 本仓库是 PowerToys 的**派生片段**，只包含 MWB 模块和改动，不是完整 PowerToys，不能单独 clone 后直接编译；编译需要以上游源码为底座。
- 上游版权与许可见 [LICENSE](LICENSE)（MIT）。
