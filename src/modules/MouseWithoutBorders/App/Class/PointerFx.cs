// Copyright (c) Microsoft Corporation
// The Microsoft Corporation licenses this file to you under the MIT license.
// See the LICENSE file in the project root for more information.

// <summary>
//     指针特效：晃动放大 + 指针主题。
//     - 晃动放大：后台线程 15ms 轮询 GetCursorPos，检测短时间内 X 方向的连续往返
//       （方向翻转 ≥3 次；每摆累计幅度 ≥100px 且平均速度 ≥0.7px/ms；整条链净位移
//       ≤位移总量的 40% 或 ≤80px——原地快速晃动才会命中，缓慢平移/来回拖滑块不算），
//       命中后把系统指针临时放大（SetSystemCursor），停下约 1.2 秒自动还原。
//       手机触控板快速左右滑动同样触发（注入的 SendInput 移动同样会体现在
//       GetCursorPos 里）。
//     - 指针主题：默认 / 猫咪 / 像素复古 / 青蛙 / 圆润。各主题的 .cur/.ani 随程序内嵌
//       （Assets\CursorThemes.resx -> 字节数组），首次使用时解包到设置目录，
//       再对 17 个 OCR 角色逐个 LoadCursorFromFile + SetSystemCursor。
//     - 退出/切默认时按注册表方案文件还原全套系统光标（SPI_SETCURSORS 在本机失效）；
//       进程异常退出后由下个会话启动时强制清理一次兜底。
//     - 尺寸按「光标所在显示器」的 DPI 折算；显示器拓扑/缩放变化（扩展屏插拔、串流
//       启动退出带来的虚拟屏增删）时重算并重应用。
//     - 设置存设置目录 pointer.txt（key=value），与 autostart.txt / ui-lang.txt
//       同一套路，不进 settings.json——避免为此改动 Settings.UI.Library 并重编依赖 DLL。
// </summary>

using System;
using System.Collections.Generic;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Globalization;
using System.IO;
using System.Reflection;
using System.Resources;
using System.Runtime.InteropServices;
using System.Threading;
using System.Windows.Forms;

namespace MouseWithoutBorders.Class;

internal static class PointerFx
{
    private const string FileName = "pointer.txt";
    private const string ThemeFolder = "cursors";
    private const int AssetVersion = 12;     // v10：cat 按 alpha 生成 AND 掩码修黑底；v11：母版统一方形槽位，修 SizeNS/IBeam 等竖图合成被裁下半截；v12：cat IBeam 收窄减厚（橘节虎斑），刷新已释放光标缓存

    // ---------- 主题 ----------

    internal const int ThemeSystem = 0;
    internal const int ThemeChibi = 1;
    internal const int ThemePixel = 2;
    internal const int ThemeFrog = 3;
    internal const int ThemeRound = 4;
    internal const int ThemeCat = 5;
    internal const int ThemeCount = 6;

    private static int theme = ThemeSystem;
    private static int scalePercent = 100;
    private static bool shakeEnlarge = true;

    // 尺寸基准 = 无障碍「指针大小」× 光标所在显示器的 DPI 缩放。进程是 per-monitor
    // DPI 感知的（Program 里 SetProcessDpiAwareness(2)，清单也是 PerMonitorV2），
    // 坐标都是物理像素；但 SetSystemCursor 用的是固定边长位图，系统不会为每块屏重算，
    // 所以每次应用/还原都按「光标当前所在那块屏」的 DPI 折算，滑条 100% 才等于
    // 「跟系统指针一样大」。显示器拓扑变化时由 DisplaySettingsChanged 重算并重应用。
    private static float dpiScale = 1f;
    private static int cursorBasePx = 32; // Win11 无障碍指针大小基准（96 DPI 下的边长）

    internal static int Theme => theme;
    internal static int ScalePercent => scalePercent;
    internal static bool ShakeEnlarge => shakeEnlarge;

    /// <summary>主题 -> 资源子目录名。</summary>
    private static string ThemeSlug(int value) => value switch
    {
        ThemePixel => "pixel",
        ThemeFrog => "frog",
        ThemeRound => "round",
        ThemeCat => "cat",
        _ => "chibi",
    };

    /// <summary>OCR id 与主题文件名的一一对应（Busy 没有独立 OCR id，不参与替换）。</summary>
    private static readonly (int Id, string File)[] Roles =
    {
        (RoleId.Arrow, "Arrow.cur"),
        (RoleId.Help, "Help.cur"),
        (RoleId.AppStarting, "AppStarting.ani"),
        (RoleId.Wait, "Wait.ani"),
        (RoleId.Crosshair, "Crosshair.cur"),
        (RoleId.IBeam, "IBeam.cur"),
        (RoleId.NWPen, "NWPen.cur"),
        (RoleId.No, "No.cur"),
        (RoleId.SizeNS, "SizeNS.cur"),
        (RoleId.SizeWE, "SizeWE.cur"),
        (RoleId.SizeNWSE, "SizeNWSE.cur"),
        (RoleId.SizeNESW, "SizeNESW.cur"),
        (RoleId.SizeAll, "SizeAll.cur"),
        (RoleId.UpArrow, "UpArrow.cur"),
        (RoleId.Hand, "Hand.cur"),
        (RoleId.Pin, "Pin.cur"),
        (RoleId.Person, "Person.cur"),
    };

    // ---------- 光标替换状态 ----------

    private static readonly object gate = new();
    private static bool systemCursorsReset;                 // 本会话是否已动过系统光标
    private static volatile int zoomState;                  // 0 = 常规，1 = 晃动放大中

    private const int ShakeScaleBoost = 220;                // 晃动时相对原尺寸的放大百分比
    private const int MaxZoomPx = 448;

    // ---------- 生命周期 ----------

    internal static void Initialize()
    {
        Load();
        RefreshDpiAndBase();

        // 兜底：无论从哪条路径退出（托盘退出已被 frmScreen.FormClosing -> Cleanup 覆盖），
        // 都在进程结束时把系统光标还回去，避免留下自定义指针。
        AppDomain.CurrentDomain.ProcessExit += (_, _) =>
        {
            try
            {
                RestoreOriginals();
            }
            catch
            {
            }
        };

        // 显示器拓扑/缩放变了（扩展屏插拔、串流启动/退出时的虚拟屏增删、分辨率切换）
        // 都要重算尺寸并重应用——以前只在启动时读一次，虚拟屏热插拔后指针尺寸就一直错着。
        try
        {
            Microsoft.Win32.SystemEvents.DisplaySettingsChanged += OnDisplaySettingsChanged;
        }
        catch (Exception e)
        {
            Core.Logger.Log("PointerFx: subscribe DisplaySettingsChanged failed: " + e.Message);
        }

        // 兜底：若上一会话异常退出（被杀/崩溃）留下了主题或放大的指针，先按注册表
        // 方案文件强制清一次。SPI_SETCURSORS 在本机失效（返回 False/错误 998），
        // 不能再指望它。
        try
        {
            RestoreSchemeCursors(force: true);
        }
        catch (Exception e)
        {
            Core.Logger.Log("PointerFx: init restore failed: " + e.Message);
        }

        Core.Logger.Log($"PointerFx init: theme={theme} scale={scalePercent}% base={cursorBasePx}px dpi={dpiScale:0.##} shake={shakeEnlarge}");

        if (theme != ThemeSystem)
        {
            ApplyTheme(theme);
        }

        if (shakeEnlarge)
        {
            StartShakeWatcher();
        }
    }

    private static void OnDisplaySettingsChanged(object sender, EventArgs e)
    {
        try
        {
            RefreshDpiAndBase();
            Core.Logger.Log($"PointerFx: display changed, base={cursorBasePx}px dpi={dpiScale:0.##}");
            if (theme != ThemeSystem || systemCursorsReset)
            {
                ReapplyBase();
            }
        }
        catch (Exception ex)
        {
            Core.Logger.Log("PointerFx: display change reapply failed: " + ex.Message);
        }
    }

    internal static void Shutdown()
    {
        Core.Logger.Log($"PointerFx shutdown: applied={systemCursorsReset}");
        try
        {
            Microsoft.Win32.SystemEvents.DisplaySettingsChanged -= OnDisplaySettingsChanged;
        }
        catch
        {
        }

        StopShakeWatcher();
        RestoreOriginals();
        Core.Logger.Log($"PointerFx shutdown done: applied={systemCursorsReset}");
    }

    // ---------- 对设置界面的写入口 ----------

    internal static void SetTheme(int value)
    {
        value = Math.Max(ThemeSystem, Math.Min(ThemeCount - 1, value));
        Core.Logger.Log($"PointerFx: SetTheme({value})");
        theme = value;
        Save();
        ReapplyBase();
    }

    internal static void SetShakeEnlarge(bool on)
    {
        shakeEnlarge = on;
        Save();
        if (on)
        {
            StartShakeWatcher();
        }
        else
        {
            StopShakeWatcher();
        }
    }

    // ---------- 旧 WinForms 设置窗的兼容垫片 ----------
    // ModernSettingsForm 已标记为「保留以备回滚」，界面本身不可达；
    // 这里只保证它能编译，并把旧的「美化开关」映射到主题，避免出现悬空 API。
    internal const int StyleCount = 1;

    internal static bool Beautify => theme != ThemeSystem;

    internal static string ColorHex => string.Empty;

    internal static bool Outline => true;

    internal static int Style => ThemeSystem;

    internal static void SetBeautify(bool on) => SetTheme(on ? ThemeChibi : ThemeSystem);

    internal static void SetScalePercent(int value)
    {
        value = Math.Max(100, Math.Min(300, value));
        if (value == scalePercent)
        {
            return;
        }

        scalePercent = value;
        Save();
        ReapplyBase();
    }

    internal static void SetColorHex(string hex)
    {
    }

    internal static void SetOutline(bool on)
    {
    }

    internal static void SetStyle(int index)
    {
    }

    private static void ReapplyBase()
    {
        lock (gate)
        {
            zoomState = 0;
            if (theme != ThemeSystem)
            {
                ApplyTheme(theme);
            }
            else if (systemCursorsReset)
            {
                Core.Logger.Log("PointerFx: restore originals (theme = system)");
                RestoreOriginals();
            }
        }
    }

    // ---------- 主题解包与应用 ----------

    private static void ApplyTheme(int value)
    {
        string dir = EnsureThemeDir(value);
        if (dir == null)
        {
            Core.Logger.Log($"PointerFx: theme {value} assets unavailable, keep current cursors");
            return;
        }

        int applied = 0;
        bool hardEdge = value == ThemePixel;
        int basePx = BaseArrowPx;   // 只量一次：每角色都去问一遍 DPI 没必要
        foreach ((int id, string file) in Roles)
        {
            string path = Path.Combine(dir, file);
            if (!File.Exists(path))
            {
                continue;
            }

            // 母版按目标尺寸重新光栅化后再加载，避免系统拉伸母版造成发虚；
            // 合成失败时退回直接加载母版（旧行为）。
            string loadPath = CursorSynth.TrySynthesize(path, basePx, hardEdge, SynthDir(value)) ?? path;

            // .cur/.ani 都直接按目标尺寸加载（系统缩放器热点等比、画质干净）；
            // 不能用 Cursor.DrawStretched 重绘——它对 alpha 位图做抖动，放大后
            // 出现斜线阴影/网点伪影（用户实测打回过一次）
            IntPtr handle = LoadImage(IntPtr.Zero, loadPath, IMAGE_CURSOR, basePx, basePx, LR_LOADFROMFILE);
            if (handle == IntPtr.Zero)
            {
                Core.Logger.Log($"PointerFx: LoadCursorFromFile failed: {file}");
                continue;
            }

            if (ReplaceCursor(id, handle))
            {
                applied++;
            }
        }

        // 重应用失败不会把旧主题变回去：只要以前替换过，就保留还原闸门；
        // 只有 RestoreSchemeCursors 真正完成全量还原后才清除它。
        if (applied > 0)
        {
            systemCursorsReset = true;
        }

        Core.Logger.Log($"PointerFx: theme {value} applied, {applied}/{Roles.Length} roles, scale={scalePercent}%");
    }

    /// <summary>按目标尺寸合成出的单尺寸光标缓存目录。</summary>
    private static string SynthDir(int value) =>
        Path.Combine(I18n.GetDirectory(), ThemeFolder, ThemeSlug(value) + "-rt");

    /// <summary>把内嵌的 .cur/.ani 解到设置目录，返回目录；失败返回 null。</summary>
    private static string EnsureThemeDir(int value)
    {
        string slug = ThemeSlug(value);
        string dir = Path.Combine(I18n.GetDirectory(), ThemeFolder, slug);
        try
        {
            Directory.CreateDirectory(dir);
            string stamp = Path.Combine(dir, ".version");
            bool fresh = File.Exists(stamp) && File.ReadAllText(stamp).Trim() == AssetVersion.ToString(CultureInfo.InvariantCulture);

            string resName = FindCursorResourceName();
            if (resName == null)
            {
                Core.Logger.Log("PointerFx: CursorThemes resource not found");
                return null;
            }

            ResourceManager rm = new(resName, typeof(PointerFx).Assembly);   // ResourceManager 不实现 IDisposable
            foreach ((_, string file) in Roles)
            {
                string target = Path.Combine(dir, file);
                if (fresh && File.Exists(target))
                {
                    continue;
                }

                if (rm.GetObject(slug + "/" + file) is not byte[] bytes || bytes.Length == 0)
                {
                    Core.Logger.Log($"PointerFx: missing asset {slug}/{file}");
                    return null;
                }

                File.WriteAllBytes(target, bytes);
            }

            File.WriteAllText(stamp, AssetVersion.ToString(CultureInfo.InvariantCulture));
            return dir;
        }
        catch (Exception e)
        {
            Core.Logger.Log("PointerFx: materialize theme failed: " + e.Message);
            return null;
        }
    }

    /// <summary>两种构建方式（SDK / 本地 csc）资源名不同，按后缀查找。</summary>
    private static string FindCursorResourceName()
    {
        foreach (string name in typeof(PointerFx).Assembly.GetManifestResourceNames())
        {
            if (name.EndsWith("CursorThemes.resources", StringComparison.OrdinalIgnoreCase))
            {
                return name[..^".resources".Length];
            }
        }

        return null;
    }

    // ---------- DPI ----------

    /// <summary>重读尺寸基准：光标所在显示器的 DPI + 无障碍「指针大小」滑条。
    /// 以前只读一次 AppliedDPI（≈ 主屏、登录时的值），扩展屏/虚拟屏与主屏缩放不同时
    /// 另一块屏上的指针会明显偏大或偏小；虚拟屏热插拔后也不会更新。</summary>
    private static void RefreshDpiAndBase()
    {
        float scale = GetDpiScaleAtCursor();
        if (scale > 0)
        {
            dpiScale = scale;
        }

        // 指针大小基准读注册表（无障碍「指针大小」滑条），不再从光标槽量尺寸——
        // 槽位可能残留上一会话的主题/放大光标，量出来就是错的
        try
        {
            using Microsoft.Win32.RegistryKey key = Microsoft.Win32.Registry.CurrentUser.OpenSubKey(@"Control Panel\Cursors");
            if (key?.GetValue("CursorBaseSize") is int baseSize && baseSize is >= 16 and <= 256)
            {
                cursorBasePx = baseSize;
            }
        }
        catch
        {
        }
    }

    private static float GetDpiScaleAtCursor()
    {
        if (GetCursorPos(out POINT p))
        {
            float scale = GetDpiScaleAt(p.X, p.Y);
            if (scale > 0)
            {
                return scale;
            }
        }

        // 兜底：系统 DPI（≈ 主屏登录时缩放）
        try
        {
            using Microsoft.Win32.RegistryKey key = Microsoft.Win32.Registry.CurrentUser.OpenSubKey(@"Control Panel\Desktop\WindowMetrics");
            if (key?.GetValue("AppliedDPI") is int dpi && dpi > 0)
            {
                return dpi / 96f;
            }
        }
        catch
        {
        }

        return 1f;
    }

    /// <summary>某点所在显示器的缩放比；取不到返回 0，由调用方兜底。</summary>
    private static float GetDpiScaleAt(int x, int y)
    {
        try
        {
            POINT pt = new() { X = x, Y = y };
            IntPtr monitor = MonitorFromPoint(pt, MONITOR_DEFAULTTONEAREST);
            if (monitor != IntPtr.Zero
                && NativeMethods.GetDpiForMonitor(monitor, 0, out uint dpiX, out _) == 0
                && dpiX > 0)
            {
                return dpiX / 96f;
            }
        }
        catch
        {
        }

        return 0f;
    }

    /// <summary>某点所在显示器上「当前主题 + 当前缩放」的指针物理边长。
    /// 自绘指针（MWB 的假光标）按它定尺寸，才不会被高 DPI/扩展屏拉成一半大。</summary>
    internal static int CursorPxAt(int x, int y)
    {
        float scale = GetDpiScaleAt(x, y);
        if (scale <= 0)
        {
            scale = dpiScale;
        }

        int px = (int)Math.Round(cursorBasePx * scale);
        if (theme != ThemeSystem)
        {
            px = px * scalePercent / 100;
        }

        return Math.Max(16, Math.Min(MaxZoomPx, px));
    }

    /// <summary>当前 scalePercent 下的基础光标物理边长（注册表基准 × 光标所在屏 DPI × 用户缩放）。
    /// scale=100 即与系统指针默认尺寸一致。</summary>
    private static int BaseArrowPx
    {
        get
        {
            float scale = GetDpiScaleAtCursor();
            if (scale <= 0)
            {
                scale = dpiScale;
            }

            return Math.Max(16, (int)(cursorBasePx * scale) * (theme == ThemeSystem ? 100 : scalePercent) / 100);
        }
    }

    /// <summary>注册表方案里某角色的光标文件路径；相对路径按 Windows 目录解析。</summary>
    private static string GetRegistryCursorPath(string valueName)
    {
        try
        {
            using Microsoft.Win32.RegistryKey key = Microsoft.Win32.Registry.CurrentUser.OpenSubKey(@"Control Panel\Cursors");
            string path = key?.GetValue(valueName) as string;
            if (string.IsNullOrWhiteSpace(path))
            {
                return null;
            }

            if (!Path.IsPathRooted(path))
            {
                path = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Windows), "Cursors", path);
            }

            return path;
        }
        catch
        {
            return null;
        }
    }

    /// <summary>按百分比从原始文件加载箭头：放大与还原共用。
    /// 默认主题用注册表方案的 Arrow 文件，绝不从光标槽取现成句柄——
    /// 槽位可能残留上一轮放大结果，链式放大只会越滚越大。
    /// percent=100 时恢复主题/系统的基础箭头，不重载其他角色（尤其 .ani）。</summary>
    private static bool ApplyArrow(int percent)
    {
        string path = theme == ThemeSystem
            ? GetRegistryCursorPath("Arrow") ?? Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.Windows), "Cursors", "aero_arrow.cur")
            : Path.Combine(EnsureThemeDir(theme) ?? string.Empty, "Arrow.cur");
        if (string.IsNullOrWhiteSpace(path) || !File.Exists(path))
        {
            return false;
        }

        int size = Math.Max(BaseArrowPx, Math.Min(MaxZoomPx, BaseArrowPx * percent / 100));

        // 自制主题同样按目标尺寸重新光栅化；默认主题保持直接加载系统方案文件。
        string loadPath = theme == ThemeSystem
            ? path
            : CursorSynth.TrySynthesize(path, size, theme == ThemePixel, SynthDir(theme)) ?? path;

        IntPtr handle = LoadScaledCursor(loadPath, size);
        if (handle == IntPtr.Zero)
        {
            return false;
        }

        bool replaced = ReplaceCursor(RoleId.Arrow, handle);
        if (replaced)
        {
            systemCursorsReset = true; // 默认主题下放大同样动过系统光标，放行退出时的还原闸门
        }

        return replaced;
    }

    /// <summary>按目标尺寸直接加载光标文件（LoadImage 系统缩放：热点等比、画质干净）。
    /// 绝不用 Cursor.DrawStretched 重绘——它对带 alpha 的位图做抖动，放大后满屏
    /// 斜线阴影/网点（实测对照：DrawStretched 脏、LoadImage 直接缩放干净）。</summary>
    private static IntPtr LoadScaledCursor(string path, int sizePx)
    {
        return LoadImage(IntPtr.Zero, path, IMAGE_CURSOR, sizePx, sizePx, LR_LOADFROMFILE);
    }

    /// <summary>系统是否左右手互换——决定 IBeam 兜底用 beam_l.cur 还是 beam_r.cur
    /// （系统自己也是这么选的：aero 方案没有 IBeam 值时按这个值挑一边）。</summary>
    private static bool LeftHandedMouse
    {
        get
        {
            try
            {
                using Microsoft.Win32.RegistryKey key = Microsoft.Win32.Registry.CurrentUser
                    .OpenSubKey(@"Control Panel\Mouse");
                object value = key?.GetValue("SwapMouseButtons");
                return value != null && value.ToString().Trim() == "1";
            }
            catch
            {
                return false;
            }
        }
    }

    /// <summary>从位图构造带 alpha 的光标（热点按目标像素给）。</summary>
    private static IntPtr BuildCursor(Bitmap bmp, float hotspotX, float hotspotY)
    {
        IntPtr hColor = IntPtr.Zero;
        IntPtr hMask = IntPtr.Zero;
        try
        {
            hColor = bmp.GetHbitmap(Color.FromArgb(0));
            int w = bmp.Width, h = bmp.Height;
            int rowBytes = ((w + 15) / 16) * 2;
            byte[] maskBits = new byte[rowBytes * h]; // 全 0 = AND 全透明遮罩，透明度交给 alpha 通道
            hMask = CreateBitmap(w, h, 1, 1, maskBits);

            ICONINFO info = new()
            {
                fIcon = false,
                xHotspot = (int)Math.Round(hotspotX),
                yHotspot = (int)Math.Round(hotspotY),
                hbmColor = hColor,
                hbmMask = hMask,
            };
            return CreateIconIndirect(ref info);
        }
        catch
        {
            return IntPtr.Zero;
        }
        finally
        {
            if (hColor != IntPtr.Zero)
            {
                _ = DeleteObject(hColor);
            }

            if (hMask != IntPtr.Zero)
            {
                _ = DeleteObject(hMask);
            }
        }
    }

    private static bool ReplaceCursor(int roleId, IntPtr hCursor)
    {
        if (hCursor == IntPtr.Zero)
        {
            return false;
        }

        // SetSystemCursor 接管光标句柄，不能再 DestroyCursor（失败路径也避免重复释放）。
        return SetSystemCursor(hCursor, roleId);
    }

    // 还原用角色表：注册表方案值名（缺省时用 Windows 自带光标文件兜底）。
    // SPI_SETCURSORS 在本机（Win11 24H2）实测返回 False / 错误 998，完全不生效，
    // 只能手动按注册表方案文件逐角色 LoadImage + SetSystemCursor。
    // IBeam：aero 方案的注册表里没有 IBeam 值，系统自己落到 Windows\Cursors\beam_r.cur
    // （右手）/ beam_l.cur（左手）。这两个是系统原生单色光标——1px 黑杆 + 两侧白边靠
    // XOR 掩码画出来，深色背景下照样看得见。兜底文件为空 = 在循环里按左右手补。
    private static readonly (int Role, string RegName, string FallbackFile)[] RestoreRoles =
    {
        (RoleId.Arrow, "Arrow", "aero_arrow.cur"),
        (RoleId.IBeam, "IBeam", null),
        (RoleId.Hand, "Hand", "aero_link.cur"),
        (RoleId.Wait, "Wait", "aero_busy.ani"),
        (RoleId.AppStarting, "AppStarting", "aero_appstarting.ani"),
        (RoleId.Crosshair, null, "cross_i.cur"),
        (RoleId.No, "No", "aero_unavail.cur"),
        (RoleId.NWPen, "NWPen", "aero_pen.cur"),
        (RoleId.Help, "Help", "aero_helpsel.cur"),
        (RoleId.Person, null, "aero_person.cur"),
        (RoleId.Pin, null, "aero_pin.cur"),
        (RoleId.UpArrow, "UpArrow", "aero_up.cur"),
        (RoleId.SizeNS, "SizeNS", "aero_ns.cur"),
        (RoleId.SizeWE, "SizeWE", "aero_ew.cur"),
        (RoleId.SizeNWSE, "SizeNWSE", "aero_nwse.cur"),
        (RoleId.SizeNESW, "SizeNESW", "aero_nesw.cur"),
        (RoleId.SizeAll, "SizeAll", "aero_move.cur"),
    };

    /// <summary>把系统光标按注册表方案还原。切桌面/被杀这类不走 Cleanup 的退出路径要显式调用。</summary>
    internal static void RestoreOriginals()
    {
        RestoreSchemeCursors(force: false);
    }

    private static void RestoreSchemeCursors(bool force)
    {
        lock (gate)
        {
            zoomState = 0;
            if (!force && !systemCursorsReset)
            {
                return;
            }

            // 不能用进程内 CopyIcon 的副本还原（DPI 虚拟化 32px，还回去缩成一半），
            // 也不能用 SPI_SETCURSORS（本机失效）——按注册表方案文件 + 当前基准尺寸
            // 重新加载，和系统启动时加载方案的效果一致
            int restorePx = Math.Max(16, (int)(cursorBasePx * GetDpiScaleAtCursor()));
            string winCursors = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.Windows), "Cursors");
            int restored = 0;
            foreach ((int role, string regName, string fallbackFile) in RestoreRoles)
            {
                string path = regName != null ? GetRegistryCursorPath(regName) : null;
                if (path == null)
                {
                    // IBeam 在 aero 方案里没有注册表值，系统默认用 beam_r / beam_l
                    string fallback = fallbackFile ?? (LeftHandedMouse ? "beam_l.cur" : "beam_r.cur");
                    path = Path.Combine(winCursors, fallback);
                }

                if (!File.Exists(path))
                {
                    continue;
                }

                IntPtr handle = LoadImage(IntPtr.Zero, path, IMAGE_CURSOR, restorePx, restorePx, LR_LOADFROMFILE);
                if (handle == IntPtr.Zero)
                {
                    continue;
                }

                if (SetSystemCursor(handle, role))
                {
                    restored++;
                }
            }

            Core.Logger.Log($"PointerFx: restored {restored}/{RestoreRoles.Length} roles from scheme files ({restorePx}px)");

            // 有角色加载失败时保留标记，下次切默认/退出仍会再尝试，避免永久跳过恢复。
            systemCursorsReset = restored < RestoreRoles.Length;
        }
    }

    // ---------- 晃动检测 ----------

    private static Thread shakeThread;
    private static volatile bool shakeWatcherRunning;
    private const int PollIntervalMs = 15;
    private const int WindowMs = 500;          // 两次翻转的最长间隔
    private const int MinFlips = 3;            // X 方向翻转次数阈值（3 次 = 两轮往返）
    private const int MinSwingPx = 100;        // 每次有效摆动的最小累计幅度（普通移动到不了）
    private const int MinSwingSpeedX10 = 7;    // 每次有效摆动的最小平均速度（0.7 px/ms，慢速平移过不了）
    private const int MaxNetRatioX10 = 4;      // 整条链的净位移占位移总量上限（40%：原地晃动应≈0）
    private const int MinChainNet = 80;        // 净位移绝对豁免（px），与占比任一满足即可
    private const int IdleRestoreMs = 1200;    // 停止晃动后多久还原

    private static void StartShakeWatcher()
    {
        lock (gate)
        {
            if (shakeWatcherRunning)
            {
                return;
            }

            shakeWatcherRunning = true;
            shakeThread = new Thread(ShakeLoop)
            {
                IsBackground = true,
                Name = "PointerFxShake",
            };
            shakeThread.Start();
        }
    }

    private static void StopShakeWatcher()
    {
        Thread t;
        lock (gate)
        {
            shakeWatcherRunning = false;
            t = shakeThread;
            shakeThread = null;
        }

        // 锁外等待线程退出：若在锁内 Join，晃动线程正等 gate 还原光标 → 互等死锁。
        // 必须等它真正退出——否则「关掉再马上打开」会让旧线程复活成第二个轮询线程；
        // 进程退出路径（Shutdown）里不等的话，线程可能刚越过 while 检查又把光标替换一次，
        // 随后被进程终止，ExitZoom 没机会跑，自定义指针就留在系统里了。
        t?.Join(1500);
    }

    private static void ShakeLoop()
    {
        POINT last = default;
        _ = GetCursorPos(out last);

        // 摆动统计
        int dir = 0;            // 上一段有效位移的方向：-1 / +1
        int swings = 0;         // 窗口内的翻转次数
        int swingAccum = 0;     // 当前方向的累计位移
        long swingStart = Environment.TickCount;   // 当前方向段的起点（算摆速用）
        long lastFlipTime = Environment.TickCount;
        long lastMoveTime = lastFlipTime; // 任意方向的有效移动；放大后据此判断是否真正停下
        long chainNet = 0;      // 合格链条内带符号位移和：真晃动原地往返，应≈0
        long chainTotal = 0;    // 合格链条内位移总量

        while (shakeWatcherRunning)
        {
            Thread.Sleep(PollIntervalMs);
            try
            {
                if (GetCursorPos(out POINT p))
                {
                    int dx = p.X - last.X;
                    int dy = p.Y - last.Y;
                    last = p;

                    long now = Environment.TickCount;

                    // 任意方向的实际移动都推迟闲置还原；摆动识别仍只看 X 位移。
                    if (Math.Abs(dx) >= 3 || Math.Abs(dy) >= 3)
                    {
                        lastMoveTime = now;
                    }

                    if (Math.Abs(dx) >= 3)
                    {
                        int d = Math.Sign(dx);
                        chainNet += dx;
                        chainTotal += Math.Abs(dx);

                        if (dir != 0 && d != dir)
                        {
                            long dur = now - swingStart;

                            // 每次翻转都要刷新 lastFlipTime：若只在「合格」时刷新，
                            // 第一次翻转（距启动必然超过窗口期）判不合格后，
                            // lastFlipTime 永远陈旧，后续翻转也永远判不合格——死锁在 0。
                            bool qualifies = now - lastFlipTime <= WindowMs
                                && swingAccum >= MinSwingPx
                                && dur > 0
                                && swingAccum * 10L >= (long)MinSwingSpeedX10 * dur;
                            if (qualifies)
                            {
                                swings++;
                            }
                            else
                            {
                                swings = 0; // 距上次翻转太久、这摆太小/太慢：链条断，重新计
                            }

                            if (swings == 1)
                            {
                                // 合格链条的起点：净位移/总量从这里重新累计。
                                chainNet = 0;
                                chainTotal = 0;
                            }

                            lastFlipTime = now;
                            swingAccum = 0;
                            swingStart = now;
                        }
                        else if (dir == 0)
                        {
                            swingStart = now;
                        }

                        dir = d;
                        swingAccum += Math.Abs(dx);

                        // 直接读共享 zoomState，不维护本地 zoomed：UI 线程的
                        // ReapplyBase 会把 zoomState 清 0 并应用基础尺寸（改设置时
                        // 正在放大），本地副本会与全局失步——放大凭空丢失且不再恢复。
                        if (zoomState == 0 && swings >= MinFlips)
                        {
                            // 原地晃动的净位移应接近 0；水平长距离平移（来回拖滚动条、
                            // 划重点）即使够快够远、翻转也够多，净位移占比很大 → 不触发。
                            long net = Math.Abs(chainNet);
                            if (net * 10 <= chainTotal * MaxNetRatioX10 || net <= MinChainNet)
                            {
                                EnterZoom();
                            }
                            else
                            {
                                swings = 0;
                                chainNet = 0;
                                chainTotal = 0;
                            }
                        }
                    }

                    if (zoomState == 1 && now - lastMoveTime > IdleRestoreMs)
                    {
                        swings = 0;
                        swingAccum = 0;
                        ExitZoom();
                    }
                }
            }
            catch (Exception e)
            {
                Core.Logger.Log("PointerFx shake loop: " + e.Message);
                Thread.Sleep(1000);
            }
        }

        if (zoomState == 1)
        {
            ExitZoom();
        }
    }

    private static void EnterZoom()
    {
        lock (gate)
        {
            if (zoomState == 1)
            {
                return;
            }

            zoomState = 1;
            Core.Logger.Log($"PointerFx: shake detected -> zoom {ShakeScaleBoost}%");
            ApplyArrow(ShakeScaleBoost);
        }
    }

    private static void ExitZoom()
    {
        lock (gate)
        {
            if (zoomState == 0)
            {
                return;
            }

            zoomState = 0;

            // 只换箭头即可还原晃动放大；其余 16 个角色没有被放大，
            // 全量重载会反复重建等待/后台动画，还可能打断当前动画帧。
            ApplyArrow(100);

            // 保留 systemCursorsReset：退出/切默认时仍做一次全量校验，
            // 也能兜住本次箭头加载失败或此前某个角色还原失败的情况。
        }
    }

    // ---------- 持久化（pointer.txt，key=value） ----------

    private static void Load()
    {
        try
        {
            string path = Path.Combine(I18n.GetDirectory(), FileName);
            if (!File.Exists(path))
            {
                return;
            }

            bool migrated = false;
            foreach (string line in File.ReadAllLines(path))
            {
                int eq = line.IndexOf('=');
                if (eq <= 0)
                {
                    continue;
                }

                string key = line[..eq].Trim();
                string val = line[(eq + 1)..].Trim();
                switch (key)
                {
                    case "theme":
                        if (int.TryParse(val, out int th))
                        {
                            theme = Math.Max(ThemeSystem, Math.Min(ThemeCount - 1, th));
                        }

                        break;
                    case "beautify":
                        // 旧版只有「美化开/关」一个开关：曾经开过的用户迁移到主题 1
                        if (val == "1")
                        {
                            theme = ThemeChibi;
                        }

                        migrated = true;
                        break;
                    case "shake":
                        shakeEnlarge = val == "1";
                        break;
                    case "scale":
                        if (int.TryParse(val, out int sc))
                        {
                            scalePercent = Math.Max(100, Math.Min(300, sc));
                        }

                        break;
                }
            }

            if (migrated)
            {
                // 迁移后立刻按新格式落盘，下次启动不必再走旧键
                Save();
            }
        }
        catch (Exception e)
        {
            Core.Logger.Log("PointerFx load: " + e.Message);
        }
    }

    private static void Save()
    {
        try
        {
            string[] lines =
            {
                $"theme={theme}",
                $"scale={scalePercent}",
                $"shake={(shakeEnlarge ? 1 : 0)}",
            };
            File.WriteAllLines(Path.Combine(I18n.GetDirectory(), FileName), lines);
        }
        catch (Exception e)
        {
            Core.Logger.Log("PointerFx save: " + e.Message);
        }
    }

    // ---------- Win32 ----------

    private const int SPI_SETCURSORS = 0x002F;

    private static class RoleId
    {
        internal const int Arrow = 32512;       // OCR_NORMAL
        internal const int IBeam = 32513;       // OCR_IBEAM
        internal const int Wait = 32514;        // OCR_WAIT
        internal const int Crosshair = 32515;   // OCR_CROSS
        internal const int UpArrow = 32516;     // OCR_UP
        internal const int NWPen = 32631;       // OCR_NWPEN
        internal const int SizeNWSE = 32642;    // OCR_SIZENWSE
        internal const int SizeNESW = 32643;    // OCR_SIZENESW
        internal const int SizeWE = 32644;      // OCR_SIZEWE
        internal const int SizeNS = 32645;      // OCR_SIZENS
        internal const int SizeAll = 32646;     // OCR_SIZEALL
        internal const int No = 32648;          // OCR_NO
        internal const int Hand = 32649;        // OCR_HAND
        internal const int AppStarting = 32650; // OCR_APPSTARTING
        internal const int Help = 32651;        // OCR_HELP
        internal const int Pin = 32671;         // OCR_PIN
        internal const int Person = 32672;      // OCR_PERSON
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct POINT
    {
        public int X;
        public int Y;
    }

    [DllImport("user32.dll")]
    private static extern bool GetCursorPos(out POINT p);

    private const uint MONITOR_DEFAULTTONEAREST = 2;

    [DllImport("user32.dll")]
    private static extern IntPtr MonitorFromPoint(POINT pt, uint dwFlags);



    [DllImport("user32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    private static extern IntPtr LoadCursorFromFile(string path);

    [DllImport("user32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    private static extern IntPtr LoadImage(IntPtr hinst, string name, uint type, int cx, int cy, uint fuLoad);

    [DllImport("user32.dll")]
    private static extern bool DestroyCursor(IntPtr hCursor);

    private const uint IMAGE_CURSOR = 2;
    private const uint LR_LOADFROMFILE = 0x0010;

    [DllImport("user32.dll")]
    private static extern bool SetSystemCursor(IntPtr hCursor, int id);

    [DllImport("user32.dll")]
    private static extern bool SystemParametersInfo(uint uiAction, uint uiParam, IntPtr pvParam, uint fWinIni);



    [DllImport("gdi32.dll")]
    private static extern IntPtr CreateBitmap(int nWidth, int nHeight, uint nPlanes, uint nBitsPerPixel, byte[] lpBits);

    [DllImport("user32.dll")]
    private static extern IntPtr CreateIconIndirect(ref ICONINFO info);

    [StructLayout(LayoutKind.Sequential)]
    private struct ICONINFO
    {
        public bool fIcon;
        public int xHotspot;
        public int yHotspot;
        public IntPtr hbmMask;
        public IntPtr hbmColor;
    }

    [DllImport("gdi32.dll")]
    private static extern bool DeleteObject(IntPtr hObject);
}
