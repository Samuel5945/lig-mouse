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
    @{ n = 'IBeam.cur';        reg = 'IBeam';      fb = 'beam_r.cur' }  # aero 方案无 IBeam 值，系统落到 beam_r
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

# 单个图标预览（主题卡里的小缩略图）：96px 画布居中画一枚 80px 光标，透明底
function Draw-Thumb($path, $outPath, $interp) {
    $canvas = 96; $drawPx = 80
    $bmp = New-Object System.Drawing.Bitmap ($canvas), ($canvas)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.Clear([System.Drawing.Color]::Transparent)
    $g.InterpolationMode = $interp
    $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::Half
    $h = [PrevApi]::LoadImage([IntPtr]::Zero, $path, 2, $drawPx, $drawPx, 0x10)
    if ($h -ne [IntPtr]::Zero) {
        $copy = [PrevApi]::CopyIcon($h)
        [void][PrevApi]::DestroyIcon($h)
        if ($copy -ne [IntPtr]::Zero) {
            $cursor = New-Object System.Windows.Forms.Cursor($copy)
            $off = [int](($canvas - $drawPx) / 2)
            $cursor.Draw($g, (New-Object System.Drawing.Rectangle ($off), ($off), ($drawPx), ($drawPx)))
            $cursor.Dispose()
        }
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

# theme strips: native art, single resample to display size
# cat 不在本循环里：见文件末尾对 gen-previews-cat.py 的调用
foreach ($slug in @('chibi', 'pixel')) {
    $interp = if ($slug -eq 'pixel') { [System.Drawing.Drawing2D.InterpolationMode]::NearestNeighbor }
              else { [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic }
    $paths = @()
    foreach ($e in $order) { $paths += (Join-Path (Join-Path $curDir $slug) $e.n) }
    Draw-Strip $paths (Join-Path $outDir ("theme-preview-{0}.png" -f $slug)) $interp
}

# 主题卡缩略图：每套只画一枚代表光标（缩略、统一 96px 画布）
# 橘猫主题用「文字选择」以外的全身橘猫（Hand），其余主题用箭头，方便一眼分辨风格
$thumbs = @(
    @{ slug = 'chibi'; file = 'Arrow.cur' },
    @{ slug = 'pixel'; file = 'Arrow.cur' },
    @{ slug = 'frog';  file = 'Arrow.cur' },
    @{ slug = 'round'; file = 'Arrow.cur' }
)
foreach ($t in $thumbs) {
    $interp = if ($t.slug -eq 'pixel') { [System.Drawing.Drawing2D.InterpolationMode]::NearestNeighbor }
              else { [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic }
    Draw-Thumb (Join-Path (Join-Path $curDir $t.slug) $t.file) (Join-Path $outDir ("theme-thumb-{0}.png" -f $t.slug)) $interp
}
Draw-Thumb (Get-SchemeFile $order[0]) (Join-Path $outDir 'theme-thumb-system.png') ([System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic)

# system strip: registry scheme files (never the live slot - it may be replaced).
# IBeam 不是例外：aero 方案没有 IBeam 值，系统自己落到 Windows\Cursors\beam_r.cur
# （1bpp 原生工字，1px 黑杆 + 白边），和 cross_i.cur 一样能直接画进透明条。
$paths = @()
foreach ($e in $order) {
    $paths += (Get-SchemeFile $e)
}
Draw-Strip $paths (Join-Path $outDir 'theme-preview-system.png') ([System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic)

# cat 主题交由 Python 合成：Cursor.Draw 在本机只栅格化约 64px 且偏格左上，
# 会让 Size/No 等细长角色在预览里显小偏位（实机由系统按真实 DPI 渲染，是正常的）。
# gen-previews-cat.py 直接解 .cur/.ani 的 256 最大帧，按内容长边视觉归一居中。
$py = Get-Command python -ErrorAction SilentlyContinue
if (-not $py) { $py = Get-Command py -ErrorAction SilentlyContinue }
if ($py) {
    & $py.Source (Join-Path $PSScriptRoot 'gen-previews-cat.py')
    if ($LASTEXITCODE -ne 0) {
        Write-Warning "gen-previews-cat.py 失败（退出码 $LASTEXITCODE），cat 预览未更新；需要 Pillow：python -m pip install pillow"
    }
} else {
    Write-Warning "未找到 python，跳过 cat 预览（需 python + Pillow 才能生成 theme-preview-cat.png / theme-thumb-cat.png）"
}
