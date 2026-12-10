# NOTICE · 来源与署名

本仓库是 **Microsoft PowerToys** 中 [Mouse Without Borders](https://github.com/microsoft/PowerToys/tree/main/src/modules/MouseWithoutBorders) 模块的**派生片段**（derived work），不是微软官方发布，也不代表微软的立场。

## 上游

- 项目：Microsoft PowerToys — https://github.com/microsoft/PowerToys
- 版权：Copyright (c) Microsoft Corporation
- 许可：MIT，全文见 [LICENSE](LICENSE)（本仓库未改动该文件）

## 本仓库新增与改动

均在 MIT 许可下发布，作者：LIG（Samuel5945）。

新增文件：

- `src/modules/MouseWithoutBorders/App/Form/Modern/*` — 现代设置界面（无边框圆角窗口、四个页面、自绘控件）
- `src/modules/MouseWithoutBorders/App/Class/PhoneDiscoveryServer.cs` — 手机端 UDP 自动发现
- `src/modules/MouseWithoutBorders/App/Class/PhoneFileServer.cs` — 手机端附件直传落盘 / 图片进剪贴板
- `src/modules/MouseWithoutBorders/App/Class/CursorSynth.cs`、`PointerFx.cs` 主题相关部分 — 指针主题合成与套用
- `launcher/` — 单文件自解压启动器
- `mobile/` — 安卓手机端（Kotlin + Jetpack Compose）
- `build-local/` — 本机构建脚本

改动文件见 README 的「相对上游的改动」表。

## 名称说明

「Mouse Without Borders / 无界鼠标」是微软 PowerToys 模块的名字。本仓库仅为说明兼容与来源而沿用该名称，**与微软没有隶属、赞助或背书关系**；对外分发时请以「无界鼠标 · 独立版」并注明派生自 PowerToys 的方式呈现。

## 第三方组件

- .NET 10 运行时（单文件版内置，MIT）
- Jetpack Compose / AndroidX（Apache-2.0）
