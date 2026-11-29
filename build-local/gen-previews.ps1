# Generate theme preview strips (17 cursor roles per theme) into wwwroot/assets/.
# Usage: powershell -NoProfile -ExecutionPolicy Bypass -File build-local\gen-previews.ps1
# Re-run whenever cursor theme art changes; output is committed with the art.
# Process is made DPI-aware so system cursors come back as real physical bitmaps.
$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
$curDir = Join-Path $repo 'src\modules\MouseWithoutBorders\App\Assets\Cursors'
$outDir = Join-Path $repo 'src\modules\MouseWithoutBorders\App\wwwroot\assets'
New-Item -ItemType Directory -Path $outDir -Force | Out-Null

Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
public class PrevApi
{
    [StructLayout(LayoutKind.Sequential)]
    public struct ICONINFO { public bool fIcon; public int xHotspot; public int yHotspot; public IntPtr hbmMask; public IntPtr hbmColor; }

    [DllImport("user32.dll")] public static extern bool GetIconInfo(IntPtr h, out ICONINFO ii);
    [DllImport("user32.dll", CharSet = CharSet.Unicode, SetLastError = true)] public static extern IntPtr LoadImage(IntPtr h, string name, uint type, int cx, int cy, uint fuLoad);
    [DllImport("user32.dll")] public static extern IntPtr LoadCursor(IntPtr h, IntPtr id);
    [DllImport("user32.dll")] public static extern IntPtr CopyIcon(IntPtr hIcon);
    [DllImport("user32.dll")] public static extern bool DestroyIcon(IntPtr hIcon);
    [DllImport("gdi32.dll")] public static extern bool DeleteObject(IntPtr o);
    [DllImport("user32.dll")] public static extern bool SetProcessDpiAwarenessContext(IntPtr value);
}
'@ | Out-Null
Add-Type -AssemblyName System.Windows.Forms,System.Drawing
[void][PrevApi]::SetProcessDpiAwarenessContext([IntPtr](-4))

# display order: recognizable shapes first; reg = registry scheme value name
# (missing for Crosshair/Person/Pin -> Windows ships standalone files instead)
$order = @(
    @{ n = 'Arrow.cur';        reg = 'Arrow';      fb = 'aero_arrow.cur' },
    @{ n = 'IBeam.cur';        reg = 'IBeam';      fb = 'libeam.cur' }  # Win11 白色工字原生款,
    @{ n = 'Hand.cur';         reg = 'Hand';       fb = 'aero_link.cur' },
    @{ n = 'Wait.ani';         reg = 'Wait';       fb = 'aero_busy.ani' },
    @{ n = 'AppStarting.ani';  reg = 'AppStarting'; fb = 'aero_appstarting.ani' },
    @{ n = 'Crosshair.cur';    reg = $null;        fb = 'cross_i.cur' },
    @{ n = 'No.cur';           reg = 'No';         fb = 'aero_unavail.cur' },
    @{ n = 'NWPen.cur';        reg = 'NWPen';      fb = 'aero_pen.cur' },
    @{ n = 'Help.cur';         reg = 'Help';       fb = 'aero_helpsel.cur' },
    @{ n = 'Person.cur';       reg = $null;        fb = 'aero_person.cur' },
    @{ n = 'Pin.cur';          reg = $null;        fb = 'aero_pin.cur' },
    @{ n = 'UpArrow.cur';      reg = 'UpArrow';    fb = 'aero_up.cur' },
    @{ n = 'SizeNS.cur';       reg = 'SizeNS';     fb = 'aero_ns.cur' },
    @{ n = 'SizeWE.cur';       reg = 'SizeWE';     fb = 'aero_ew.cur' },
    @{ n = 'SizeNWSE.cur';     reg = 'SizeNWSE';   fb = 'aero_nwse.cur' },
    @{ n = 'SizeNESW.cur';     reg = 'SizeNESW';   fb = 'aero_nesw.cur' },
    @{ n = 'SizeAll.cur';      reg = 'SizeAll';    fb = 'aero_move.cur' }
)
$cell = 144; $icon = 128; $cols = 6
# 直接从文件按显示尺寸加载（LoadImage 系统缩放最干净）；绝不用 Cursor.DrawStretched，
# 它对 alpha 位图做抖动，放大后会出现斜线阴影/网点伪影
$winCursors = Join-Path $env:WINDIR 'Cursors'

function Draw-Strip($paths, $outPath, $interp) {
    $rows = [Math]::Ceiling($paths.Count / $cols)
    $bmp = New-Object System.Drawing.Bitmap ($cols * $cell), ($rows * $cell)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.Clear([System.Drawing.Color]::Transparent)
    $g.InterpolationMode = $interp
    $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::Half
    for ($i = 0; $i -lt $paths.Count; $i++) {
        if (-not $paths[$i]) { continue }
        $x = ($i % $cols) * $cell + [int](($cell - $icon) / 2)
        $y = [Math]::Floor($i / $cols) * $cell + [int](($cell - $icon) / 2)
        $h = [PrevApi]::LoadImage([IntPtr]::Zero, $paths[$i], 2, $icon, $icon, 0x10)
        if ($h -eq [IntPtr]::Zero) { continue }
        $copy = [PrevApi]::CopyIcon($h)
        [void][PrevApi]::DestroyIcon($h)
        if ($copy -eq [IntPtr]::Zero) { continue }
        $cursor = New-Object System.Windows.Forms.Cursor($copy)
        $x = ($i % $cols) * $cell + [int](($cell - $icon) / 2)
        $y = [Math]::Floor($i / $cols) * $cell + [int](($cell - $icon) / 2)
        # 1:1 绘制（已按目标尺寸加载），不做任何缩放
        $cursor.Draw($g, (New-Object System.Drawing.Rectangle ($x), ($y), ($icon), ($icon)))
        $cursor.Dispose()
    }
    $bmp.Save($outPath, [System.Drawing.Imaging.ImageFormat]::Png)
    Write-Output ("wrote {0} ({1}x{2})" -f $outPath, $bmp.Width, $bmp.Height)
    $g.Dispose(); $bmp.Dispose()
}

function Get-SchemeFile($entry) {
    if ($entry.reg) {
        try {
            $key = [Microsoft.Win32.Registry]::CurrentUser.OpenSubKey('Control Panel\Cursors')
            $p = $key.GetValue($entry.reg)
            $key.Close()
            if ($p -and (Test-Path $p)) { return $p }
        } catch { }
    }
    $p2 = Join-Path $winCursors $entry.fb
    if (Test-Path $p2) { return $p2 }
    return $null
}

# theme strips: native 32px art, single resample to display size
foreach ($slug in @('minimal', 'pixel')) {
    $interp = if ($slug -eq 'pixel') { [System.Drawing.Drawing2D.InterpolationMode]::NearestNeighbor }
              else { [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic }
    $paths = @()
    foreach ($e in $order) { $paths += (Join-Path (Join-Path $curDir $slug) $e.n) }
    Draw-Strip $paths (Join-Path $outDir ("theme-preview-{0}.png" -f $slug)) $interp
}

# system strip: registry scheme files (never the live slot - it may be replaced).
# EXCEPTION - IBeam: Windows has no black ibeam file (libeam.cur is white), the
# default is a built-in resource -> draw the classic serif I-beam instead: black
# for the light page (theme-preview-system.png), white for dark (…-dark.png).
$paths = @()
foreach ($e in $order) {
    if ($e.n -eq 'IBeam.cur') {
        $paths += 'DRAW:IBEAM'
        continue
    }
    $paths += (Get-SchemeFile $e)
}
Draw-Strip $paths (Join-Path $outDir 'theme-preview-system.png') ([System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic)
