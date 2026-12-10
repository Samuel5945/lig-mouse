# 编译说明

这套代码是 PowerToys 的一个模块片段，编译时以上游源码为底座。

> 本机增量出包：改完 `src/` 下的 C# 后，不搭上游环境也能在本机直接出单文件版，
> 见 [build-local/README.md](build-local/README.md)（对着本机已安装的应用重编主程序 DLL + 重打包）。

## 环境

- Windows 10 1809+ / Windows 11 x64
- .NET SDK 10（`DOTNET_ROOT` 指向 SDK 目录）
- Visual Studio Build Tools 2022，含「使用 C++ 的桌面开发」和 Windows SDK 10.0.26100
- 上游源码：https://github.com/microsoft/PowerToys

## 步骤

1. 把本仓库的 `src/modules/MouseWithoutBorders` 覆盖到上游 `src/modules/MouseWithoutBorders`，`MouseWithoutBordersProperties.cs` 覆盖到 `src/settings-ui/Settings.UI.Library/`。
2. 先编 C++ 原生依赖（PowerToys.Interop、GPOWrapper、ZoomItSettingsInterop 等），用 VS 的 MSBuild 编 `PowerToys.sln` 里对应的 vcxproj。
3. 编 MWB App：

```bat
set DOTNET_ROOT=<dotnet-sdk-dir>
dotnet msbuild src\modules\MouseWithoutBorders\App\MouseWithoutBorders.csproj ^
  /t:Build /p:Configuration=Release /p:Platform=x64 ^
  /p:SkipLongPathsCheck=true /p:RunCodeAnalysis=false ^
  /p:CustomBeforeMicrosoftCommonTargets=<pt-refs.targets> /nologo /v:m
```

`pt-refs.targets` 用来把三个 vcxproj 的 ProjectReference 换成对已编好 winmd 的 Reference，避免 `dotnet msbuild` 去编 vcxproj。内容大致是：

```xml
<Project>
  <ItemGroup>
    <ProjectReference Remove="$(RepoRoot)src\common\ManagedCommon\*.vcxproj" />
    ...
  </ItemGroup>
  <ItemGroup>
    <Reference Include="PowerToys.Interop">
      <HintPath>$(RepoRoot)x64\Release\PowerToys.Interop.winmd</HintPath>
      <Private>false</Private>
    </Reference>
  </ItemGroup>
</Project>
```

4. 发布：

```bat
dotnet publish src\modules\MouseWithoutBorders\App\MouseWithoutBorders.csproj ^
  -c Release -p:Platform=x64 -p:SkipLongPathsCheck=true -p:RunCodeAnalysis=false ^
  -p:CustomBeforeMicrosoftCommonTargets=<pt-refs.targets> -o out
```

5. **publish 不会带原生 DLL**（`Private=false`），必须手工从 `x64\Release` 拷回：

- `PowerToys.MouseWithoutBordersHelper.exe/.dll/.deps.json/.runtimeconfig.json`
- `PowerToys.MouseWithoutBordersService.exe/.dll/.deps.json/.runtimeconfig.json`
- `PowerToys.Interop.dll`、`PowerToys.GPOWrapper.dll`、`PowerToys.ZoomItSettingsInterop.dll`
- `MouseWithoutBorders.exe.manifest`

缺 `PowerToys.Interop.dll` 时，启动会在 Logger 初始化抛 `COMException 0x80040154（类未注册）`。

## 单文件版

`launcher/Launcher.cs` 是一个 .NET Framework 4.8 的自解压壳：把发布目录打成 zip 作为嵌入资源，首次运行解压到 `%LOCALAPPDATA%\Programs\MouseWithoutBorders\app`，再启动主程序。
`launcher/UpdateCheck.cs` 是自动检查更新的网络与解析部分（读官网 `mouse-update.json`，`JavaScriptSerializer` 解析，所以要引 `System.Web.Extensions.dll`），`launcher/UpdateForm.cs` 是「发现新版本」提示窗。编译：

```bat
csc /target:winexe /platform:x64 /optimize+ ^
  /out:无界鼠标-单文件版.exe /win32icon:App\Logo.ico ^
  /resource:payload.zip,payload.zip ^
  /reference:System.Windows.Forms.dll /reference:System.Drawing.dll ^
  /reference:System.IO.Compression.dll /reference:System.IO.Compression.FileSystem.dll ^
  /reference:System.Web.Extensions.dll ^
  launcher\Launcher.cs launcher\UpdateCheck.cs launcher\UpdateForm.cs
```

对外的版本号写在 `Launcher.AppVersion`（当前 `0.1`），更新检查拿它跟官网清单比；安装判定仍然只看 `payload.zip` 的哈希。

### 更新检查自检

不弹界面也能验：`dist\uc-test` 里有 `UpdateCheckTest.cs`（解析 + 版本比较 + 用一个本机 TcpListener 模拟 CDN）和 `MiniServer.cs`（本地静态清单服务器）。

```bat
csc /target:exe /platform:x64 /out:dist\uc-test\uctest.exe ^
  /reference:System.Web.Extensions.dll dist\uc-test\UpdateCheckTest.cs launcher\UpdateCheck.cs
dist\uc-test\uctest.exe path\to\mouse-update.json
```

真机联调时把 `MWB_UPDATE_URL` 指向本地清单再跑启动器，例如
`set MWB_UPDATE_URL=http://127.0.0.1:8732/mouse-update.json`，日志在
`%LOCALAPPDATA%\Programs\MouseWithoutBorders\launcher.log` 的 `update check` 行。
