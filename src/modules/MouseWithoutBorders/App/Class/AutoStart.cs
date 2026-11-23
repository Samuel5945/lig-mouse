// Copyright (c) Microsoft Corporation
// The Microsoft Corporation licenses this file to you under the MIT license.
// See the LICENSE file in the root directory for more information.

// <summary>
//     开机自启：HKCU Run 键（用户级，免管理员）。开关状态存设置目录 autostart.txt
//     （"1"/"0"，默认 0），与 ui-lang.txt 同一套路，不进 settings.json——避免为此
//     改动 Settings.UI.Library 并重编依赖 DLL。注册表值指向单文件版 launcher
//     （launcher 每次启动把自身路径写入 HKCU\Software\MouseWithoutBorders），
//     launcher 路径缺失时退化为主程序 exe。应用每次启动与开关切换都会自愈同步。
// </summary>

using System;
using System.IO;
using System.Windows.Forms;
using Microsoft.Win32;

namespace MouseWithoutBorders.Class;

internal static class AutoStart
{
    private const string FileName = "autostart.txt";
    private const string RunKeyPath = @"Software\Microsoft\Windows\CurrentVersion\Run";
    private const string RunValueName = "MouseWithoutBorders";
    private const string LauncherKeyPath = @"Software\MouseWithoutBorders";
    private const string LauncherPathValueName = "LauncherPath";

    internal static bool Enabled => ReadFlag();

    /// <summary>Run 键当前是否确实指向本程序（供界面显示真实生效状态）。</summary>
    internal static bool IsRegistered
    {
        get
        {
            try
            {
                string command = GetCommand();
                if (string.IsNullOrEmpty(command))
                {
                    return false;
                }

                using (RegistryKey runKey = Registry.CurrentUser.OpenSubKey(RunKeyPath))
                {
                    string existing = runKey?.GetValue(RunValueName) as string;
                    return string.Equals(existing, command, StringComparison.OrdinalIgnoreCase);
                }
            }
            catch
            {
                return false;
            }
        }
    }

    /// <summary>切换开关。返回 false 表示状态没落到磁盘，或 Run 键没能写成期望值。</summary>
    internal static bool SetEnabled(bool value)
    {
        bool saved = true;
        try
        {
            File.WriteAllText(Path.Combine(I18n.GetDirectory(), FileName), value ? "1" : "0");
        }
        catch (Exception ex)
        {
            saved = false;
            Core.Logger.Log("AutoStart: failed to save flag: " + ex.Message);
        }

        EnsureRegistered();

        // 关闭时只要 Run 键没残留就算成功；开启时要求确实写进去了。
        return saved && (Enabled == value) && (!value || IsRegistered);
    }

    /// <summary>让 Run 键与开关状态一致（应用启动与切换开关时调用）。</summary>
    internal static void EnsureRegistered()
    {
        try
        {
            string command = GetCommand();
            using (RegistryKey runKey = Registry.CurrentUser.CreateSubKey(RunKeyPath))
            {
                string existing = runKey?.GetValue(RunValueName) as string;
                if (Enabled)
                {
                    if (string.IsNullOrEmpty(command))
                    {
                        Core.Logger.Log("AutoStart: enabled but no executable path available, skip.");
                        return;
                    }

                    if (existing != command)
                    {
                        runKey.SetValue(RunValueName, command);
                        Core.Logger.Log("AutoStart: registered -> " + command);
                    }
                }
                else if (!string.IsNullOrEmpty(existing))
                {
                    runKey.DeleteValue(RunValueName, false);
                    Core.Logger.Log("AutoStart: unregistered.");
                }
            }
        }
        catch (Exception ex)
        {
            Core.Logger.Log("AutoStart: sync failed: " + ex.Message);
        }
    }

    private static string GetCommand()
    {
        string launcher = GetLauncherPath();
        string exe = launcher ?? Application.ExecutablePath;
        return File.Exists(exe) ? "\"" + exe + "\"" : null;
    }

    /// <summary>launcher 每次启动会写入自身路径；缺失时退化为主程序 exe。</summary>
    private static string GetLauncherPath()
    {
        try
        {
            using (RegistryKey key = Registry.CurrentUser.OpenSubKey(LauncherKeyPath))
            {
                string path = key?.GetValue(LauncherPathValueName) as string;
                return !string.IsNullOrEmpty(path) && File.Exists(path) ? path : null;
            }
        }
        catch
        {
            return null;
        }
    }

    private static bool ReadFlag()
    {
        try
        {
            return File.ReadAllText(Path.Combine(I18n.GetDirectory(), FileName)).Trim() == "1";
        }
        catch
        {
            return false;
        }
    }
}
