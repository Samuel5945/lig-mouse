// Copyright (c) Microsoft Corporation
// The Microsoft Corporation licenses this file to you under the MIT license.
// See the LICENSE file in the project root for more information.

// <summary>
//     设置界面双语（中文/英文）：T() 取文案，语言偏好存设置目录 ui-lang.txt
//     （system=跟随系统 / zh / en）。切换语言由设置窗体标题栏按钮触发，
//     保存偏好后重建窗体即可生效（ShowSingleton 的惰性重建机制）。
// </summary>

using System;
using System.Globalization;
using System.IO;

namespace MouseWithoutBorders.Class;

internal static class I18n
{
    private const string FileName = "ui-lang.txt";
    private static string pref = Load();

    /// <summary>语言偏好：system（跟随系统，默认）/ zh / en。</summary>
    internal static string Pref
    {
        get => pref;
        set
        {
            pref = value is "zh" or "en" ? value : "system";
            try
            {
                File.WriteAllText(Path.Combine(GetDirectory(), FileName), pref);
            }
            catch
            {
            }
        }
    }

    internal static bool IsEn => pref switch
    {
        "en" => true,
        "zh" => false,
        _ => !IsSystemChinese,
    };

    internal static string T(string zh, string en) => IsEn ? en : zh;

    /// <summary>重读偏好文件（设置窗体每次重建前调用，外部改文件也能生效）。</summary>
    internal static void Reload() => pref = Load();

    private static bool IsSystemChinese =>
        CultureInfo.CurrentUICulture.TwoLetterISOLanguageName == "zh";

    private static string Load()
    {
        try
        {
            string text = File.ReadAllText(Path.Combine(GetDirectory(), FileName)).Trim();
            return text is "zh" or "en" ? text : "system";
        }
        catch
        {
            return "system";
        }
    }

    internal static string GetDirectory() =>
        Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "Microsoft",
            "PowerToys",
            "MouseWithoutBorders");
}
