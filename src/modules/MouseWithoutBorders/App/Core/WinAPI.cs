// Copyright (c) Microsoft Corporation
// The Microsoft Corporation licenses this file to you under the MIT license.
// See the LICENSE file in the project root for more information.

using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Globalization;
using System.Linq;
using System.Runtime.InteropServices;
using System.Threading;
using System.Windows.Forms;

using MouseWithoutBorders.Class;

// <summary>
//     Screen/Desktop helper functions.
// </summary>
// <history>
//     2008 created by Truong Do (ductdo).
//     2009-... modified by Truong Do (TruongDo).
//     2023- Included in PowerToys.
// </history>
namespace MouseWithoutBorders.Core;

// Desktops, and GetScreenConfig routines
internal static class WinAPI
{
    private static MyRectangle newDesktopBounds;
    private static MyRectangle newPrimaryScreenBounds;
    private static string activeDesktop;

    private static string ActiveDesktop => WinAPI.activeDesktop;

    internal static void SystemEvents_DisplaySettingsChanged(object sender, EventArgs e)
    {
        GetScreenConfig();
    }

    internal static readonly List<Point> SensitivePoints = new();

    /// <summary>各显示器的物理矩形（虚拟桌面坐标）。边缘判定要用它区分
    /// 「真的贴到某块屏的边」和「落在包围盒边缘的空白处」——扩展屏摆成 L 形/
    /// 错位时两者完全不同，后者永远碰不到。</summary>
    internal static readonly List<Rectangle> MonitorRects = new();

    private const uint MONITORINFOF_PRIMARY = 0x1;

    private static bool MonitorEnumProc(IntPtr hMonitor, IntPtr hdcMonitor, ref NativeMethods.RECT lprcMonitor, IntPtr dwData)
    {
        // lprcMonitor is wrong!!! => using GetMonitorInfo(...)
        // Log(String.Format( CultureInfo.CurrentCulture,"MONITOR: l{0}, t{1}, r{2}, b{3}", lprcMonitor.Left, lprcMonitor.Top, lprcMonitor.Right, lprcMonitor.Bottom));
        NativeMethods.MonitorInfoEx mi = default;
        mi.cbSize = Marshal.SizeOf(mi);
        _ = NativeMethods.GetMonitorInfo(hMonitor, ref mi);

        try
        {
            // For logging only
            _ = NativeMethods.GetDpiForMonitor(hMonitor, 0, out uint dpiX, out uint dpiY);
            Logger.Log(string.Format(CultureInfo.CurrentCulture, "MONITOR: ({0}, {1}, {2}, {3}). DPI: ({4}, {5})", mi.rcMonitor.Left, mi.rcMonitor.Top, mi.rcMonitor.Right, mi.rcMonitor.Bottom, dpiX, dpiY));
        }
        catch (DllNotFoundException)
        {
            Logger.Log("GetDpiForMonitor is unsupported in Windows 7 and lower.");
        }
        catch (EntryPointNotFoundException)
        {
            Logger.Log("GetDpiForMonitor is unsupported in Windows 7 and lower.");
        }
        catch (Exception e)
        {
            Logger.Log(e);
        }

        // 主屏判定必须看 MONITORINFOF_PRIMARY，不能靠「原点在 (0,0)」：
        // 镜像/复制模式或某些串流用的 IDD 虚拟屏会和物理屏同原点，两块都进主屏分支，
        // 后一块会把 screenWidth / primaryScreenBounds 覆盖掉，全局坐标映射直接错位。
        if ((mi.dwFlags & MONITORINFOF_PRIMARY) != 0)
        {
            // Primary screen
            _ = Interlocked.Exchange(ref Common.screenWidth, mi.rcMonitor.Right - mi.rcMonitor.Left);
            _ = Interlocked.Exchange(ref Common.screenHeight, mi.rcMonitor.Bottom - mi.rcMonitor.Top);

            newPrimaryScreenBounds.Left = mi.rcMonitor.Left;
            newPrimaryScreenBounds.Top = mi.rcMonitor.Top;
            newPrimaryScreenBounds.Right = mi.rcMonitor.Right;
            newPrimaryScreenBounds.Bottom = mi.rcMonitor.Bottom;
        }
        else
        {
            if (mi.rcMonitor.Left < newDesktopBounds.Left)
            {
                newDesktopBounds.Left = mi.rcMonitor.Left;
            }

            if (mi.rcMonitor.Top < newDesktopBounds.Top)
            {
                newDesktopBounds.Top = mi.rcMonitor.Top;
            }

            if (mi.rcMonitor.Right > newDesktopBounds.Right)
            {
                newDesktopBounds.Right = mi.rcMonitor.Right;
            }

            if (mi.rcMonitor.Bottom > newDesktopBounds.Bottom)
            {
                newDesktopBounds.Bottom = mi.rcMonitor.Bottom;
            }
        }

        lock (MonitorRects)
        {
            if (mi.rcMonitor.Right > mi.rcMonitor.Left && mi.rcMonitor.Bottom > mi.rcMonitor.Top)
            {
                MonitorRects.Add(Rectangle.FromLTRB(mi.rcMonitor.Left, mi.rcMonitor.Top, mi.rcMonitor.Right, mi.rcMonitor.Bottom));
            }
        }

        return true;
    }

    internal static void GetScreenConfig()
    {
        try
        {
            Logger.LogDebug("==================== GetScreenConfig started");
            newDesktopBounds = new MyRectangle();
            newPrimaryScreenBounds = new MyRectangle();
            newDesktopBounds.Left = newPrimaryScreenBounds.Left = Screen.PrimaryScreen.Bounds.Left;
            newDesktopBounds.Top = newPrimaryScreenBounds.Top = Screen.PrimaryScreen.Bounds.Top;
            newDesktopBounds.Right = newPrimaryScreenBounds.Right = Screen.PrimaryScreen.Bounds.Right;
            newDesktopBounds.Bottom = newPrimaryScreenBounds.Bottom = Screen.PrimaryScreen.Bounds.Bottom;

            // 先用 Screen.PrimaryScreen 垫一个非零基准：万一枚举里没拿到主屏标记
            // （安全桌面/枚举失败），screenWidth 为 0 会让 Event 里的归一化直接除零。
            _ = Interlocked.Exchange(ref Common.screenWidth, newPrimaryScreenBounds.Right - newPrimaryScreenBounds.Left);
            _ = Interlocked.Exchange(ref Common.screenHeight, newPrimaryScreenBounds.Bottom - newPrimaryScreenBounds.Top);

            Logger.Log(string.Format(
                CultureInfo.CurrentCulture,
                "logon = {0} PrimaryScreenBounds = {1},{2},{3},{4} desktopBounds = {5},{6},{7},{8}",
                Common.RunOnLogonDesktop,
                WinAPI.newPrimaryScreenBounds.Left,
                WinAPI.newPrimaryScreenBounds.Top,
                WinAPI.newPrimaryScreenBounds.Right,
                WinAPI.newPrimaryScreenBounds.Bottom,
                WinAPI.newDesktopBounds.Left,
                WinAPI.newDesktopBounds.Top,
                WinAPI.newDesktopBounds.Right,
                WinAPI.newDesktopBounds.Bottom));

#if USE_MANAGED_ROUTINES
            // Managed routines do not work well when running on secure desktop:(
            screenWidth = Screen.PrimaryScreen.Bounds.Width;
            screenHeight = Screen.PrimaryScreen.Bounds.Height;
            screenCount = Screen.AllScreens.Length;
            for (int i = 0; i < Screen.AllScreens.Length; i++)
            {
                if (Screen.AllScreens[i].Bounds.Left < desktopBounds.Left) desktopBounds.Left = Screen.AllScreens[i].Bounds.Left;
                if (Screen.AllScreens[i].Bounds.Top < desktopBounds.Top) desktopBounds.Top = Screen.AllScreens[i].Bounds.Top;
                if (Screen.AllScreens[i].Bounds.Right > desktopBounds.Right) desktopBounds.Right = Screen.AllScreens[i].Bounds.Right;
                if (Screen.AllScreens[i].Bounds.Bottom > desktopBounds.Bottom) desktopBounds.Bottom = Screen.AllScreens[i].Bounds.Bottom;
            }
#else
            lock (SensitivePoints)
            {
                SensitivePoints.Clear();
            }

            lock (MonitorRects)
            {
                MonitorRects.Clear();
            }

            NativeMethods.EnumDisplayMonitors(IntPtr.Zero, IntPtr.Zero, MonitorEnumProc, IntPtr.Zero);

            // 敏感角点只取整块桌面的 4 个外角。以前每块显示器都塞 4 个角，
            // 多屏相邻时角点互相重叠，加上 100px 死区，边上一整条竖带都切不动；
            // 虚拟屏（串流）再挂一块就更多。
            lock (SensitivePoints)
            {
                SensitivePoints.Add(new Point(newDesktopBounds.Left, newDesktopBounds.Top));
                SensitivePoints.Add(new Point(newDesktopBounds.Right, newDesktopBounds.Top));
                SensitivePoints.Add(new Point(newDesktopBounds.Right, newDesktopBounds.Bottom));
                SensitivePoints.Add(new Point(newDesktopBounds.Left, newDesktopBounds.Bottom));
            }

            // 1000 calls to EnumDisplayMonitors cost a dozen of milliseconds
#endif
            Interlocked.Exchange(ref MachineStuff.desktopBounds, newDesktopBounds);
            Interlocked.Exchange(ref MachineStuff.primaryScreenBounds, newPrimaryScreenBounds);

            Logger.Log(string.Format(
                CultureInfo.CurrentCulture,
                "logon = {0} PrimaryScreenBounds = {1},{2},{3},{4} desktopBounds = {5},{6},{7},{8}",
                Common.RunOnLogonDesktop,
                MachineStuff.PrimaryScreenBounds.Left,
                MachineStuff.PrimaryScreenBounds.Top,
                MachineStuff.PrimaryScreenBounds.Right,
                MachineStuff.PrimaryScreenBounds.Bottom,
                MachineStuff.DesktopBounds.Left,
                MachineStuff.DesktopBounds.Top,
                MachineStuff.DesktopBounds.Right,
                MachineStuff.DesktopBounds.Bottom));

            Logger.Log("==================== GetScreenConfig ended");
        }
        catch (Exception e)
        {
            Logger.Log(e);
        }
    }

    internal enum DesktopEdge
    {
        Left,
        Right,
        Top,
        Bottom,
    }

    /// <summary>
    /// 该点是否真的贴在某块显示器的指定边上。桌面包围盒的边不等于显示器边：
    /// 扩展屏错位/L 形摆放时，包围盒右边可能是没有任何显示器的空白，指针走到
    /// 真正的显示器边缘也到不了包围盒边 → 切机失效。注入路径的虚拟光标会越界
    /// ±1px 当作「到边」信号，所以留 2px 容差。
    /// </summary>
    internal static bool IsOnMonitorEdge(int x, int y, DesktopEdge edge)
    {
        const int Slack = 2;
        lock (MonitorRects)
        {
            // 拿不到显示器列表（安全桌面/枚举失败）时不要拦着切机，退回旧的包围盒行为
            if (MonitorRects.Count == 0)
            {
                return true;
            }

            foreach (Rectangle r in MonitorRects)
            {
                switch (edge)
                {
                    // 只限制「靠屏内一侧」的进入阈值与垂直/水平跨度，屏外方向不设上界：
                    // 鼠标高速甩动或触控板惯性会让钩子回报的 x/y 单帧越过屏幕外沿（overshoot），
                    // 若限制外界（如 x <= r.Right + 2）会直接漏判边缘切机。
                    case DesktopEdge.Left:
                        if (y >= r.Top && y < r.Bottom && x <= r.Left + Slack)
                        {
                            return true;
                        }

                        break;
                    case DesktopEdge.Right:
                        if (y >= r.Top && y < r.Bottom && x >= r.Right - Slack - 1)
                        {
                            return true;
                        }

                        break;
                    case DesktopEdge.Top:
                        if (x >= r.Left && x < r.Right && y <= r.Top + Slack)
                        {
                            return true;
                        }

                        break;
                    case DesktopEdge.Bottom:
                        if (x >= r.Left && x < r.Right && y >= r.Bottom - Slack - 1)
                        {
                            return true;
                        }

                        break;
                }
            }
        }

        return false;
    }

#if USING_SCREEN_SAVER_ROUTINES
            [DllImport("user32.dll", CharSet = CharSet.Auto)]
    private static extern int PostMessage(IntPtr hWnd, int wMsg, int wParam, int lParam);

    [DllImport("user32.dll", CharSet = CharSet.Auto)]
    private static extern IntPtr OpenDesktop(string hDesktop, int Flags, bool Inherit, UInt32 DesiredAccess);

    [DllImport("user32.dll", CharSet = CharSet.Auto)]
    private static extern bool CloseDesktop(IntPtr hDesktop);

    [DllImport("user32.dll", CharSet = CharSet.Auto)]
    private static extern bool EnumDesktopWindows( IntPtr hDesktop, EnumDesktopWindowsProc callback, IntPtr lParam);

    [DllImport("user32.dll", CharSet = CharSet.Auto)]
    private static extern bool IsWindowVisible(IntPtr hWnd);

    [DllImport("user32.dll", CharSet = CharSet.Auto)]
    private static extern bool SystemParametersInfo(int uAction, int uParam, ref int pvParam, int flags);

    private delegate bool EnumDesktopWindowsProc(IntPtr hDesktop, IntPtr lParam);
    private const int WM_CLOSE = 16;
    private const int SPI_GETSCREENSAVERRUNNING = 114;

    internal static bool IsScreenSaverRunning()
    {
        int isRunning = 0;
        SystemParametersInfo(SPI_GETSCREENSAVERRUNNING, 0,ref isRunning, 0);
        return (isRunning != 0);
    }

    internal static void CloseScreenSaver()
    {
        IntPtr hDesktop = OpenDesktop("Screen-saver", 0, false, DESKTOP_READOBJECTS | DESKTOP_WRITEOBJECTS);
        if (hDesktop != IntPtr.Zero)
        {
            LogDebug("Closing screen saver...");
            EnumDesktopWindows(hDesktop, new EnumDesktopWindowsProc(CloseScreenSaverFunc), IntPtr.Zero);
            CloseDesktop(hDesktop);
        }
    }

    private static bool CloseScreenSaverFunc(IntPtr hWnd, IntPtr lParam)
    {
        if (IsWindowVisible(hWnd))
        {
            LogDebug("Posting WM_CLOSE to " + hWnd.ToString(CultureInfo.InvariantCulture));
            PostMessage(hWnd, WM_CLOSE, 0, 0);
        }
        return true;
    }
#endif

    internal static string GetMyDesktop()
    {
        byte[] arThreadDesktop = new byte[256];
        IntPtr hD = NativeMethods.GetThreadDesktop(NativeMethods.GetCurrentThreadId());
        if (hD != IntPtr.Zero)
        {
            _ = NativeMethods.GetUserObjectInformation(hD, NativeMethods.UOI_NAME, arThreadDesktop, arThreadDesktop.Length, out _);
            return Common.GetString(arThreadDesktop).Replace("\0", string.Empty);
        }

        return string.Empty;
    }

    internal static string GetInputDesktop()
    {
        byte[] arInputDesktop = new byte[256];
        IntPtr hD = NativeMethods.OpenInputDesktop(0, false, NativeMethods.DESKTOP_READOBJECTS);
        if (hD != IntPtr.Zero)
        {
            _ = NativeMethods.GetUserObjectInformation(hD, NativeMethods.UOI_NAME, arInputDesktop, arInputDesktop.Length, out _);
            return Common.GetString(arInputDesktop).Replace("\0", string.Empty);
        }

        return string.Empty;
    }

    private static void StartMMService(string desktopToRunMouseWithoutBordersOn)
    {
        if (!Common.RunWithNoAdminRight)
        {
            Logger.LogDebug("*** Starting on active Desktop: " + desktopToRunMouseWithoutBordersOn);
            Service.StartMouseWithoutBordersService(desktopToRunMouseWithoutBordersOn);
        }
    }

    internal static void CheckForDesktopSwitchEvent(bool cleanupIfExit)
    {
        try
        {
            if (!IsMyDesktopActive() || !IsCurrentSessionAllowed())
            {
                Helper.RunDDHelper(true);
                int waitCount = 20;

                while (NativeMethods.WTSGetActiveConsoleSessionId() == 0xFFFFFFFF && waitCount > 0)
                {
                    waitCount--;
                    Logger.LogDebug("The session is detached/attached.");
                    Thread.Sleep(500);
                }

                string myDesktop = GetMyDesktop();
                activeDesktop = GetInputDesktop();

                Logger.LogDebug("*** Active Desktop = " + activeDesktop);
                Logger.LogDebug("*** My Desktop = " + myDesktop);

                if (myDesktop.Equals(activeDesktop, StringComparison.OrdinalIgnoreCase))
                {
                    Logger.LogDebug("*** Active Desktop == My Desktop (TS session)");
                }

                if (!activeDesktop.Equals("winlogon", StringComparison.OrdinalIgnoreCase) &&
                    !activeDesktop.Equals("default", StringComparison.OrdinalIgnoreCase) &&
                    !activeDesktop.Equals("disconnect", StringComparison.OrdinalIgnoreCase))
                {
                    try
                    {
                        StartMMService(activeDesktop);
                    }
                    catch (Exception e)
                    {
                        Logger.Log($"{nameof(CheckForDesktopSwitchEvent)}: {e}");
                    }
                }
                else
                {
                    if (!myDesktop.Equals(activeDesktop, StringComparison.OrdinalIgnoreCase))
                    {
                        Logger.Log("*** Active Desktop <> My Desktop");
                    }

                    uint sid = NativeMethods.WTSGetActiveConsoleSessionId();

                    if (Process.GetProcessesByName(Common.BinaryName).Any(p => (uint)p.SessionId == sid))
                    {
                        Logger.Log("Found MouseWithoutBorders on the active session!");
                    }
                    else
                    {
                        Logger.Log("MouseWithoutBorders not found on the active session!");
                        StartMMService(null);
                    }
                }

                if (!myDesktop.Equals("winlogon", StringComparison.OrdinalIgnoreCase) &&
                    !myDesktop.Equals("default", StringComparison.OrdinalIgnoreCase))
                {
                    Logger.LogDebug("*** Desktop inactive, exiting: " + myDesktop);
                    Setting.Values.LastX = Common.JUST_GOT_BACK_FROM_SCREEN_SAVER;
                    if (cleanupIfExit)
                    {
                        InitAndCleanup.Cleanup();
                    }
                    else
                    {
                        // 这条路径直接 KillProcess，ProcessExit 不保证跑（串流/RDP 切桌面走的就是它），
                        // 不还原的话自定义指针会留在会话里，串流画面和锁屏都能看见。
                        try
                        {
                            PointerFx.RestoreOriginals();
                        }
                        catch (Exception e)
                        {
                            Logger.Log("*** Restore cursors before exit failed: " + e.Message);
                        }
                    }

                    Process.GetCurrentProcess().KillProcess();
                }
            }
        }
        catch (Exception e)
        {
            Logger.Log(e);
        }
    }

    private static Point p;

    internal static bool IsCurrentSessionAllowed()
    {
        return SessionPolicy.Current.IsSessionAllowed(
            Common.CurrentProcess.SessionId,
            NativeMethods.WTSGetActiveConsoleSessionId());
    }

    internal static bool IsMyDesktopActive()
    {
        return NativeMethods.GetCursorPos(ref p);
    }
}
