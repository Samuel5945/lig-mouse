# 本机补丁式出包（无需 .NET SDK / Win11）

完整出包流程见 [BUILD.md](../BUILD.md)（上游源码覆盖式构建）。本目录提供**本机增量出包**方案：改了
`src/` 下 C# 源码后，无需上游 PowerToys 源码、.NET SDK 或 VS C++ 工具链，直接对着**本机已安装的应用
目录**（`%LOCALAPPDATA%\Programs\MouseWithoutBorders\app`，含自包含 .NET 运行时和全部依赖 DLL）重编
主程序 DLL，重打包单文件版。

前置条件（本机已验证）：
- Visual Studio 2026/18+ Community（提供 Roslyn csc；`C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe` 亦可编启动器）
- 本机已安装过 无界鼠标 单文件版（作为 payload 来源与 net10 运行时来源）
- 本机就是 Windows 10 1809+ x64（Win11 亦可，已在 Win11 上验证；注意 Win10 与 Win11 需各自实测一遍 UI）

## 步骤（全部在本仓库根目录执行）

> 使用 `build.ps1` 一键跑完全部步骤时，还会同时重编并替换 `PowerToys.MouseWithoutBordersHelper.dll`
> （因为 `IClipboardHelper.cs` / `FormHelper.cs` 归主程序和 Helper 共用，接口或拖拽校验逻辑改动后，
> 只换主程序 DLL 会跟预编译的旧 Helper 不兼容）。手动按下面分步执行时需自行补上 Helper 的编译。

```bat
set CSC="C:\Program Files\Microsoft Visual Studio\18\Community\MSBuild\Current\Bin\Roslyn\csc.exe"
set IBX=c:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe

rem 1. 生成编译清单（引用=已安装目录的托管 DLL；源码=App 树按 csproj 排除规则 + 补丁源码）
powershell -NoProfile -ExecutionPolicy Bypass -File build-local\genlist.ps1

rem 2. 编译并运行资源重建工具（借用 payload 的 apphost 在 net10 下用 PreserializedResourceWriter
rem    重建全部 .resources；legacy 二进制条目会被跳过——代码只读 Icon/Image 条目）
mkdir dist\tool-run
xcopy /E /I /Y "%LOCALAPPDATA%\Programs\MouseWithoutBorders\app\*" dist\tool-run\
%CSC% -noconfig -nologo -nostdlib+ -unsafe+ -target:winexe -platform:x64 -langversion:latest ^
  -out:dist\tool-run\PowerToys.MouseWithoutBorders.dll @build-local\ResourceGen\refs.rsp ^
  build-local\ResourceGen\Program.cs
dist\tool-run\PowerToys.MouseWithoutBorders.exe

rem 3. 生成资源嵌入行并编译主程序 DLL（-target:winexe 保留入口点，输出名为 .dll）
powershell -NoProfile -ExecutionPolicy Bypass -File build-local\mkresrsp.ps1
%CSC% -noconfig -nologo -nostdlib+ -unsafe+ -target:winexe -platform:x64 -langversion:latest ^
  -define:TRACE;SHOW_ON_WINLOGON;CODE_ANALYSIS;CUSTOMIZE_LOGON_SCREEN ^
  -out:dist\build\PowerToys.MouseWithoutBorders.dll @dist\build\compile2.rsp

rem 4. 组装 payload：已安装目录 → stage（换上新 DLL）→ zip
xcopy /E /I /Y "%LOCALAPPDATA%\Programs\MouseWithoutBorders\app\*" dist\stage\
copy /Y dist\build\PowerToys.MouseWithoutBorders.dll dist\stage\
del dist\stage\PowerToys.MouseWithoutBorders.pdb
powershell -Command "Compress-Archive -Path 'dist\stage\*' -DestinationPath 'dist\payload.zip' -Force"

rem 5. 编译单文件版启动器（内置 csc 即可；记得先手动改 launcher/Launcher.cs 的 PayloadVersion）
%IBX% -nologo -target:winexe -platform:x64 -optimize+ ^
  -out:dist\无界鼠标-单文件版.exe -win32icon:dist\Logo.ico ^
  -resource:dist\payload.zip,payload.zip ^
  -r:System.Windows.Forms.dll -r:System.Drawing.dll ^
  -r:System.IO.Compression.dll -r:System.IO.Compression.FileSystem.dll ^
  launcher\Launcher.cs
```

## 已知坑（都是本目录脚本已处理过的）

- **必须全部嵌入 resx**：SDK 构建默认把 App 树下所有 `.resx` 嵌入，漏一个（如 `frmScreen.resx`）
  会让 `FrmScreen..ctor()` 抛 `MissingManifestResourceException`，主窗口不创建、应用变僵尸。
- **嵌入名跟类名走，不跟文件路径**：`ComponentResourceManager(typeof(FrmScreen))` 要
  `MouseWithoutBorders.FrmScreen.resources`（类命名空间+类名），且**末尾必须带 `.resources` 后缀**。
- **图标必须 Preserialized**：resx 里的 Icon/Bitmap 若按 legacy ResourceWriter 落成
  BinaryFormatter 序列化，.NET 10 读取直接抛（BinaryFormatter 已移除，runtimeconfig 开关也救不了）。
  必须走 `System.Resources.Extensions.PreserializedResourceWriter` + `AddTypeConverterResource`
  （原始 PNG/ICO 字节）。这就是 `ResourceGen/` 工具存在的原因——VS 的 full-Framework MSBuild
  `GenerateResource` 即使设了 `GenerateResourceUsePreserializedResources` 也仍输出 legacy 格式。
- **二进制条目可以跳过**：全代码只有 5 处 `GetObject`（全是 Icon/Image 且都是 bytearray/FileRef），
  binary.base64 条目没人读，跳过即可。
- **主程序 DLL 要有入口点**：apphost 要求 dll 带 `Main` 的 EntryPointToken，
  `-target:library` 会 `MissingMethodException: Entry point not found`，用 `-target:winexe` 输出 .dll 名。
- **元数据必须与已部署版本一致**：`AssemblyProduct="PowerToys"`（`MyID`/窗口标题/单实例事件名派生自它）、
  `AssemblyVersion` 与原 dll 相同（事件名含版本号）。
- **GPOWrapper 是原生 WinRT 组件**，csc 引用不了：`GpoWrapperStub.cs` 用行为一致的 C# 读注册表实现替代
  （值名从原 dll 的 UTF-16 字符串提取）。它只用于本机补丁构建，**不要**放进 `src/`（Win11 正式构建会重复定义）。
- **`[LibraryImport]` 方法需要手写实现**：`NativeMethodsImpl.cs` 提供 4 个 extern partial 方法的经典
  P/Invoke 实现（纯 csc 没有 SDK 源生成器）。

## 版本号

每次改动 payload 内容（`src/` 或 `ResourceGen` 产物），记得同步修改 `launcher/Launcher.cs` 的
`PayloadVersion`（如 `2026.11.21.6`），否则老安装不会重新解压。
