// Copyright (c) Microsoft Corporation
// The Microsoft Corporation licenses this file to you under the MIT license.
// See the LICENSE file in the project root for more information.

// <summary>
//     手机端名单：记录哪些机器名是手机/平板端。设置目录 phones.txt 每行一个名字，
//     与 autostart.txt / pointer.txt 同一套路，不进 settings.json。
//     协议里没有「这是手机」的标记，只有一条可靠特征：手机端只发定向心跳
//     （Des 指向本机），电脑端的心跳/Hello/Awake 一律是 ID.ALL 广播。
//     MachineStuff.AddToMachinePool 据此登记；布局（机器矩阵）的各条写入路径再按
//     名单过滤——手机不占电脑位置。
// </summary>

using System;
using System.Collections.Generic;
using System.IO;

namespace MouseWithoutBorders.Class;

internal static class PhoneRegistry
{
    private const string FileName = "phones.txt";
    private static readonly object gate = new();
    private static HashSet<string> names;

    // 运行时手机被控节点名单（用户在某台手机上开启「加入矩阵被控」时，心跳带 NODE 标记且 Des=ID.ALL）。
    // 只存内存、不落盘：重启后手机重连即心跳恢复标记；不占 phones.txt，布局里的手机槽位可以持久保留。
    private static HashSet<string> nodeNames;

    internal static bool IsPhone(string name)
    {
        if (string.IsNullOrWhiteSpace(name))
        {
            return false;
        }

        lock (gate)
        {
            return EnsureLoaded().Contains(name.Trim());
        }
    }

    internal static bool IsNodePhone(string name)
    {
        if (string.IsNullOrWhiteSpace(name))
        {
            return false;
        }

        lock (gate)
        {
            _ = EnsureLoaded();
            return nodeNames.Contains(name.Trim());
        }
    }

    /// <summary>标记为被控矩阵节点手机。返回 true 表示本次是新标记（用于只做一次自动补位）。</summary>
    internal static bool MarkNodePhone(string name)
    {
        if (string.IsNullOrWhiteSpace(name))
        {
            return false;
        }

        lock (gate)
        {
            _ = EnsureLoaded();
            return nodeNames.Add(name.Trim());
        }
    }

    internal static void UnmarkNodePhone(string name)
    {
        if (string.IsNullOrWhiteSpace(name))
        {
            return;
        }

        lock (gate)
        {
            _ = EnsureLoaded();
            _ = nodeNames.Remove(name.Trim());
        }
    }

    /// <summary>登记为手机。返回 true 表示名单有变化（已落盘）。</summary>
    internal static bool Register(string name)
    {
        if (string.IsNullOrWhiteSpace(name))
        {
            return false;
        }

        lock (gate)
        {
            if (EnsureLoaded().Add(name.Trim()))
            {
                Save();
                _ = nodeNames.Remove(name.Trim());
                return true;
            }
        }

        return false;
    }

    /// <summary>取消登记（已登记的名字后来像电脑一样广播时更正）。返回 true 表示名单有变化（已落盘）。</summary>
    internal static bool Unregister(string name)
    {
        if (string.IsNullOrWhiteSpace(name))
        {
            return false;
        }

        lock (gate)
        {
            if (EnsureLoaded().Remove(name.Trim()))
            {
                Save();
                return true;
            }
        }

        return false;
    }

    private static HashSet<string> EnsureLoaded()
    {
        if (names != null)
        {
            return names;
        }

        names = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        nodeNames = new HashSet<string>(StringComparer.OrdinalIgnoreCase);

        try
        {
            string path = Path.Combine(I18n.GetDirectory(), FileName);
            if (File.Exists(path))
            {
                foreach (string line in File.ReadAllLines(path))
                {
                    string name = line.Trim();
                    if (name.Length > 0)
                    {
                        _ = names.Add(name);
                    }
                }
            }
        }
        catch (Exception e)
        {
            Core.Logger.Log("PhoneRegistry load: " + e.Message);
        }

        return names;
    }

    // 调用方需持有 gate。
    private static void Save()
    {
        try
        {
            File.WriteAllLines(Path.Combine(I18n.GetDirectory(), FileName), names);
        }
        catch (Exception e)
        {
            Core.Logger.Log("PhoneRegistry save: " + e.Message);
        }
    }
}
