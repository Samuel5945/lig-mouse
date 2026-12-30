// Copyright (c) Microsoft Corporation
// The Microsoft Corporation licenses this file to you under the MIT license.
// See the LICENSE file in the project root for more information.

using System;
using System.Diagnostics;
using System.Diagnostics.CodeAnalysis;
using System.Drawing;
using System.Linq;
using System.Threading;
using System.Windows.Forms;

using Microsoft.PowerToys.Telemetry;
using MouseWithoutBorders.Class;

// <summary>
//     Machine setup/switching implementation.
// </summary>
// <history>
//     2008 created by Truong Do (ductdo).
//     2009-... modified by Truong Do (TruongDo).
//     2023- Included in PowerToys.
// </history>
namespace MouseWithoutBorders.Core;

internal static class MachineStuff
{
    private static readonly Lock McMatrixLock = new();

    internal const byte MAX_MACHINE = 4;
    private const byte MAX_SOCKET = MAX_MACHINE * 2;
    internal const long HEARTBEAT_TIMEOUT = 1500000; // 30 Mins
    private const int SKIP_PIXELS = 1;
    private const int JUMP_PIXELS = 2;

    /// <summary>手机心跳 Machine1 携带此魔数（"NODE"）且 Des=ID.ALL 时，表示手机申请作为被控节点加入电脑矩阵。</summary>
    internal const int PhoneNodeHeartbeatMagic = 0x4E4F4445;

#pragma warning disable SA1307 // Accessible fields should begin with upper-case letter
    internal static ID desMachineID;
#pragma warning restore SA1307
#pragma warning disable SA1306 // Field should begin with a lower-case letter
    internal static string DesMachineName = string.Empty;
#pragma warning restore SA1306
#pragma warning disable SA1307 // Accessible fields should begin with upper-case letter
    internal static ID newDesMachineID;
    internal static ID newDesMachineIdEx;
    internal static ID dropMachineID;
    internal static long lastJump = Common.GetTick();
    internal static MyRectangle desktopBounds = new();
    internal static MyRectangle primaryScreenBounds = new();
#pragma warning restore SA1307
    private static MachinePool _machinePool;

    internal static MachinePool MachinePool
    {
        get
        {
            _machinePool ??= new MachinePool();
            return _machinePool;
        }
    }

    internal static MyRectangle PrimaryScreenBounds => MachineStuff.primaryScreenBounds;

#pragma warning disable SA1306 // Field should begin with a lower-case letter
    internal static MouseLocation SwitchLocation = new();
#pragma warning restore SA1306

    internal static ID NewDesMachineID
    {
        get => MachineStuff.newDesMachineID;
        set => MachineStuff.newDesMachineID = value;
    }

    internal static MyRectangle DesktopBounds => Volatile.Read(ref desktopBounds);

#if OLD_VERSION
    static bool MoveToMyNeighbourIfNeeded(int x, int y)
    {
        if (Math.Abs(x) > 10) LastX = x;
        if (Math.Abs(y) > 10) LastY = y;
        if (GetTick() - lastJump < 500 || desMachineID == IP.ALL) return false;
        if (desMachineID == machineID)
        {
            if (x < desktopBounds.Left + skipPixels) return MoveLeft(x, y, x - desktopBounds.Left, 0);
        }
        else
        {
            if (x < primaryScreenBounds.Left + skipPixels)
            {
                if (MoveLeft(x, y, x - primaryScreenBounds.Left, 0))
                {
                    return true;
                }
                else
                {
                    if (desktopBounds.Left < primaryScreenBounds.Left)
                    {
                        RequestedX_Ex = primaryScreenBounds.Left;
                        RequestedY_Ex = y;
                        return true;
                    }
                }
            }
        }

        if (desMachineID == machineID)
        {
            if (x > desktopBounds.Right - skipPixels) return MoveRight(x, y, x - desktopBounds.Right, 0);
        }
        else
        {
            if (x > primaryScreenBounds.Right - skipPixels)
            {
                if (MoveRight(x, y, x - primaryScreenBounds.Right, 0))
                {
                    return true;
                }
                else
                {
                    if (desktopBounds.Right > primaryScreenBounds.Right)
                    {
                        RequestedX_Ex = primaryScreenBounds.Right;
                        RequestedY_Ex = y;
                        return true;
                    }
                }
            }
        }

        if (desMachineID == machineID)
        {
            if (y < desktopBounds.Top + skipPixels) return MoveUp(x, y, 0, y - desktopBounds.Top);
        }
        else
        {
            if (y < primaryScreenBounds.Top + skipPixels)
            {
                if (MoveUp(x, y, 0, y - primaryScreenBounds.Top))
                {
                    return true;
                }
                else
                {
                    if (desktopBounds.Top < primaryScreenBounds.Top)
                    {
                        RequestedX_Ex = x;
                        RequestedY_Ex = primaryScreenBounds.Top;
                        return true;
                    }
                }
            }
        }

        if (desMachineID == machineID)
        {
            if (y > desktopBounds.Bottom - skipPixels) return MoveDown(x, y, 0, y - desktopBounds.Bottom);
        }
        else
        {
            if (y > primaryScreenBounds.Bottom - skipPixels)
            {
                if (MoveDown(x, y, 0, y - primaryScreenBounds.Bottom))
                {
                    return true;
                }
                else
                {
                    if (desktopBounds.Bottom > primaryScreenBounds.Bottom)
                    {
                        RequestedX_Ex = x;
                        RequestedY_Ex = primaryScreenBounds.Bottom;
                        return true;
                    }
                }
            }
        }

        return false;
    }
#else

    private static Point ConvertToUniversalValue(Point p, MyRectangle r)
    {
        if (!p.IsEmpty)
        {
            p.X = (p.X - r.Left) * 65535 / (r.Right - r.Left);
            p.Y = (p.Y - r.Top) * 65535 / (r.Bottom - r.Top);
        }

        return p;
    }

    /* Let's say we have 3 machines A, B, and C. A is the controller machine.
     * (x, y) is the current Mouse position in pixel.
     * If Setting.Values.MoveMouseRelatively then (x, y) can be from any machine having the value bounded by desktopBounds (can be negative)
     * Else (x, y) is from the controller machine which is bounded by ONLY primaryScreenBounds (>=0);
     *
     * The return point is from 0 to 65535 which is then mapped to the desktop of the new controlled machine by the SendInput method.
     *  Let's say user is switching from machine B to machine C:
     *      If Setting.Values.MoveMouseRelatively the this method is called by B and the return point is calculated by B and sent back to A, A will use it to move Mouse to the right position when switching to C.
     *      Else this method is called by A and the return point is calculated by A.
     * */

    internal static Point MoveToMyNeighbourIfNeeded(int x, int y, ID desMachineID)
    {
        newDesMachineIdEx = desMachineID;

        if (Math.Abs(x) > 10)
        {
            Common.LastX = x;
        }

        if (Math.Abs(y) > 10)
        {
            Common.LastY = y;
        }

        if ((Common.GetTick() - lastJump < 100) || desMachineID == ID.ALL)
        {
            return Point.Empty;
        }

        if (Setting.Values.BlockMouseAtCorners)
        {
            lock (WinAPI.SensitivePoints)
            {
                foreach (Point p in WinAPI.SensitivePoints)
                {
                    if (Math.Abs(p.X - x) < 100 && Math.Abs(p.Y - y) < 100)
                    {
                        return Point.Empty;
                    }
                }
            }
        }

        // 单次快照：显示变更（串流启动/虚拟屏热插拔）时 desktopBounds 会被整体换掉，
        // 分四次读字段会读到「旧 Left + 新 Right」的撕裂矩形，边缘判定瞬间乱掉。
        MyRectangle db = DesktopBounds;
        MyRectangle pb = primaryScreenBounds;

        /* If Mouse is moving in the controller machine and this method is called by the controller machine.
         * Or if Mouse is moving in the controlled machine and this method is called by the controlled machine and Setting.Values.MoveMouseRelative.
         * */
        if (desMachineID == Common.MachineID)
        {
            // 只有真的贴到某块显示器的边才切：包围盒的边在错位布局下可能是空白。
            if (x < db.Left + SKIP_PIXELS && WinAPI.IsOnMonitorEdge(x, y, WinAPI.DesktopEdge.Left))
            {
                return MoveLeft(x, y);
            }
            else if (x >= db.Right - SKIP_PIXELS && WinAPI.IsOnMonitorEdge(x, y, WinAPI.DesktopEdge.Right))
            {
                return MoveRight(x, y);
            }
            else if (y < db.Top + SKIP_PIXELS && WinAPI.IsOnMonitorEdge(x, y, WinAPI.DesktopEdge.Top))
            {
                return MoveUp(x, y);
            }
            else if (y >= db.Bottom - SKIP_PIXELS && WinAPI.IsOnMonitorEdge(x, y, WinAPI.DesktopEdge.Bottom))
            {
                return MoveDown(x, y);
            }
        }

        /* If Mouse is moving in the controlled machine and this method is called by the controller machine and !Setting.Values.MoveMouseRelative.
         * Mouse location is scaled from the primary screen bound of the controller machine regardless of how many monitors the controlled machine may have.
         * */
        else
        {
            if (x < pb.Left + SKIP_PIXELS)
            {
                return MoveLeft(x, y);
            }
            else if (x >= pb.Right - SKIP_PIXELS)
            {
                return MoveRight(x, y);
            }
            else if (y < pb.Top + SKIP_PIXELS)
            {
                return MoveUp(x, y);
            }
            else if (y >= pb.Bottom - SKIP_PIXELS)
            {
                return MoveDown(x, y);
            }
        }

        return Point.Empty;
    }

#endif

    /// <summary>
    /// 切回控制机时一律把指针落到主屏对应边缘。落点按主屏矩形取边、另一轴夹进主屏
    /// 范围，再按整块桌面（desktopBounds）归一——注入端 SendMouse 带 VIRTUALDESK，
    /// 是拿 0..65535 乘整桌面宽高的，归一参照系必须与之一致。旧代码按 primaryScreenBounds
    /// 归一却按 desktopBounds 注入，主屏不在桌面最左/最上时落点会漂到扩展屏边缘，
    /// 表现为「切回后还要横穿扩展屏才到主屏」。主屏恒为虚拟桌面原点 (0,0)，故主屏
    /// 边缘像素即桌面像素，可直接按 desktopBounds 归一。
    /// </summary>
    private static Point LandOnPrimary(int x, int y)
    {
        int cx = Math.Clamp(x, primaryScreenBounds.Left + JUMP_PIXELS, primaryScreenBounds.Right - JUMP_PIXELS);
        int cy = Math.Clamp(y, primaryScreenBounds.Top + JUMP_PIXELS, primaryScreenBounds.Bottom - JUMP_PIXELS);
        return ConvertToUniversalValue(new Point(cx, cy), desktopBounds);
    }

    /// <summary>
    /// 把「对端主屏归一 0..65535」的坐标换算成本机「整块桌面归一」的坐标。
    /// 发送端一律按**主屏**归一（Event.MouseEvent 112 行用 Common.screenWidth，
    /// Move* 用 ConvertToUniversalValue(..., primaryScreenBounds)），
    /// 接收端 InputSimulation.SendMouse 却按**整块 desktopBounds** 反归一。
    /// 只要任一端主屏不在桌面原点（扩展屏、串流虚拟屏摆在主屏左边/上边），
    /// 这两个基准就错开：切回时落点会跑到桌面最左，也就是扩展屏边缘，
    /// 表现为「从串流屏切回来还得再横穿一次扩展屏」。这里先按主屏反算像素、
    /// 再按桌面重新归一，两端基准就统一了；单屏（主屏==桌面）时是恒等变换。
    /// </summary>
    internal static void RemapPrimaryToDesktop(ref int ux, ref int uy)
    {
        MyRectangle db = DesktopBounds;
        MyRectangle pb = primaryScreenBounds;
        int pw = Math.Max(1, pb.Right - pb.Left);
        int ph = Math.Max(1, pb.Bottom - pb.Top);
        int dw = Math.Max(1, db.Right - db.Left);
        int dh = Math.Max(1, db.Bottom - db.Top);

        int px = pb.Left + (int)((long)Math.Clamp(ux, 0, 65535) * pw / 65535);
        int py = pb.Top + (int)((long)Math.Clamp(uy, 0, 65535) * ph / 65535);

        ux = (int)Math.Clamp((long)(px - db.Left) * 65535 / dw, 0, 65535);
        uy = (int)Math.Clamp((long)(py - db.Top) * 65535 / dh, 0, 65535);
    }

    [SuppressMessage("Microsoft.Maintainability", "CA1502:AvoidExcessiveComplexity", Justification = "Dotnet port with style preservation")]
    private static Point MoveRight(int x, int y)
    {
        string[] mc = LiveMachineMatrix;
        if (mc == null)
        {
            return Point.Empty;
        }

        bool oneRow = Setting.Values.MatrixOneRow;

        string currentMachine = NameFromID(desMachineID);
        if (currentMachine == null)
        {
            return Point.Empty;
        }

        ID newID;
        if (oneRow)
        {
            bool found = false;
            for (int i = 0; i < MAX_MACHINE; i++)
            {
                if (currentMachine.Trim().Equals(mc[i], StringComparison.OrdinalIgnoreCase))
                {
                    // 跳过未连接的机器：断连的中间邻居不该堵死切换链（会被
                    // PrepareToSwitchToMachine 静默取消，表现为边缘切不动）。
                    for (int j = i; j < MAX_MACHINE - 1; j++)
                    {
                        if (mc[j + 1] != null && mc[j + 1].Length > 0)
                        {
                            if ((newID = IdFromName(mc[j + 1])) > 0 && Common.IsConnectedTo(newID))
                            {
                                newDesMachineIdEx = newID;
                                found = true;
                                break;
                            }
                        }
                    }

                    if (!found && Setting.Values.MatrixCircle)
                    {
                        for (int j = 0; j < i; j++)
                        {
                            if (mc[j] != null && mc[j].Length > 0)
                            {
                                if ((newID = IdFromName(mc[j])) > 0 && Common.IsConnectedTo(newID))
                                {
                                    newDesMachineIdEx = newID;
                                    break;
                                }
                            }
                        }
                    }

                    break;
                }
            }
        }
        else
        {
            if (currentMachine.Trim().Equals(mc[0], StringComparison.OrdinalIgnoreCase) && (mc[1] != null)
                && (mc[1].Length > 0))
            {
                if ((newID = IdFromName(mc[1])) > 0)
                {
                    newDesMachineIdEx = newID;
                }
            }
            else if (currentMachine.Trim().Equals(mc[2], StringComparison.OrdinalIgnoreCase) && (mc[3] != null)
                && (mc[3].Length > 0))
            {
                if ((newID = IdFromName(mc[3])) > 0)
                {
                    newDesMachineIdEx = newID;
                }
            }
            else if (Setting.Values.MatrixCircle && currentMachine.Trim().Equals(mc[1], StringComparison.OrdinalIgnoreCase) && (mc[0] != null)
                && (mc[0].Length > 0))
            {
                if ((newID = IdFromName(mc[0])) > 0)
                {
                    newDesMachineIdEx = newID;
                }
            }
            else if (Setting.Values.MatrixCircle && currentMachine.Trim().Equals(mc[3], StringComparison.OrdinalIgnoreCase) && (mc[2] != null)
                && (mc[2].Length > 0))
            {
                if ((newID = IdFromName(mc[2])) > 0)
                {
                    newDesMachineIdEx = newID;
                }
            }
        }

        // THIS LOGIC IS THE SAME FOR Move*(int x, int y) METHODS.
        if (newDesMachineIdEx != desMachineID)
        {
            Logger.LogDebug("Move Right");

            // 切回控制机一律落主屏左缘（绝对/相对模式都走这里，见 LandOnPrimary）。
            if (newDesMachineIdEx == Common.MachineID)
            {
                return LandOnPrimary(primaryScreenBounds.Left + JUMP_PIXELS, y);
            }

            if (!Setting.Values.MoveMouseRelatively)
            {
                if (desMachineID == Common.MachineID)
                {
                    /* Switching FROM the controller machine, since Mouse was not bounded/locked to the primary screen,
                     * Mouse position can just be mapped from desktopBounds to desktopBounds
                     * desktopBounds => 65535 => desktopBounds.
                     * */
                    return ConvertToUniversalValue(new Point(desktopBounds.Left + JUMP_PIXELS, y), desktopBounds);
                }
                else
                {
                    /* Switching between two machines where non of them is the controller machine.
                     * Since the current Mouse position is "mapped" from the primary monitor of the controller machine,
                     * new Mouse position for the new controlled machine needs to be calculated from this as well.
                     * primaryScreenBounds => 65535 => desktopBounds
                     * */
                    return ConvertToUniversalValue(new Point(primaryScreenBounds.Left + JUMP_PIXELS, y), primaryScreenBounds);
                }
            }
            else
            {
                /* In the case where Mouse is moved relatively, Mouse position is simply mapped from desktopBounds to desktopBounds.
                 * desktopBounds => 65535 => desktopBounds.
                 * */
                return ConvertToUniversalValue(new Point(desktopBounds.Left + JUMP_PIXELS, y), desktopBounds);
            }
        }

        return Point.Empty;
    }

    [SuppressMessage("Microsoft.Maintainability", "CA1502:AvoidExcessiveComplexity", Justification = "Dotnet port with style preservation")]
    private static Point MoveLeft(int x, int y)
    {
        string[] mc = LiveMachineMatrix;
        if (mc == null)
        {
            return Point.Empty;
        }

        bool oneRow = Setting.Values.MatrixOneRow;

        string currentMachine = NameFromID(desMachineID);
        if (currentMachine == null)
        {
            return Point.Empty;
        }

        ID newID;
        if (oneRow)
        {
            bool found = false;
            for (int i = MAX_MACHINE - 1; i >= 0; i--)
            {
                if (currentMachine.Trim().Equals(mc[i], StringComparison.OrdinalIgnoreCase))
                {
                    for (int j = i; j > 0; j--)
                    {
                        if (mc[j - 1] != null && mc[j - 1].Length > 0)
                        {
                            if ((newID = IdFromName(mc[j - 1])) != ID.NONE && Common.IsConnectedTo(newID))
                            {
                                newDesMachineIdEx = newID;
                                found = true;
                                break;
                            }
                        }
                    }

                    if (!found && Setting.Values.MatrixCircle)
                    {
                        for (int j = MAX_MACHINE - 1; j > i; j--)
                        {
                            if (mc[j] != null && mc[j].Length > 0)
                            {
                                if ((newID = IdFromName(mc[j])) != ID.NONE && Common.IsConnectedTo(newID))
                                {
                                    newDesMachineIdEx = newID;
                                    break;
                                }
                            }
                        }
                    }

                    break;
                }
            }
        }
        else
        {
            if (currentMachine.Trim().Equals(mc[1], StringComparison.OrdinalIgnoreCase) && (mc[0] != null)
                && (mc[0].Length > 0))
            {
                if ((newID = IdFromName(mc[0])) != ID.NONE)
                {
                    newDesMachineIdEx = newID;
                }
            }
            else if (currentMachine.Trim().Equals(mc[3], StringComparison.OrdinalIgnoreCase) && (mc[2] != null)
                && (mc[2].Length > 0))
            {
                if ((newID = IdFromName(mc[2])) != ID.NONE)
                {
                    newDesMachineIdEx = newID;
                }
            }
            else if (Setting.Values.MatrixCircle && currentMachine.Trim().Equals(mc[0], StringComparison.OrdinalIgnoreCase) && (mc[1] != null)
                && (mc[1].Length > 0))
            {
                if ((newID = IdFromName(mc[1])) != ID.NONE)
                {
                    newDesMachineIdEx = newID;
                }
            }
            else if (Setting.Values.MatrixCircle && currentMachine.Trim().Equals(mc[2], StringComparison.OrdinalIgnoreCase) && (mc[3] != null)
                && (mc[3].Length > 0))
            {
                if ((newID = IdFromName(mc[3])) != ID.NONE)
                {
                    newDesMachineIdEx = newID;
                }
            }
        }

        if (newDesMachineIdEx != desMachineID)
        {
            Logger.LogDebug("Move Left");

            // 切回控制机一律落主屏右缘（见 LandOnPrimary）。
            if (newDesMachineIdEx == Common.MachineID)
            {
                return LandOnPrimary(primaryScreenBounds.Right - JUMP_PIXELS, y);
            }

            return !Setting.Values.MoveMouseRelatively
                ? desMachineID == Common.MachineID
                    ? ConvertToUniversalValue(new Point(desktopBounds.Right - JUMP_PIXELS, y), desktopBounds)
                    : ConvertToUniversalValue(new Point(primaryScreenBounds.Right - JUMP_PIXELS, y), primaryScreenBounds)
                : ConvertToUniversalValue(new Point(desktopBounds.Right - JUMP_PIXELS, y), desktopBounds);
        }

        return Point.Empty;
    }

    private static Point MoveUp(int x, int y)
    {
        if (Setting.Values.MatrixOneRow)
        {
            return Point.Empty;
        }

        string[] mc = LiveMachineMatrix;
        if (mc == null)
        {
            return Point.Empty;
        }

        string currentMachine = NameFromID(desMachineID);
        if (currentMachine == null)
        {
            return Point.Empty;
        }

        ID newID;
        if (currentMachine.Trim().Equals(mc[2], StringComparison.OrdinalIgnoreCase) && (mc[0] != null)
            && (mc[0].Length > 0))
        {
            if ((newID = IdFromName(mc[0])) != ID.NONE)
            {
                newDesMachineIdEx = newID;
            }
        }
        else if (currentMachine.Trim().Equals(mc[3], StringComparison.OrdinalIgnoreCase) && (mc[1] != null)
            && (mc[1].Length > 0))
        {
            if ((newID = IdFromName(mc[1])) != ID.NONE)
            {
                newDesMachineIdEx = newID;
            }
        }
        else if (Setting.Values.MatrixCircle && currentMachine.Trim().Equals(mc[0], StringComparison.OrdinalIgnoreCase) && (mc[2] != null)
            && (mc[2].Length > 0))
        {
            if ((newID = IdFromName(mc[2])) != ID.NONE)
            {
                newDesMachineIdEx = newID;
            }
        }
        else if (Setting.Values.MatrixCircle && currentMachine.Trim().Equals(mc[1], StringComparison.OrdinalIgnoreCase) && (mc[3] != null)
            && (mc[3].Length > 0))
        {
            if ((newID = IdFromName(mc[3])) != ID.NONE)
            {
                newDesMachineIdEx = newID;
            }
        }

        if (newDesMachineIdEx != desMachineID)
        {
            Logger.LogDebug("Move Up");

            // 切回控制机一律落主屏下缘（见 LandOnPrimary）。
            if (newDesMachineIdEx == Common.MachineID)
            {
                return LandOnPrimary(x, primaryScreenBounds.Bottom - JUMP_PIXELS);
            }

            return !Setting.Values.MoveMouseRelatively
                ? desMachineID == Common.MachineID
                    ? ConvertToUniversalValue(new Point(x, desktopBounds.Bottom - JUMP_PIXELS), desktopBounds)
                    : ConvertToUniversalValue(new Point(x, primaryScreenBounds.Bottom - JUMP_PIXELS), primaryScreenBounds)
                : ConvertToUniversalValue(new Point(x, desktopBounds.Bottom - JUMP_PIXELS), desktopBounds);
        }

        return Point.Empty;
    }

    private static Point MoveDown(int x, int y)
    {
        if (Setting.Values.MatrixOneRow)
        {
            return Point.Empty;
        }

        string[] mc = LiveMachineMatrix;
        if (mc == null)
        {
            return Point.Empty;
        }

        string currentMachine = NameFromID(desMachineID);
        if (currentMachine == null)
        {
            return Point.Empty;
        }

        ID newID;
        if (currentMachine.Trim().Equals(mc[0], StringComparison.OrdinalIgnoreCase) && (mc[2] != null)
            && (mc[2].Length > 0))
        {
            if ((newID = IdFromName(mc[2])) != ID.NONE)
            {
                newDesMachineIdEx = newID;
            }
        }
        else if (currentMachine.Trim().Equals(mc[1], StringComparison.OrdinalIgnoreCase) && (mc[3] != null)
            && (mc[3].Length > 0))
        {
            if ((newID = IdFromName(mc[3])) != ID.NONE)
            {
                newDesMachineIdEx = newID;
            }
        }

        if (Setting.Values.MatrixCircle && currentMachine.Trim().Equals(mc[2], StringComparison.OrdinalIgnoreCase) && (mc[0] != null)
            && (mc[0].Length > 0))
        {
            if ((newID = IdFromName(mc[0])) != ID.NONE)
            {
                newDesMachineIdEx = newID;
            }
        }
        else if (Setting.Values.MatrixCircle && currentMachine.Trim().Equals(mc[3], StringComparison.OrdinalIgnoreCase) && (mc[1] != null)
            && (mc[1].Length > 0))
        {
            if ((newID = IdFromName(mc[1])) != ID.NONE)
            {
                newDesMachineIdEx = newID;
            }
        }

        if (newDesMachineIdEx != desMachineID)
        {
            Logger.LogDebug("Move Down");

            // 切回控制机一律落主屏上缘（见 LandOnPrimary）。
            if (newDesMachineIdEx == Common.MachineID)
            {
                return LandOnPrimary(x, primaryScreenBounds.Top + JUMP_PIXELS);
            }

            return !Setting.Values.MoveMouseRelatively
                ? desMachineID == Common.MachineID
                    ? ConvertToUniversalValue(new Point(x, desktopBounds.Top + JUMP_PIXELS), desktopBounds)
                    : ConvertToUniversalValue(new Point(x, primaryScreenBounds.Top + JUMP_PIXELS), primaryScreenBounds)
                : ConvertToUniversalValue(new Point(x, desktopBounds.Top + JUMP_PIXELS), desktopBounds);
        }

        return Point.Empty;
    }

    internal static bool RemoveDeadMachines(ID ip)
    {
        bool rv = false;

        // Here we are removing a dead machine by IP.
        foreach (MachineInf inf in MachineStuff.MachinePool.ListAllMachines())
        {
            if (inf.Id == ip)
            {
                if (MachinePool.SetMachineDisconnected(inf.Name))
                {
                    rv = true;
                }

                Logger.LogDebug("<><><><><>>><><><<><><><><><><><><><><>><><><><><><><><><><><" + inf.Name);
            }
        }

        return rv;
    }

    internal static void RemoveDeadMachines()
    {
        // list of live/dead machines is now automatically up-to-date
        // if it changed we need to update the UI.
        // for now assume it changed.
        // Common.MachinePool.ResetIPAddressesForDeadMachines();
        // DoSomethingInUIThread(UpdateMenu);
        MachineStuff.UpdateMachinePoolStringSetting();

        // Make sure MachinePool still holds this machine.
        if (MachineStuff.MachinePool.LearnMachine(Common.MachineName))
        {
            _ = MachineStuff.MachinePool.TryUpdateMachineID(Common.MachineName, Common.MachineID, false);
        }
    }

    internal static string AddToMachinePool(DATA package)
    {
        // Log("********** AddToMachinePool called: " + package.src.ToString(CultureInfo.InvariantCulture));

        // There should be no duplicates in machine pool.
        string name = package.MachineName;

        // 手机端只发定向心跳（Des 指向本机），电脑端的心跳/Hello/Awake 一律是 ID.ALL
        // 广播：据此维护手机名单，并把占着布局位置的手机摘出去（见 PhoneRegistry）。
        // 必须在下面「已在机器池里直接返回」之前做，否则老手机永远没机会被登记。
        TrackPhone(package, name);
        TrackNodePhone(package, name);

        // 服务端 socket 建连时 MachineName 可能只取了 IP 首段（如 "192"，不含点号导致后续不会被重填），
        // 按对端 MachineId 回填真实机器名，否则 SkSend 对 ID.ALL 广播（如 Matrix）会因 InMachineMatrix 为 false 而漏发。
        SocketStuff skForName = Common.Sk;
        if (skForName != null)
        {
            lock (skForName.TcpSocketsLock)
            {
                foreach (TcpSk t in skForName.TcpSockets)
                {
                    if (t != null && t.BackingSocket != null && t.MachineId == (uint)package.Src && t.MachineName != name)
                    {
                        t.MachineName = name;
                    }
                }
            }
        }

        // a few things happening here:
        // 1) find a matching machine (by name)
        // 2) update its ID and time
        // 3) logging
        // 4) updating some variables - desMachineID/newDesMachineID
        // 5) return the matched name (trimmed) - only in the event of a match
        if (MachineStuff.MachinePool.TryFindMachineByName(name, out MachineInf machineInfo))
        {
            _ = MachineStuff.MachinePool.TryUpdateMachineID(machineInfo.Name, machineInfo.Id, true);

            _ = MachineStuff.MachinePool.TryUpdateMachineID(machineInfo.Name, package.Src, true);

            if (machineInfo.Name.Equals(DesMachineName, StringComparison.OrdinalIgnoreCase))
            {
                Logger.LogDebug("AddToMachinePool: Des ID updated: " + Common.DesMachineID.ToString() + "/" + package.Src.ToString());
                newDesMachineID = desMachineID = package.Src;
            }

            // 被控节点断线后，机器池和运行时节点名单可能仍然保留，但矩阵槽已被清掉。
            // 不能只依赖“第一次标记为节点”补位；每次节点心跳发现槽位缺失都要恢复，
            // 否则安卓端断开后重连只会成为普通连接，电脑永远无法再跨屏进入它。
            if (package.Des == ID.ALL && PhoneRegistry.IsNodePhone(name) && !InMachineMatrix(name))
            {
                _ = TryAppendToMatrixFreeSlot(name, package.Des);
            }

            // 节点手机已在矩阵中时，心跳触发节流矩阵同步（重连后也能及时拿到 4 槽布局）。
            if (package.Des == ID.ALL && PhoneRegistry.IsNodePhone(name) && InMachineMatrix(name))
            {
                MaybeSyncMatrixToNodePhone(name);
            }

            return machineInfo.Name;
        }
        else
        {
            if (MachineStuff.MachinePool.LearnMachine(name))
            {
                _ = MachineStuff.MachinePool.TryUpdateMachineID(name, package.Src, true);
            }
            else
            {
                Logger.LogDebug("AddToMachinePool: could not add a new machine: " + name);
                return "The 5th machine";
            }
        }

        // if (machineCount != saved)
        {
            // DoSomethingInUIThread(UpdateMenu);
            MachineStuff.UpdateMachinePoolStringSetting();
        }

        // 自动补位门卫（替代上游“按机器池顺序整体重写矩阵”的自动配对逻辑）：
        // 上游会把 4 个槽位按机器池的追加顺序整体覆盖，任何一台新设备连入都会
        // 冲乱已排好的布局——离线机器的槽位被清空、其余机器平移，手机端也会挤进
        // 电脑的槽位，并经 SendMachineMatrix 广播到对端机器。现在的规则：
        //  1) 手机端不进布局：手机端心跳的 Des 定向指向本机，电脑端心跳/Hello/Awake
        //     是 ID.ALL 广播，据此区分；
        //  2) 名字已在布局里的机器不动布局；
        //  3) 其余新电脑只在空位追加，已有槽位一律不动（单向配对靠这个自动进布局）；
        //  4) 布局整体为空时本机先占一个空位（与设置页“添加另一台电脑”的行为一致）；
        //  5) 没有空位时只入池，不动布局。
        // 布局的其他修改一律走显式入口（布局页 / 添加电脑 / 矩阵设置 UI）。
        _ = TryAppendToMatrixFreeSlot(name, package.Des);

        UpdateClientSockets("AddToMachinePool");
        return name;
    }

    private static bool TryAppendToMatrixFreeSlot(string name, ID des)
    {
        string[] matrix = (string[])MachineStuff.MachineMatrix.Clone();
        string addedLog = "Machine added: " + name + "/matrix-append";
        bool appended = false;

        if (des != ID.ALL)
        {
            Logger.LogDebug(addedLog + " (targeted packet, kept out of matrix)");
        }
        else if (InMachineMatrix(name))
        {
            Logger.LogDebug(addedLog + " (already in matrix)");
        }
        else
        {
            int freeSlot = -1;
            bool blankMatrix = true;

            for (int i = 0; i < matrix.Length; i++)
            {
                if (string.IsNullOrWhiteSpace(matrix[i]))
                {
                    if (freeSlot < 0)
                    {
                        freeSlot = i;
                    }
                }
                else
                {
                    blankMatrix = false;
                }
            }

            if (freeSlot >= 0)
            {
                // 布局为空时本机先占位，新机器排在本机后面。
                if (blankMatrix && !InMachineMatrix(Common.MachineName))
                {
                    matrix[freeSlot] = Common.MachineName.Trim();

                    while (++freeSlot < matrix.Length && !string.IsNullOrWhiteSpace(matrix[freeSlot]))
                    {
                    }
                }

                if (freeSlot < matrix.Length)
                {
                    matrix[freeSlot] = name.Trim();
                    MachineStuff.MachineMatrix = matrix; // 持久化 + 托盘图标刷新
                    if (PhoneRegistry.IsNodePhone(name))
                    {
                        // 手机节点已通过现有 socket 连上电脑：不要 ReopenSockets 掐断连接，直接下发矩阵布局。
                        UpdateClientSockets("matrix-append-node");
                    }
                    else
                    {
                        Common.ReopenSockets(true); // 向新成员发起主动连接
                    }

                    MachineStuff.SendMachineMatrix(); // 同步布局到对端机器与手机节点
                    appended = true;
                    addedLog += " (appended to matrix slot " + (freeSlot + 1) + ")";
                    lock (nodeMatrixSyncLock)
                    {
                        lastNodeMatrixSync[name.Trim()] = Common.GetTick();
                    }
                }
                else
                {
                    addedLog += " (no free matrix slot after self)";
                }
            }
            else
            {
                addedLog += " (matrix full, kept out of matrix)";
            }

            if (PhoneRegistry.IsNodePhone(name))
            {
                Logger.Log(addedLog);
            }
            else
            {
                Logger.LogDebug(addedLog);
            }
        }

        return appended;
    }

    private static readonly object nodeMatrixSyncLock = new();
    private static readonly System.Collections.Generic.Dictionary<string, long> lastNodeMatrixSync = new(System.StringComparer.OrdinalIgnoreCase);

    private static void MaybeSyncMatrixToNodePhone(string name)
    {
        long now = Common.GetTick();
        lock (nodeMatrixSyncLock)
        {
            if (lastNodeMatrixSync.TryGetValue(name.Trim(), out long last) && now - last < 2000)
            {
                return;
            }

            lastNodeMatrixSync[name.Trim()] = now;
        }

        SendMachineMatrix();
    }

    private static bool TrackNodePhone(DATA package, string name)
    {
        if (string.IsNullOrWhiteSpace(name))
        {
            return false;
        }

        try
        {
            bool nodeBeat = package.Des == ID.ALL && (int)package.Machine1 == PhoneNodeHeartbeatMagic;
            if (nodeBeat)
            {
                if (PhoneRegistry.IsPhone(name))
                {
                    PhoneRegistry.Unregister(name);
                }

                bool isNew = PhoneRegistry.MarkNodePhone(name);
                if (isNew)
                {
                    Logger.Log("Phone node mode enabled: " + name.Trim());
                }

                return isNew;
            }

            // 手机关掉「被控节点」后恢复定向心跳：清除节点标记，TrackPhone 会把它从布局里摘掉。
            if (package.Des != ID.ALL && PhoneRegistry.IsNodePhone(name))
            {
                PhoneRegistry.UnmarkNodePhone(name);
                Logger.Log("Phone node mode disabled: " + name.Trim());
            }
        }
        catch (Exception e)
        {
            Logger.Log(e);
        }

        return false;
    }

    /// <summary>
    /// 按数据包是否广播维护手机名单：定向的在场包（心跳/Hello/Awake）只来自手机端，
    /// 广播的一定是电脑端。手机占着布局位置时立刻摘除并同步给对端电脑；
    /// 已登记的名字后来开始广播，则更正为电脑（防止误判固化）。
    /// </summary>
    private static void TrackPhone(DATA package, string name)
    {
        if (string.IsNullOrWhiteSpace(name))
        {
            return;
        }

        try
        {
            if (package.Des != ID.ALL)
            {
                if (PhoneRegistry.Register(name))
                {
                    Logger.Log("Phone registered: " + name.Trim());
                }

                RemovePhonesFromMatrix(true);
            }
            else if (PhoneRegistry.Unregister(name))
            {
                Logger.Log("Phone corrected to PC (broadcasts presence): " + name.Trim());
            }
        }
        catch (Exception e)
        {
            Logger.Log(e);
        }
    }

    /// <summary>
    /// 把名单里的手机从当前布局里摘掉。返回 true 表示布局有改动（已持久化）；
    /// syncToPeers 为 true 时把新布局同步给对端电脑，让对方的布局也去掉手机。
    /// </summary>
    internal static bool RemovePhonesFromMatrix(bool syncToPeers)
    {
        string[] matrix = (string[])MachineMatrix.Clone();
        if (!RemovePhones(matrix))
        {
            return false;
        }

        Logger.Log("Phone removed from layout, matrix = " + string.Join(",", matrix));
        MachineMatrix = matrix; // 持久化 + 托盘图标刷新
        if (syncToPeers)
        {
            SendMachineMatrix();
        }

        return true;
    }

    /// <summary>把名单里的手机从矩阵里摘掉（原地置空）。返回是否有改动。</summary>
    private static bool RemovePhones(string[] matrix)
    {
        bool changed = false;

        for (int i = 0; i < matrix.Length; i++)
        {
            if (PhoneRegistry.IsPhone(matrix[i]))
            {
                matrix[i] = string.Empty;
                changed = true;
            }
        }

        return changed;
    }

    internal static void UpdateClientSockets(string logHeader)
    {
        Logger.LogDebug("UpdateClientSockets: " + logHeader);
        Common.Sk?.UpdateTCPClients();
    }

    private static SettingsForm settings;

    internal static SettingsForm Settings
    {
        get => MachineStuff.settings;
        set => MachineStuff.settings = value;
    }

    internal static void ShowSetupForm(bool reopenSockets = false)
    {
        Logger.LogDebug("========== BEGIN THE SETUP EXPERIENCE ==========", true);
        var key = Encryption.CreateRandomKey();
        Setting.Values.MyKey = key;
        Encryption.MyKey = key;
        Encryption.GeneratedKey = true;

        if (!WinAPI.IsCurrentSessionAllowed())
        {
            Logger.Log("Not physical console session.");
            _ = MessageBox.Show(
                "Please run the program in the physical console session.\r\nThe program does not work in a remote desktop or virtual machine session.",
                Application.ProductName,
                MessageBoxButtons.OK,
                MessageBoxIcon.Stop);
            return;
        }

        if (settings == null)
        {
            settings = new SettingsForm();
            settings.Show();
        }
        else
        {
            settings.Close();
            Common.MMSleep(0.3);
            settings = new SettingsForm();
            settings.Show();
        }

        if (reopenSockets)
        {
            Common.ReopenSockets(true);
        }
    }

    internal static void CloseSetupForm()
    {
        if (settings != null)
        {
            settings.Close();
            settings = null;
        }
    }

    internal static void ShowMachineMatrix()
    {
        if (!Setting.Values.ShowOriginalUI)
        {
            return;
        }

        if (!WinAPI.IsCurrentSessionAllowed())
        {
            Common.ShowToolTip(Application.ProductName + " cannot be used in a remote desktop or virtual machine session.", 5000);
        }

#if NEW_SETTINGS_FORM
        Common.ShowSetupForm();
#else
        // Settings window (standalone build): WebView2 host loading the wwwroot UI.
        // The legacy WinForms window (ModernSettingsForm) stays compiled for rollback.
        WebUiWindow.ShowSingleton();

        if (Common.MainForm != null)
        {
            Common.MainForm.NotifyIcon.Visible = false;
            Common.MainForm.NotifyIcon.Visible = Setting.Values.ShowOriginalUI;
        }
#endif
    }

    private static string[] mcMatrix;

    internal static string[] MachineMatrix
    {
        get
        {
            lock (McMatrixLock)
            {
                if (mcMatrix == null)
                {
                    string s = Setting.Values.MachineMatrixString;

                    if (!string.IsNullOrEmpty(s))
                    {
                        mcMatrix = s.Split(new char[] { ',' });

                        if (mcMatrix == null || mcMatrix.Length != MAX_MACHINE)
                        {
                            mcMatrix = new string[MAX_MACHINE] { string.Empty, string.Empty, string.Empty, string.Empty };
                        }
                    }
                    else
                    {
                        mcMatrix = new string[MAX_MACHINE] { string.Empty, string.Empty, string.Empty, string.Empty };
                    }
                }

                return mcMatrix;
            }
        }

        set
        {
            lock (McMatrixLock)
            {
                if (value == null)
                {
                    mcMatrix = null; // Force read from registry next time.
                    return;
                }
                else
                {
                    // 手机不占布局位置：无论哪条路径写矩阵（入池补位、对端同步、布局页、
                    // 读设置），都按名单把手机摘掉。原地置空，调用方手里的数组同步生效。
                    _ = RemovePhones(value);
                    Setting.Values.MachineMatrixString = string.Join(",", mcMatrix = value);
                }
            }

            Common.DoSomethingInUIThread(() =>
            {
                Common.MainForm.ChangeIcon(-1);
                Common.MainForm.UpdateNotifyIcon();
            });
        }
    }

    private static string[] LiveMachineMatrix
    {
        get
        {
            bool twoRow = !Setting.Values.MatrixOneRow;
            string[] connectedMachines = twoRow ? MachineMatrix : MachineMatrix.Select(m => Common.IsConnectedTo(IdFromName(m)) ? m : string.Empty).ToArray();
            Logger.LogDebug($"Matrix: {string.Join(",", MachineMatrix)}, Connected: {string.Join(",", connectedMachines)}");

            return connectedMachines;
        }
    }

    internal static void UpdateMachinePoolStringSetting()
    {
        Setting.Values.MachinePoolString = MachineStuff.MachinePool.SerializedAsString();
    }

    internal static void SendMachineMatrix()
    {
        if (MachineMatrix == null)
        {
            return;
        }

        DATA package = new();

        for (int i = 0; i < MachineMatrix.Length; i++)
        {
            package.MachineName = MachineMatrix[i];

            package.Type = PackageType.Matrix
                | (Setting.Values.MatrixCircle ? PackageType.MatrixSwapFlag : 0)
                | (Setting.Values.MatrixOneRow ? 0 : PackageType.MatrixTwoRowFlag);

            package.Src = (ID)(i + 1);
            package.Des = ID.ALL;

            Common.SkSend(package, null, false);

            Logger.LogDebug($"matrixIncludedMachine sent: [{i + 1}]:[{MachineMatrix[i]}]");
        }
    }

    internal static void UpdateMachineMatrix(DATA package)
    {
        uint i = (uint)package.Src;
        string matrixIncludedMachine = package.MachineName;

        if (i is > 0 and <= MAX_MACHINE)
        {
            Logger.LogDebug($"matrixIncludedMachine: [{i}]:[{matrixIncludedMachine}]");

            // 对端布局里的手机不采纳：手机不占电脑位置，这一格留空。
            // 这里直接改缓存数组、不经 setter，所以要自己过滤。
            if (PhoneRegistry.IsPhone(matrixIncludedMachine))
            {
                matrixIncludedMachine = string.Empty;
            }

            MachineMatrix[i - 1] = matrixIncludedMachine;

            if (i == MAX_MACHINE)
            {
                Setting.Values.MatrixCircle = (package.Type & PackageType.MatrixSwapFlag) == PackageType.MatrixSwapFlag;
                Setting.Values.MatrixOneRow = !((package.Type & PackageType.MatrixTwoRowFlag) == PackageType.MatrixTwoRowFlag);
                MachineMatrix = MachineMatrix; // Save

                InitAndCleanup.ReopenSocketDueToReadError = true;

                UpdateClientSockets("UpdateMachineMatrix");

                Setting.Values.Changed = true;
            }
        }
        else
        {
            Logger.LogDebug("Invalid machine Matrix package!");
        }
    }

    internal static void SwitchToMachine(string name)
    {
        ID id = MachineStuff.MachinePool.ResolveID(name);

        if (id != ID.NONE)
        {
            // Ask current machine to hide the Mouse cursor
            if (desMachineID != Common.MachineID)
            {
                Common.SendPackage(desMachineID, PackageType.HideMouse);
            }

            NewDesMachineID = Common.DesMachineID = id;
            SwitchLocation.X = Event.XY_BY_PIXEL + primaryScreenBounds.Left + ((primaryScreenBounds.Right - primaryScreenBounds.Left) / 2);
            SwitchLocation.Y = Event.XY_BY_PIXEL + primaryScreenBounds.Top + ((primaryScreenBounds.Bottom - primaryScreenBounds.Top) / 2);
            SwitchLocation.ResetCount();
            Common.UpdateMultipleModeIconAndMenu();
            Common.HideMouseCursor(false);
            _ = Common.EvSwitch.Set();
        }
    }

    internal static void SwitchToMultipleMode(bool multipleMode, bool centerScreen)
    {
        if (multipleMode)
        {
            PowerToysTelemetry.Log.WriteEvent(new MouseWithoutBorders.Telemetry.MouseWithoutBordersMultipleModeEvent());
            NewDesMachineID = Common.DesMachineID = ID.ALL;
        }
        else
        {
            NewDesMachineID = Common.DesMachineID = Common.MachineID;
        }

        if (centerScreen)
        {
            Common.MoveMouseToCenter();
        }

        InitAndCleanup.ReleaseAllKeys();

        Common.UpdateMultipleModeIconAndMenu();
    }

    internal static bool CheckSecondInstance(bool sendMessage = false)
    {
        int h;

        if ((h = NativeMethods.FindWindow(null, Setting.Values.MyID)) > 0)
        {
            if (sendMessage)
            {
                // 另一个实例已在运行：请它弹出机器矩阵/设置界面，然后本次启动自行退出。
                _ = NativeMethods.PostMessage((IntPtr)h, NativeMethods.WM_SHOW_SETTINGS_FORM, IntPtr.Zero, IntPtr.Zero);
                Logger.LogDebug("Asked the running instance to show the settings UI.");
            }

            return true;
        }

        return false;
    }

#pragma warning disable SA1307 // Accessible fields should begin with upper-case letter
    internal static EventWaitHandle oneInstanceCheck;
#pragma warning restore SA1307

    internal static void AssertOneInstancePerDesktopSession()
    {
        string eventName = $"Global\\{Application.ProductName}-{FrmAbout.AssemblyVersion}-{WinAPI.GetMyDesktop()}-{Common.CurrentProcess.SessionId}";
        oneInstanceCheck = new EventWaitHandle(false, EventResetMode.ManualReset, eventName, out bool created);

        if (!created)
        {
            Logger.TelemetryLogTrace($"Second instance found: {eventName}.", SeverityLevel.Warning, true);
            Common.CurrentProcess.KillProcess(true);
        }
    }

    internal static ID IdFromName(string name)
    {
        return MachineStuff.MachinePool.ResolveID(name);
    }

    internal static string NameFromID(ID id)
    {
        foreach (MachineInf inf in MachineStuff.MachinePool.TryFindMachineByID(id))
        {
            if (!string.IsNullOrEmpty(inf.Name))
            {
                return inf.Name;
            }
        }

        return null;
    }

    /// <summary>目标 ID 是否为「被控节点手机」（鼠标移动对这类目标一律走相对位移，边缘切机交给手机端）。</summary>
    internal static bool IsNodePhoneTarget(ID id)
    {
        if (id == ID.ALL || id == Common.MachineID)
        {
            return false;
        }

        string name = NameFromID(id);
        if (string.IsNullOrEmpty(name) && id == desMachineID && !string.IsNullOrEmpty(DesMachineName))
        {
            name = DesMachineName;
        }

        return !string.IsNullOrEmpty(name) && PhoneRegistry.IsNodePhone(name);
    }

    internal static bool InMachineMatrix(string name)
    {
        if (MachineMatrix == null || string.IsNullOrWhiteSpace(name))
        {
            return false;
        }

        foreach (string st in MachineMatrix)
        {
            if (!string.IsNullOrWhiteSpace(st) && st.Trim().Equals(name.Trim(), StringComparison.OrdinalIgnoreCase))
            {
                return true;
            }
        }

        return false;
    }

    internal static void ClearComputerMatrix()
    {
        MachineStuff.MachineMatrix = new string[MachineStuff.MAX_MACHINE] { Common.MachineName.Trim(), string.Empty, string.Empty, string.Empty };
        MachineStuff.MachinePool.Initialize(new string[] { Common.MachineName });
        MachineStuff.UpdateMachinePoolStringSetting();
    }
}
