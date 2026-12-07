# One-off: regenerate ONLY the chibi theme strip.
# gen-previews.ps1 also rebuilds theme-preview-system.png, which reads the live
# registry scheme - and that currently points at the chibi theme, so a full run
# would overwrite the system strip with cat cursors. Kept separate for that reason.
$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
$curDir = Join-Path $repo 'src\modules\MouseWithoutBorders\App\Assets\Cursors\chibi'
$outDir = Join-Path $repo 'src\modules\MouseWithoutBorders\App\wwwroot\assets'

Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
public class ChibiPrevApi
{
    [DllImport("user32.dll", CharSet = CharSet.Unicode, SetLastError = true)] public static extern IntPtr LoadImage(IntPtr h, string name, uint type, int cx, int cy, uint fuLoad);
    [DllImport("user32.dll")] public static extern IntPtr CopyIcon(IntPtr hIcon);
    [DllImport("user32.dll")] public static extern bool DestroyIcon(IntPtr hIcon);
    [DllImport("user32.dll")] public static extern bool SetProcessDpiAwarenessContext(IntPtr value);
}
'@ | Out-Null
Add-Type -AssemblyName System.Windows.Forms,System.Drawing
[void][ChibiPrevApi]::SetProcessDpiAwarenessContext([IntPtr](-4))

$order = @('Arrow.cur','IBeam.cur','Hand.cur','Wait.ani','AppStarting.ani','Crosshair.cur','No.cur','NWPen.cur','Help.cur','Person.cur','Pin.cur','UpArrow.cur','SizeNS.cur','SizeWE.cur','SizeNWSE.cur','SizeNESW.cur','SizeAll.cur')
$cell = 144; $icon = 128; $cols = 6
$rows = [Math]::Ceiling($order.Count / $cols)
$bmp = New-Object System.Drawing.Bitmap ($cols * $cell), ($rows * $cell)
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.Clear([System.Drawing.Color]::Transparent)
$g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
$g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::Half

for ($i = 0; $i -lt $order.Count; $i++) {
    $p = Join-Path $curDir $order[$i]
    if (-not (Test-Path $p)) { Write-Output "missing $p"; continue }
    $h = [ChibiPrevApi]::LoadImage([IntPtr]::Zero, $p, 2, $icon, $icon, 0x10)
    if ($h -eq [IntPtr]::Zero) { Write-Output "load failed $p"; continue }
    $copy = [ChibiPrevApi]::CopyIcon($h)
    [void][ChibiPrevApi]::DestroyIcon($h)
    if ($copy -eq [IntPtr]::Zero) { continue }
    $cursor = New-Object System.Windows.Forms.Cursor($copy)
    $x = ($i % $cols) * $cell + [int](($cell - $icon) / 2)
    $y = [Math]::Floor($i / $cols) * $cell + [int](($cell - $icon) / 2)
    $cursor.Draw($g, (New-Object System.Drawing.Rectangle ($x), ($y), ($icon), ($icon)))
    $cursor.Dispose()
}

$outPath = Join-Path $outDir 'theme-preview-chibi.png'
$bmp.Save($outPath, [System.Drawing.Imaging.ImageFormat]::Png)
Write-Output ("wrote {0} ({1}x{2})" -f $outPath, $bmp.Width, $bmp.Height)
$g.Dispose(); $bmp.Dispose()
