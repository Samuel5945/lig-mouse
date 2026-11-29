// <summary>
//     设置窗 Web 版的后端 API：把 WebUiWindow 收到的 postMessage 操作翻译成
//     Setting.Values / MachineStuff / PointerFx / Encryption 的白名单调用。
//     每个操作的行为都与旧 WinForms 界面（ModernSettingsForm）一一对应，
//     差别只在确认弹窗改由前端承担（生成安全码、满员替换等）。
//     请求格式 {op, id, payload}，回包 {type:"reply", id, ok, data|error}；
//     状态推送 {type:"push", event:"status", data} 由 WebUiWindow 的巡检定时器触发。
// </summary>

using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Windows.Forms;

using Newtonsoft.Json.Linq;

using MouseWithoutBorders.Class;
using MouseWithoutBorders.Core;

namespace MouseWithoutBorders;

internal sealed class WebUiApiException : Exception
{
    internal object Detail { get; }

    internal WebUiApiException(string message, object detail = null) : base(message)
    {
        Detail = detail;
    }
}

internal static class WebUiApi
{
    // 「连接中」提示的状态（旧界面的 pendingTarget/pendingUntil）。
    private static string pendingTarget = string.Empty;
    private static DateTime pendingUntil = DateTime.MinValue;

    internal static object Handle(string op, JObject payload)
    {
        return op switch
        {
            "state" => BuildState(),
            "status" => BuildStatus(),
            "settings.set" => SetSetting(payload),
            "autostart.set" => SetAutoStart(payload),
            "layout.apply" => ApplyLayout(payload),
            "layout.reload" => LayoutSnapshot(),
            "key.apply" => ApplyKey(payload),
            "key.generate" => GenerateKey(),
            "connect" => Connect(payload),
            "pointer.set" => SetPointer(payload),
            "lang.set" => SetLang(payload),
            "theme.set" => SetTheme(payload),
            "logs.open" => OpenLogs(),
            "recv.open" => OpenReceiveDirectory(),
            "legacy.open" => OpenLegacySettings(),
            "quit" => Quit(),
            _ => throw new WebUiApiException("Unknown op: " + op),
        };
    }

    internal static object BuildState()
    {
        string[] matrix = MachineStuff.MachineMatrix ?? new string[4];
        string machineName = Common.MachineName?.Trim();
        return new
        {
            pref = I18n.Pref,
            machineName = string.IsNullOrEmpty(machineName)
                ? Environment.MachineName.ToUpperInvariant()
                : machineName,
            key = Setting.Values.PairingKeyDisplayText,
            version = Application.ProductVersion,
            tcpPort = Common.tcpPort,
            matrix = NormalizeMatrix(matrix),
            oneRow = Setting.Values.MatrixOneRow,
            circle = Setting.Values.MatrixCircle,
            easyMouse = Setting.Values.EasyMouse == (int)EasyMouseOption.Enable,
            hideMouse = Setting.Values.HideMouse,
            corners = Setting.Values.BlockMouseAtCorners,
            relativeMotion = Setting.Values.MoveMouseRelatively,
            drawMouse = Setting.Values.DrawMouse,
            shareClipboard = Setting.Values.ShareClipboard,
            transferFile = Setting.Values.TransferFile,
            blockScreenSaver = Setting.Values.BlockScreenSaver,
            sameSubnet = Setting.Values.SameSubNetOnly,
            reverseLookup = Setting.Values.ReverseLookup,
            clipNetStatus = Setting.Values.ShowClipNetStatus,
            autoStartOn = AutoStart.Enabled,
            autoStartRegistered = AutoStart.IsRegistered,
            theme = UiTheme.Pref,
            pointer = PointerSnapshot(),
        };
    }

    // 轻量状态快照：连接数、正在连接目标、手机列表。窗口每秒对比一次，
    // 变化才推送给前端。
    internal static object BuildStatus()
    {
        string[] matrix = NormalizeMatrix(MachineStuff.MachineMatrix);
        int configured = 0;
        int connected = 0;
        string firstName = string.Empty;
        string local = Common.MachineName?.Trim() ?? string.Empty;
        foreach (string name in matrix)
        {
            string trimmed = name.Trim();
            if (trimmed.Length == 0 || trimmed.Equals(local, StringComparison.OrdinalIgnoreCase))
            {
                continue;
            }

            configured++;
            try
            {
                ID id = MachineStuff.IdFromName(trimmed);
                if (id != ID.NONE && Common.IsConnectedTo(id))
                {
                    connected++;
                    if (firstName.Length == 0)
                    {
                        firstName = trimmed;
                    }
                }
            }
            catch
            {
            }
        }

        bool pendingActive = connected == 0
            && !string.IsNullOrEmpty(pendingTarget)
            && DateTime.UtcNow < pendingUntil;
        if (!pendingActive && DateTime.UtcNow >= pendingUntil)
        {
            pendingTarget = string.Empty;
        }

        List<(string MachineName, string Address)> phones = Common.Sk?.GetConnectedMachineSummaries();
        return new
        {
            connected,
            firstName,
            configured,
            pendingActive,
            pendingTarget,
            discoveryOn = Common.Sk != null,
            udpPort = Common.tcpPort + 2,
            phones = (phones ?? new List<(string, string)>())
                .Select(p => new { name = p.MachineName, address = p.Address })
                .ToList(),
        };
    }

    private static object SetSetting(JObject payload)
    {
        string name = payload?.Value<string>("name");
        if (!payload.TryGetValue("value", out JToken valueToken))
        {
            throw new WebUiApiException("Missing value for " + name);
        }

        bool value = valueToken.Value<bool>();
        switch (name)
        {
            case "easyMouse":
                Setting.Values.EasyMouse = value ? (int)EasyMouseOption.Enable : (int)EasyMouseOption.Disable;
                break;
            case "circle":
                Setting.Values.MatrixCircle = value;
                break;
            case "hideMouse":
                Setting.Values.HideMouse = value;
                break;
            case "corners":
                Setting.Values.BlockMouseAtCorners = value;
                break;
            case "relativeMotion":
                Setting.Values.MoveMouseRelatively = value;
                break;
            case "drawMouse":
                Setting.Values.DrawMouse = value;
                break;
            case "shareClipboard":
                Setting.Values.ShareClipboard = value;

                // 与上游界面一致：文件传输依赖共享剪贴板，联动开关。
                if (!value)
                {
                    Setting.Values.TransferFile = false;
                }

                break;
            case "transferFile":
                if (value && !Setting.Values.ShareClipboard)
                {
                    throw new WebUiApiException(
                        I18n.T("共享剪贴板未开启，无法传输文件。", "Shared clipboard is off — file transfer needs it."));
                }

                Setting.Values.TransferFile = value;
                break;
            case "blockScreenSaver":
                Setting.Values.BlockScreenSaver = value;
                break;
            case "sameSubnet":
                Setting.Values.SameSubNetOnly = value;
                break;
            case "reverseLookup":
                Setting.Values.ReverseLookup = value;
                break;
            case "clipNetStatus":
                Setting.Values.ShowClipNetStatus = value;
                break;
            default:
                throw new WebUiApiException("Unknown setting: " + name);
        }

        Setting.Values.SaveSettings();
        return BuildState();
    }

    private static object SetAutoStart(JObject payload)
    {
        bool value = payload?.Value<bool?>("value") ?? throw new WebUiApiException("Missing value");
        bool ok = AutoStart.SetEnabled(value);
        return new
        {
            enabled = value,
            registered = AutoStart.IsRegistered,
            ok,
        };
    }

    private static object LayoutSnapshot()
    {
        return new
        {
            matrix = NormalizeMatrix(MachineStuff.MachineMatrix),
            oneRow = Setting.Values.MatrixOneRow,
        };
    }

    private static object ApplyLayout(JObject payload)
    {
        string[] slots = payload?.Value<JArray>("slots")?.ToObject<string[]>() ?? new string[4];
        bool oneRow = payload?.Value<bool?>("oneRow") ?? Setting.Values.MatrixOneRow;

        string[] matrix = new string[4];
        bool duplicateRemoved = false;
        HashSet<string> seen = new(StringComparer.OrdinalIgnoreCase);
        for (int i = 0; i < 4; i++)
        {
            string name = (i < slots.Length ? slots[i] : string.Empty)?.Trim() ?? string.Empty;
            if (name.Length > 0 && !seen.Add(name))
            {
                matrix[i] = string.Empty;
                duplicateRemoved = true;
            }
            else
            {
                matrix[i] = name;
            }
        }

        string local = Common.MachineName?.Trim() ?? string.Empty;
        if (!MatrixContains(matrix, local))
        {
            int localSlot = FirstFreeSlot(matrix);
            if (localSlot < 0)
            {
                throw new WebUiApiException(
                    I18n.T($"布局里没有本机（{local}），四个位置也都填满了。请留一个位置给本机。",
                           $"This PC ({local}) isn't in the layout and all four slots are full. Leave a slot for this PC."));
            }

            matrix[localSlot] = local;
        }

        Setting.Values.MatrixOneRow = oneRow;
        MachineStuff.MachineMatrix = matrix;
        Setting.Values.SaveSettings();
        Common.ReopenSockets(true);
        MachineStuff.SendMachineMatrix();
        return new { duplicateRemoved, matrix, oneRow };
    }

    private static object ApplyKey(JObject payload)
    {
        string newKey = (payload?.Value<string>("key") ?? string.Empty).Trim();
        if (newKey.Length == 0)
        {
            throw new WebUiApiException(
                I18n.T("安全码不能为空，请输入或重新生成。", "The security key can't be empty. Enter one or generate a new key."));
        }

        if (!Encryption.IsKeyValid(newKey, out string error))
        {
            throw new WebUiApiException(error);
        }

        if (!newKey.Equals(Encryption.MyKey, StringComparison.OrdinalIgnoreCase))
        {
            Setting.Values.MyKey = newKey;
            Encryption.MyKey = newKey;
            Encryption.GeneratedKey = false;
            Encryption.MagicNumber = Encryption.Get24BitHash(Encryption.MyKey);
            Setting.Values.SaveSettings();
            Common.ReopenSockets(true);
            return new { changed = true, key = newKey };
        }

        return new { changed = false };
    }

    private static object GenerateKey()
    {
        string key = Encryption.CreateRandomKey();
        Setting.Values.MyKey = key;
        Encryption.MyKey = key;
        Encryption.GeneratedKey = true;
        Encryption.MagicNumber = Encryption.Get24BitHash(Encryption.MyKey);
        Setting.Values.SaveSettings();
        Common.ReopenSockets(true);
        return new { key };
    }

    private static object Connect(JObject payload)
    {
        string target = (payload?.Value<string>("target") ?? string.Empty).Trim();
        if (target.Length == 0)
        {
            throw new WebUiApiException(I18n.T("请先填写对方的机器名。", "Enter the other PC's machine name first."));
        }

        string local = Common.MachineName?.Trim() ?? string.Empty;
        if (target.Equals(local, StringComparison.OrdinalIgnoreCase))
        {
            throw new WebUiApiException(
                I18n.T("这是本机名称，请填写另一台电脑的机器名。", "That's this PC's own name. Enter the other PC's machine name."));
        }

        // 连接前先把前端可能改过的安全码落盘，避免带着旧安全码发起请求。
        ApplyKey(payload);

        string[] matrix = NormalizeMatrix(MachineStuff.MachineMatrix);
        if (!MatrixContains(matrix, local))
        {
            int localSlot = FirstFreeSlot(matrix);
            if (localSlot < 0)
            {
                throw new WebUiApiException(
                    I18n.T($"布局已满，且没有本机（{local}）。请先到「屏幕布局」页调整。",
                           $"Layout is full and this PC ({local}) isn't in it. Adjust it on the Screen Layout page."));
            }

            matrix[localSlot] = local;
        }

        if (MatrixContains(matrix, target))
        {
            MachineStuff.MachineMatrix = matrix;
            Setting.Values.SaveSettings();
            SetPendingConnection(target);
            Common.ReopenSockets(true);
            MachineStuff.SendMachineMatrix();
            return new { already = true, matrix };
        }

        int freeSlot = FirstFreeSlot(matrix);
        if (freeSlot < 0)
        {
            // 满员时挑一个非本机的槽位替换；旧界面在这里弹确认框，Web 版改为
            // 返回 errorData 让前端确认后带 allowReplace 重发。
            int replaceSlot = -1;
            for (int i = 1; i < 4 && replaceSlot < 0; i++)
            {
                if (!matrix[i].Equals(local, StringComparison.OrdinalIgnoreCase))
                {
                    replaceSlot = i;
                }
            }

            if (replaceSlot < 0)
            {
                replaceSlot = 0;
            }

            if (!(payload?.Value<bool?>("allowReplace") ?? false))
            {
                throw new WebUiApiException(
                    I18n.T($"布局已满（4 台）。要把 {matrix[replaceSlot]} 替换成 {target} 吗？",
                           $"Layout is full (4 PCs). Replace {matrix[replaceSlot]} with {target}?"),
                    new { code = "layout_full", replaced = matrix[replaceSlot] });
            }

            matrix[replaceSlot] = target;
        }
        else
        {
            matrix[freeSlot] = target;
        }

        MachineStuff.MachineMatrix = matrix;
        Setting.Values.SaveSettings();
        SetPendingConnection(target);
        Common.ReopenSockets(true);
        MachineStuff.SendMachineMatrix();
        return new { already = false, matrix };
    }

    private static void SetPendingConnection(string target)
    {
        pendingTarget = target;
        pendingUntil = DateTime.UtcNow.AddSeconds(12);
    }

    private static object SetPointer(JObject payload)
    {
        if (payload?.Value<bool?>("reset") == true)
        {
            PointerFx.SetScalePercent(150);
            PointerFx.SetColorHex(string.Empty);
            PointerFx.SetOutline(true);
            PointerFx.SetStyle(0);
            return PointerSnapshot();
        }

        foreach (KeyValuePair<string, JToken> pair in payload ?? new JObject())
        {
            switch (pair.Key)
            {
                case "beautify":
                    PointerFx.SetBeautify(pair.Value.Value<bool>());
                    break;
                case "shakeEnlarge":
                    PointerFx.SetShakeEnlarge(pair.Value.Value<bool>());
                    break;
                case "outline":
                    PointerFx.SetOutline(pair.Value.Value<bool>());
                    break;
                case "scalePercent":
                    PointerFx.SetScalePercent(Math.Clamp(pair.Value.Value<int>(), 100, 300));
                    break;
                case "colorHex":
                    PointerFx.SetColorHex(pair.Value.Value<string>() ?? string.Empty);
                    break;
                case "style":
                    PointerFx.SetStyle(Math.Clamp(pair.Value.Value<int>(), 0, 4));
                    break;
            }
        }

        return PointerSnapshot();
    }

    private static object PointerSnapshot()
    {
        return new
        {
            beautify = PointerFx.Beautify,
            scalePercent = PointerFx.ScalePercent,
            colorHex = PointerFx.ColorHex,
            outline = PointerFx.Outline,
            style = PointerFx.Style,
            shakeEnlarge = PointerFx.ShakeEnlarge,
        };
    }

    private static object SetLang(JObject payload)
    {
        string pref = payload?.Value<string>("pref");
        if (pref is "zh" or "en" or "system")
        {
            I18n.Pref = pref;
        }

        return new { pref = I18n.Pref };
    }

    private static object SetTheme(JObject payload)
    {
        string pref = payload?.Value<string>("pref");
        if (pref is "light" or "dark" or "system")
        {
            UiTheme.Pref = pref;
        }

        return new { pref = UiTheme.Pref };
    }

    private static object OpenLogs()
    {
        string path = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            @"Microsoft\PowerToys\MouseWithoutBorders\Logs");
        Directory.CreateDirectory(path);
        Process.Start("explorer.exe", path);
        return null;
    }

    private static object OpenReceiveDirectory()
    {
        try
        {
            Process.Start("explorer.exe", PhoneFileServer.ReceiveDirectory());
            return null;
        }
        catch (Exception ex)
        {
            throw new WebUiApiException(I18n.T($"打开失败：{ex.Message}", $"Open failed: {ex.Message}"));
        }
    }

    private static object OpenLegacySettings()
    {
        // 与旧界面「高级设置」入口一致：打开原生 FrmMatrix。
        if (Common.MatrixForm == null || Common.MatrixForm.IsDisposed)
        {
            Common.MatrixForm = new FrmMatrix();
            Common.MatrixForm.Show();
        }
        else
        {
            Common.MatrixForm.WindowState = FormWindowState.Normal;
            Common.MatrixForm.Activate();
        }

        return null;
    }

    private static object Quit()
    {
        // 与托盘菜单的退出一致；FrmScreen 会拦截 Tag 为空时的 Close()。
        Common.MainForm?.Quit(true, false);
        return null;
    }

    private static string[] NormalizeMatrix(string[] matrix)
    {
        string[] result = new string[4];
        for (int i = 0; i < 4; i++)
        {
            result[i] = matrix != null && i < matrix.Length ? matrix[i] ?? string.Empty : string.Empty;
        }

        return result;
    }

    private static bool MatrixContains(string[] matrix, string name)
    {
        if (string.IsNullOrEmpty(name))
        {
            return false;
        }

        for (int i = 0; i < matrix.Length; i++)
        {
            if ((matrix[i] ?? string.Empty).Trim().Equals(name, StringComparison.OrdinalIgnoreCase))
            {
                return true;
            }
        }

        return false;
    }

    private static int FirstFreeSlot(string[] matrix)
    {
        for (int i = 0; i < matrix.Length; i++)
        {
            if (string.IsNullOrEmpty(matrix[i]))
            {
                return i;
            }
        }

        return -1;
    }
}
