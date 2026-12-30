// Copyright (c) Microsoft Corporation
// The Microsoft Corporation licenses this file to you under the MIT license.
// See the LICENSE file in the project root for more information.

using System;
using System.Collections.Generic;
using System.Diagnostics.CodeAnalysis;
using System.Drawing;
using System.Globalization;
using System.IO;
using System.Threading.Tasks;
using System.Windows.Forms;

using MouseWithoutBorders.Class;

[module: SuppressMessage("Microsoft.Reliability", "CA2002:DoNotLockOnObjectsWithWeakIdentity", Scope = "member", Target = "MouseWithoutBorders.Common.#PreProcess(MouseWithoutBorders.DATA)", Justification = "Dotnet port with style preservation")]

// <summary>
//     Back-end thread for the socket.
// </summary>
// <history>
//     2008 created by Truong Do (ductdo).
//     2009-... modified by Truong Do (TruongDo).
//     2023- Included in PowerToys.
// </history>
namespace MouseWithoutBorders.Core;

internal static class Receiver
{
    private static readonly uint QUEUE_SIZE = 50;
    private static readonly int[] RecentProcessedPackageIDs = new int[QUEUE_SIZE];
    private static int recentProcessedPackageIndex;
#pragma warning disable SA1307 // Accessible fields should begin with upper-case letter
    internal static long processedPackageCount;
    internal static long skippedPackageCount;
#pragma warning restore SA1307

    private static long JustGotAKey { get; set; }

    private static bool PreProcess(DATA package)
    {
        if (package.Type == PackageType.Invalid)
        {
            if ((Event.InvalidPackageCount % 100) == 0)
            {
                Common.ShowToolTip("Invalid packages received!", 1000, ToolTipIcon.Warning, false);
            }

            Event.InvalidPackageCount++;
            Logger.Log("Invalid packages received!");
            return false;
        }
        else if (package.Type == 0)
        {
            Logger.Log("Got an unknown package!");
            return false;
        }
        else if (package.Type is not PackageType.ClipboardText and not PackageType.ClipboardImage

            // BEGIN: These package types are sent by TcpSend which is single direction.
            and not PackageType.Handshake and not PackageType.HandshakeAck)
        {
            // END
            lock (RecentProcessedPackageIDs)
            {
                for (int i = 0; i < QUEUE_SIZE; i++)
                {
                    if (RecentProcessedPackageIDs[i] == package.Id)
                    {
                        skippedPackageCount++;
                        return false;
                    }
                }

                processedPackageCount++;
                recentProcessedPackageIndex = (int)((recentProcessedPackageIndex + 1) % QUEUE_SIZE);
                RecentProcessedPackageIDs[recentProcessedPackageIndex] = package.Id;
            }
        }

        return true;
    }

    private static System.Drawing.Point lastXY;

    /// <summary>
    /// 安卓端操控另一台安卓：被控安卓不监听 15101 TCP，由矩阵内电脑把控制端发来的
    /// Mouse/Keyboard/HideMouse 按目标 machineId 中转到被控安卓已建立的连接上。
    /// 返回 true 表示该包目标是节点手机，本机不再做本地注入或隐藏本机光标处理。
    /// </summary>
    private static bool TryRelayToNodePhone(DATA package)
    {
        if (package.Des == Common.MachineID || package.Des == ID.ALL)
        {
            return false;
        }

        SocketStuff sk = Common.Sk;
        if (sk == null)
        {
            return false;
        }

        int sentCount = 0;
        lock (sk.TcpSocketsLock)
        {
            foreach (TcpSk t in sk.TcpSockets)
            {
                if (t != null && t.MachineId == (uint)package.Des && t.Status == SocketStatus.Connected)
                {
                    try
                    {
                        _ = sk.TcpSend(t, package);
                        sentCount++;
                    }
                    catch (Exception e)
                    {
                        Logger.LogDebug($"Relay to phone {(int)package.Des} failed: {e.Message}");
                    }
                }
            }
        }

        if (sentCount > 0)
        {
            Logger.LogDebug($"Relayed {package.Type} src={package.Src} des={package.Des} count={sentCount}");
            return true;
        }

        // 只有目标是已知被控节点手机时才在本机直接吞掉；普通电脑目标保持原逻辑不变。
        return MachineStuff.IsNodePhoneTarget(package.Des);
    }

    internal static void ProcessPackage(DATA package, TcpSk tcp)
    {
        if (!PreProcess(package))
        {
            return;
        }

        switch (package.Type)
        {
            case PackageType.Keyboard:
                Package.PackageReceived.Keyboard++;
                if (TryRelayToNodePhone(package))
                {
                    break;
                }

                if (package.Des == Common.MachineID || package.Des == ID.ALL)
                {
                    JustGotAKey = Common.GetTick();

                    // NOTE(@yuyoyuppe): disabled to drop elevation requirement
                    bool nonElevated = Common.RunWithNoAdminRight && false;
                    if (nonElevated && Setting.Values.OneWayControlMode)
                    {
                        if ((package.Kd.dwFlags & (int)WM.LLKHF.UP) == (int)WM.LLKHF.UP)
                        {
                            Helper.ShowOneWayModeMessage();
                        }

                        return;
                    }

                    KEYBDDATA kd = package.Kd;
                    if ((kd.dwFlags & PhoneSendMode.PhoneSendKeyFlag) != 0)
                    {
                        // 手机「发送」附带的回车：关闭「等同电脑发送」时只保留文字输入，吞掉提交键。
                        if (!PhoneSendMode.SendEqualsPc)
                        {
                            Logger.LogDebug("PhoneSendMode: suppressed phone send Enter");
                            break;
                        }

                        kd.dwFlags &= ~PhoneSendMode.PhoneSendKeyFlag;
                    }

                    InputSimulation.SendKey(kd);
                }

                break;

            case PackageType.Mouse:
                Package.PackageReceived.Mouse++;

                if (TryRelayToNodePhone(package))
                {
                    break;
                }

                if (package.Des == Common.MachineID || package.Des == ID.ALL)
                {
                    if (MachineStuff.desMachineID != Common.MachineID)
                    {
                        MachineStuff.NewDesMachineID = Common.DesMachineID = Common.MachineID;
                    }

                    // NOTE(@yuyoyuppe): disabled to drop elevation requirement
                    bool nonElevated = Common.RunWithNoAdminRight && false;
                    if (nonElevated && Setting.Values.OneWayControlMode && package.Md.dwFlags != WM.WM_MOUSEMOVE)
                    {
                        if (!DragDrop.IsDropping)
                        {
                            if (package.Md.dwFlags is WM.WM_LBUTTONDOWN or WM.WM_RBUTTONDOWN)
                            {
                                Helper.ShowOneWayModeMessage();
                            }
                        }
                        else if (package.Md.dwFlags is WM.WM_LBUTTONUP or WM.WM_RBUTTONUP)
                        {
                            DragDrop.IsDropping = false;
                        }

                        return;
                    }

                    if (Math.Abs(package.Md.X) >= Event.MOVE_MOUSE_RELATIVE && Math.Abs(package.Md.Y) >= Event.MOVE_MOUSE_RELATIVE)
                    {
                        if (package.Md.dwFlags == WM.WM_MOUSEMOVE)
                        {
                            InputSimulation.MoveMouseRelative(
                                package.Md.X < 0 ? package.Md.X + Event.MOVE_MOUSE_RELATIVE : package.Md.X - Event.MOVE_MOUSE_RELATIVE,
                                package.Md.Y < 0 ? package.Md.Y + Event.MOVE_MOUSE_RELATIVE : package.Md.Y - Event.MOVE_MOUSE_RELATIVE);
                            _ = NativeMethods.GetCursorPos(ref lastXY);

                            Point p = MachineStuff.MoveToMyNeighbourIfNeeded(lastXY.X, lastXY.Y, Common.MachineID);

                            if (!p.IsEmpty)
                            {
                                Clipboard.HasSwitchedMachineSinceLastCopy = true;

                                Logger.LogDebug(string.Format(
                                    CultureInfo.CurrentCulture,
                                    "***** Controlled Machine: newDesMachineIdEx set = [{0}]. Mouse is now at ({1},{2})",
                                    MachineStuff.newDesMachineIdEx,
                                    lastXY.X,
                                    lastXY.Y));

                                Common.SendNextMachine(package.Src, MachineStuff.newDesMachineIdEx, p);
                            }
                        }
                        else
                        {
                            // 点击/滚轮要落在指针当前位置：lastXY 是虚拟桌面像素坐标，
                            // 直接交给像素入口一次归一到整块桌面。原来先按主屏归一、
                            // 再由 SendMouse 按桌面缩放一次——多屏下是二次缩放，点击瞬间指针会跳。
                            _ = NativeMethods.GetCursorPos(ref lastXY);
                            _ = InputSimulation.SendMouseAtPixel(lastXY.X, lastXY.Y, package.Md.dwFlags, package.Md.WheelDelta);
                        }
                    }
                    else
                    {
                        // 对端发的是「按它主屏归一」的坐标，本机 SendMouse 按「整块桌面反归一」，
                        // 主屏不在桌面原点时两个基准错开，落点会跑到扩展屏。这里统一基准。
                        // 每帧都要换算，不只是切回那一帧，否则后续移动在扩展屏上继续漂。
                        if (package.Md.dwFlags == WM.WM_MOUSEMOVE)
                        {
                            int cx = package.Md.X;
                            int cy = package.Md.Y;
                            MachineStuff.RemapPrimaryToDesktop(ref cx, ref cy);
                            package.Md.X = cx;
                            package.Md.Y = cy;
                        }

                        _ = InputSimulation.SendMouse(package.Md);
                        _ = NativeMethods.GetCursorPos(ref lastXY);
                    }

                    Common.LastX = lastXY.X;
                    Common.LastY = lastXY.Y;
                    CustomCursor.ShowFakeMouseCursor(Common.LastX, Common.LastY);
                }

                DragDrop.DragDropStep01(package.Md.dwFlags);
                DragDrop.DragDropStep09(package.Md.dwFlags);
                break;

            case PackageType.NextMachine:
                Logger.LogDebug("PackageType.NextMachine received!");

                // 被控节点手机的回切请求不受本机「鼠标移边缘切屏」开关限制：手机上的虚拟光标推到边缘就是明确切走意图。
                bool fromNodePhone = PhoneRegistry.IsNodePhone(package.MachineName)
                    || PhoneRegistry.IsNodePhone(MachineStuff.NameFromID(package.Src) ?? string.Empty);
                Logger.Log($"[NodePhone] NextMachine rx src={package.Src} name={package.MachineName} target={(int)package.Md.WheelDelta} x={package.Md.X} y={package.Md.Y} fromNode={fromNodePhone} easy={Event.IsSwitchingByMouseEnabled()} curDes={MachineStuff.desMachineID}");
                if (fromNodePhone || Event.IsSwitchingByMouseEnabled())
                {
                    Event.PrepareToSwitchToMachine((ID)package.Md.WheelDelta, new Point(package.Md.X, package.Md.Y));
                }

                break;

            case PackageType.ExplorerDragDrop:
                Package.PackageReceived.ExplorerDragDrop++;
                DragDrop.DragDropStep03(package);
                break;

            case PackageType.Heartbeat:
            case PackageType.Heartbeat_ex:
                Package.PackageReceived.Heartbeat++;

                Encryption.GeneratedKey = Encryption.GeneratedKey || package.Type == PackageType.Heartbeat_ex;

                if (Encryption.GeneratedKey)
                {
                    Setting.Values.MyKey = Encryption.MyKey;
                    Common.SendPackage(ID.ALL, PackageType.Heartbeat_ex_l2);
                }

                string desMachine = MachineStuff.AddToMachinePool(package);

                if (Setting.Values.FirstRun && !string.IsNullOrEmpty(desMachine))
                {
                    Common.UpdateSetupMachineMatrix(desMachine);
                    MachineStuff.UpdateClientSockets("UpdateSetupMachineMatrix");
                }

                break;

            case PackageType.Heartbeat_ex_l2:
                Encryption.GeneratedKey = true;
                Setting.Values.MyKey = Encryption.MyKey;
                Common.SendPackage(ID.ALL, PackageType.Heartbeat_ex_l3);

                break;

            case PackageType.Heartbeat_ex_l3:
                Encryption.GeneratedKey = true;
                Setting.Values.MyKey = Encryption.MyKey;

                break;

            case PackageType.Awake:
                Package.PackageReceived.Heartbeat++;
                _ = MachineStuff.AddToMachinePool(package);
                Common.HumanBeingDetected();
                break;

            case PackageType.Hello:
                Package.PackageReceived.Hello++;
                Common.SendHeartBeat();
                string newMachine = MachineStuff.AddToMachinePool(package);
                if (Setting.Values.MachineMatrixString == null)
                {
                    string tip = newMachine + " saying Hello!";
                    tip += "\r\n Right Click to setup your machine Matrix";
                    Common.ShowToolTip(tip);
                }

                break;

            case PackageType.Hi:
                Package.PackageReceived.Hello++;
                break;

            case PackageType.ByeBye:
                Package.PackageReceived.ByeBye++;
                Common.ProcessByeByeMessage(package);
                break;

            case PackageType.Clipboard:
                Package.PackageReceived.Clipboard++;
                if (!Common.RunOnLogonDesktop && !Common.RunOnScrSaverDesktop)
                {
                    Clipboard.clipboardCopiedTime = Common.GetTick();
                    GetNameOfMachineWithClipboardData(package);
                    SignalBigClipboardData();
                }

                break;

            case PackageType.MachineSwitched:
                if (Common.GetTick() - Clipboard.clipboardCopiedTime < Clipboard.BIG_CLIPBOARD_DATA_TIMEOUT && (package.Des == Common.MachineID))
                {
                    Clipboard.clipboardCopiedTime = 0;
                    Clipboard.GetRemoteClipboard("PackageType.MachineSwitched");
                }

                break;

            case PackageType.ClipboardCapture:
                Package.PackageReceived.Clipboard++;
                if (!Common.RunOnLogonDesktop && !Common.RunOnScrSaverDesktop)
                {
                    if (package.Des == Common.MachineID || package.Des == ID.ALL)
                    {
                        GetNameOfMachineWithClipboardData(package);
                        Clipboard.GetRemoteClipboard("mspaint," + Clipboard.LastMachineWithClipboardData);
                    }
                }

                break;

            case PackageType.CaptureScreenCommand:
                Package.PackageReceived.Clipboard++;
                if (package.Des == Common.MachineID || package.Des == ID.ALL)
                {
                    Common.SendImage(package.Src, Common.CaptureScreen());
                }

                break;

            case PackageType.ClipboardAsk:
                Package.PackageReceived.ClipboardAsk++;

                if (package.Des == Common.MachineID)
                {
                    _ = Task.Run(() =>
                    {
                        try
                        {
                            System.Threading.Thread thread = Thread.CurrentThread;
                            thread.Name = $"{nameof(PackageType.ClipboardAsk)}.{thread.ManagedThreadId}";
                            Thread.UpdateThreads(thread);

                            string remoteMachine = package.MachineName;
                            System.Net.Sockets.TcpClient client = Clipboard.ConnectToRemoteClipboardSocket(remoteMachine);
                            bool clientPushData = true;

                            if (Clipboard.ShakeHand(ref remoteMachine, client.Client, out Stream enStream, out Stream deStream, ref clientPushData, ref package.PostAction))
                            {
                                SocketStuff.SendClipboardData(client.Client, enStream);
                            }
                        }
                        catch (Exception e)
                        {
                            Logger.Log(e);
                        }
                    });
                }

                break;

            case PackageType.ClipboardDragDrop:
                Package.PackageReceived.ClipboardDragDrop++;
                DragDrop.DragDropStep08(package);
                break;

            case PackageType.ClipboardDragDropOperation:
                Package.PackageReceived.ClipboardDragDrop++;
                DragDrop.DragDropStep08_2(package);
                break;

            case PackageType.ClipboardDragDropEnd:
                Package.PackageReceived.ClipboardDragDropEnd++;
                DragDrop.DragDropStep12();
                break;

            case PackageType.ClipboardText:
            case PackageType.ClipboardImage:
                Clipboard.clipboardCopiedTime = 0;
                if (package.Type == PackageType.ClipboardImage)
                {
                    Package.PackageReceived.ClipboardImage++;
                }
                else
                {
                    Package.PackageReceived.ClipboardText++;
                }

                if (tcp != null)
                {
                    Clipboard.ReceiveClipboardDataUsingTCP(
                        package,
                        package.Type == PackageType.ClipboardImage,
                        tcp);
                }

                break;

            case PackageType.HideMouse:
                if (TryRelayToNodePhone(package))
                {
                    break;
                }

                Clipboard.HasSwitchedMachineSinceLastCopy = true;
                Common.HideMouseCursor(true);
                Helper.MainFormDotEx(false);
                InitAndCleanup.ReleaseAllKeys();
                break;

            default:
                if ((package.Type & PackageType.Matrix) == PackageType.Matrix)
                {
                    Package.PackageReceived.Matrix++;
                    MachineStuff.UpdateMachineMatrix(package);
                    break;
                }
                else
                {
                    // We should never get to this point!
                    Logger.Log("Invalid package received!");
                    return;
                }
        }
    }

    internal static void GetNameOfMachineWithClipboardData(DATA package)
    {
        Clipboard.LastIDWithClipboardData = package.Src;
        List<MachineInf> matchingMachines = MachineStuff.MachinePool.TryFindMachineByID(Clipboard.LastIDWithClipboardData);
        if (matchingMachines.Count >= 1)
        {
            Clipboard.LastMachineWithClipboardData = matchingMachines[0].Name.Trim();
        }

        /*
        lastMachineWithClipboardData =
            Common.GetString(BitConverter.GetBytes(package.machineNameHead));
        lastMachineWithClipboardData +=
            Common.GetString(BitConverter.GetBytes(package.machineNameTail));
        lastMachineWithClipboardData = lastMachineWithClipboardData.Trim();
         * */
    }

    private static void SignalBigClipboardData()
    {
        Logger.LogDebug("SignalBigClipboardData");
        Common.SetToggleIcon(new int[Common.TOGGLE_ICONS_SIZE] { Common.ICON_BIG_CLIPBOARD, -1, Common.ICON_BIG_CLIPBOARD, -1 });
    }
}



