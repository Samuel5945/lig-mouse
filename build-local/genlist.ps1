# Build compile.rsp (references + sources) for the patch-build of the main app DLL.
# Usage: powershell -NoProfile -ExecutionPolicy Bypass -File genlist.ps1
$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
$app = Join-Path $repo 'src\modules\MouseWithoutBorders\App'
$appDir = Join-Path $env:LOCALAPPDATA 'Programs\MouseWithoutBorders\app'
$outDir = Join-Path $repo 'dist\build'
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$outRsp = Join-Path $outDir 'compile.rsp'

# exclusions mirror the App csproj Compile Remove items
$exclDirPrefixes = @('Resources\', 'Service\', 'Helper\')
$exclFiles = @(
  'Control\Machine2.Designer.cs',
  'Control\MachineMatrix.Designer.cs',
  'Form\frmLogon.cs',
  'Form\frmLogon.Designer.cs',
  'Form\Settings\SettingsPage.Designer.cs',
  'Form\Settings\SettingsPage1.Designer.cs',
  'Form\Settings\SettingsPage2.Designer.cs',
  'Form\Settings\SettingsPage3.Designer.cs',
  'Form\Settings\SettingsPage4.Designer.cs')

$sources = Get-ChildItem -Path $app -Recurse -Filter *.cs | ForEach-Object {
  $rel = $_.FullName.Substring($app.Length + 1)
  $skip = $false
  foreach ($d in $exclDirPrefixes) { if ($rel.StartsWith($d)) { $skip = $true } }
  foreach ($f in $exclFiles) { if ($rel -eq $f) { $skip = $true } }
  if (-not $skip) { $_.FullName }
}

# references = all managed DLLs from the installed app dir (skip self + Helper/Service)
$skipDll = @(
  'PowerToys.MouseWithoutBorders.dll',
  'PowerToys.MouseWithoutBordersHelper.dll',
  'PowerToys.MouseWithoutBordersService.dll',
  # 与 Microsoft.Web.WebView2.Core.dll 声明同名类型（CsWinRT 投影），一起引用会 CS0433。
  # 运行时若 Core.dll 确实需要它，会从 app 目录自动加载，所以照常随包分发。
  'Microsoft.Web.WebView2.Core.Projection.dll')
$refs = @()
Get-ChildItem -Path $appDir -Filter *.dll | ForEach-Object {
  if ($skipDll -notcontains $_.Name) {
    try { [System.Reflection.AssemblyName]::GetAssemblyName($_.FullName) | Out-Null; $refs += $_.FullName } catch { }
  }
}

$lines = @()
foreach ($r in $refs) { $lines += '-r:"' + $r + '"' }
foreach ($s in $sources) { $lines += '"' + $s + '"' }
$lines += '"' + (Join-Path $PSScriptRoot 'GpoWrapperStub.cs') + '"'
$lines += '"' + (Join-Path $PSScriptRoot 'AssemblyAttrs.cs') + '"'
$lines += '"' + (Join-Path $PSScriptRoot 'NativeMethodsImpl.cs') + '"'
Set-Content -Path $outRsp -Value $lines -Encoding UTF8

# ResourceGen 的引用清单与主编译完全相同，一并刷新（rsp 含本机用户名路径，必须 UTF-8 BOM）。
$refLines = @(); foreach ($r in $refs) { $refLines += '-r:"' + $r + '"' }
Set-Content -Path (Join-Path $PSScriptRoot 'ResourceGen\refs.rsp') -Value $refLines -Encoding UTF8

"refs=$($refs.Count) sources=$($sources.Count) -> $outRsp"
