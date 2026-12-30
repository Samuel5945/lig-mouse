# Patch build: recompile the main app DLL from src/ and repack the single-file exe.
# Usage: powershell -NoProfile -ExecutionPolicy Bypass -File build-local\build.ps1
# Needs: an installed copy of the app (payload + net10 runtime source) and a Roslyn csc.
$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
Set-Location $repo

function Find-Roslyn {
    $roots = @(
        (Join-Path $env:ProgramFiles 'Microsoft Visual Studio'),
        (Join-Path ${env:ProgramFiles(x86)} 'Microsoft Visual Studio')
    )
    foreach ($root in $roots) {
        if (-not (Test-Path $root)) { continue }
        $hit = Get-ChildItem -Path $root -Recurse -Filter 'csc.exe' -ErrorAction SilentlyContinue |
            Where-Object { $_.FullName -like '*\Roslyn\csc.exe' } |
            Sort-Object FullName -Descending |
            Select-Object -First 1
        if ($hit) { return $hit.FullName }
    }
    return $null
}

$roslyn = Find-Roslyn
$fw = Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319\csc.exe'
if (-not $roslyn) { throw 'Roslyn csc not found. Install Visual Studio Build Tools or the .NET SDK.' }
if (-not (Test-Path $fw)) { throw "Framework compiler not found: $fw" }
Write-Host "roslyn = $roslyn"

$appDir = Join-Path $env:LOCALAPPDATA 'Programs\MouseWithoutBorders\app'
$mainExe = Join-Path $appDir 'PowerToys.MouseWithoutBorders.exe'
if (-not (Test-Path $mainExe)) { throw "Installed app not found: $appDir" }

# 1. compile lists (references + sources)
& powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'genlist.ps1')

# 2. resource builder: compile, then run it inside the app's runtime to rebuild .resources
$toolRun = Join-Path $repo 'dist\tool-run'
if (Test-Path $toolRun) { Remove-Item $toolRun -Recurse -Force }
New-Item -ItemType Directory -Path $toolRun | Out-Null
Copy-Item (Join-Path $appDir '*') $toolRun -Recurse -Force
& $roslyn '-noconfig' '-nologo' '-nostdlib+' '-unsafe+' '-target:winexe' '-platform:x64' '-langversion:latest' `
    "-out:$(Join-Path $toolRun 'PowerToys.MouseWithoutBorders.dll')" `
    "@$(Join-Path $PSScriptRoot 'ResourceGen\refs.rsp')" `
    (Join-Path $PSScriptRoot 'ResourceGen\Program.cs')
if ($LASTEXITCODE -ne 0) { throw 'ResourceGen compile failed.' }
# ResourceGen is compiled as a winexe: PowerShell launches GUI exes async, so
# wait explicitly or csc later races it on the freshly written .resources files.
$genProc = Start-Process -FilePath (Join-Path $toolRun 'PowerToys.MouseWithoutBorders.exe') -Wait -PassThru
if ($genProc.ExitCode -ne 0) { throw 'ResourceGen run failed.' }

# 3. turn the generated .resources into -res: lines
& powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'mkresrsp.ps1')

# 4. main app DLL (winexe target keeps the entry point the apphost needs)
$outDll = Join-Path $repo 'dist\build\PowerToys.MouseWithoutBorders.dll'
& $roslyn '-noconfig' '-nologo' '-nostdlib+' '-unsafe+' '-target:winexe' '-platform:x64' '-langversion:latest' `
    '-define:TRACE;SHOW_ON_WINLOGON;CODE_ANALYSIS;CUSTOMIZE_LOGON_SCREEN' `
    "-out:$outDll" "@$(Join-Path $repo 'dist\build\compile2.rsp')"
if ($LASTEXITCODE -ne 0) { throw 'Main DLL compile failed.' }

# 4b. Helper DLL（与主程序共用 IClipboardHelper 接口：接口签名或 FormHelper 变化时必须一起重编，
# 否则预编译的旧 Helper 调新接口会 RPC 失败 / 拖拽代次为 0 被忽略）。沿用已安装的 exe 启动壳。
$appSrc = Join-Path $repo 'src\modules\MouseWithoutBorders\App'
$helperDir = Join-Path $appSrc 'Helper'
$helperOutDir = Join-Path $repo 'dist\build\helper'
$helperDll = Join-Path $helperOutDir 'PowerToys.MouseWithoutBordersHelper.dll'
$helperRsp = Join-Path $helperOutDir 'compile.rsp'
$helperRspLines = @(Get-Content (Join-Path $PSScriptRoot 'ResourceGen\refs.rsp'))
$helperRspLines += '-res:"' + (Join-Path $helperOutDir 'MouseWithoutBorders.FormDot.resources') + '","MouseWithoutBorders.FormDot.resources"'
$helperRspLines += '-res:"' + (Join-Path $helperOutDir 'MouseWithoutBorders.FormHelper.resources') + '","MouseWithoutBorders.FormHelper.resources"'
$helperSrcs = @(
    'Helper\FormDot.Designer.cs',
    'Helper\FormDot.cs',
    'Helper\FormHelper.Designer.cs',
    'Helper\FormHelper.cs',
    'Helper\NativeMethods.cs',
    'Helper\Program.cs',
    'Class\ClipboardHelperIpc.cs',
    'Class\IClipboardHelper.cs',
    'Class\IpcChannel.cs',
    'Core\IpcChannelHelper.cs'
)
foreach ($s in $helperSrcs) { $helperRspLines += '"' + (Join-Path $appSrc $s) + '"' }
$helperRspLines += '"' + (Join-Path $PSScriptRoot 'AssemblyAttrs.cs') + '"'
$helperRspLines += '"' + (Join-Path $PSScriptRoot 'GpoWrapperStub.cs') + '"'
Set-Content -Path $helperRsp -Value $helperRspLines -Encoding UTF8
& $roslyn '-noconfig' '-nologo' '-nostdlib+' '-unsafe+' '-target:winexe' '-platform:x64' '-langversion:latest' `
    '-define:MM_HELPER;TRACE;SHOW_ON_WINLOGON;CODE_ANALYSIS;CUSTOMIZE_LOGON_SCREEN' `
    "-out:$helperDll" "@$helperRsp"
if ($LASTEXITCODE -ne 0) { throw 'Helper DLL compile failed.' }

# 5. stage the payload with the new DLL and wwwroot, then zip it
# wwwroot 同步必须先删后拷：Copy-Item 对已存在目标会把源复制成目标的子目录。
$wwwroot = Join-Path $repo 'src\modules\MouseWithoutBorders\App\wwwroot'
$installedWwwroot = Join-Path $appDir 'wwwroot'
if (Test-Path $wwwroot) {
    if (Test-Path $installedWwwroot) { Remove-Item $installedWwwroot -Recurse -Force }
    Copy-Item $wwwroot $installedWwwroot -Recurse -Force
    Write-Host "wwwroot synced to $appDir"
}
$stage = Join-Path $repo 'dist\stage'
if (Test-Path $stage) { Remove-Item $stage -Recurse -Force }
New-Item -ItemType Directory -Path $stage | Out-Null
Copy-Item (Join-Path $appDir '*') $stage -Recurse -Force
Copy-Item $outDll $stage -Force
Copy-Item $helperDll $stage -Force
Remove-Item (Join-Path $stage 'PowerToys.MouseWithoutBorders.pdb') -Force -ErrorAction SilentlyContinue
$payload = Join-Path $repo 'dist\payload.zip'
if (Test-Path $payload) { Remove-Item $payload -Force }
Compress-Archive -Path (Join-Path $stage '*') -DestinationPath $payload -Force

# 6. single-file launcher (按 Launcher.AppVersion 输出 lig-mouse-standalone-X.Y.exe)
$launcherSrc = Get-Content (Join-Path $repo 'launcher\Launcher.cs') -Raw
$verMatch = [regex]::Match($launcherSrc, 'AppVersion\s*=\s*"([^"]+)"')
$verLabel = if ($verMatch.Success) { $verMatch.Groups[1].Value } else { '0.3' }
$exePath = Join-Path $repo ("dist\lig-mouse-standalone-{0}.exe" -f $verLabel)
& $fw '-nologo' '-target:winexe' '-platform:x64' '-optimize+' "-out:$exePath" `
    "-win32icon:$(Join-Path $repo 'dist\Logo.ico')" "-resource:$payload,payload.zip" `
    '-r:System.Windows.Forms.dll' '-r:System.Drawing.dll' `
    '-r:System.IO.Compression.dll' '-r:System.IO.Compression.FileSystem.dll' `
    '-r:System.Web.Extensions.dll' `
    (Join-Path $repo 'launcher\Launcher.cs') `
    (Join-Path $repo 'launcher\UpdateCheck.cs') `
    (Join-Path $repo 'launcher\UpdateForm.cs')
if ($LASTEXITCODE -ne 0) { throw 'Launcher compile failed.' }

Write-Host ''
Write-Host "built: $exePath"
Get-Item $exePath | Select-Object Name, Length, LastWriteTime | Format-List
