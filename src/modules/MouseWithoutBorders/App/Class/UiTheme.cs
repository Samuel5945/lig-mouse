// <summary>
//     设置界面主题偏好（中文注释沿用 I18n 模式）：system（跟随 Windows）/ light / dark，
//     存设置目录 ui-theme.txt。读写由 WebUiApi 的 theme.set / state 透传给前端，
//     前端用 html[data-theme] + CSS color-scheme 强制浅色或深色。
// </summary>

using System;
using System.IO;

namespace MouseWithoutBorders.Class;

internal static class UiTheme
{
    private const string FileName = "ui-theme.txt";
    private static string pref = Load();

    /// <summary>主题偏好：system（跟随 Windows，默认）/ light / dark。</summary>
    internal static string Pref
    {
        get => pref;
        set
        {
            pref = value is "light" or "dark" ? value : "system";
            try
            {
                File.WriteAllText(Path.Combine(GetDirectory(), FileName), pref);
            }
            catch
            {
            }
        }
    }

    /// <summary>重读偏好文件（设置窗每次重建前调用，外部改文件也能生效）。</summary>
    internal static void Reload() => pref = Load();

    private static string Load()
    {
        try
        {
            string text = File.ReadAllText(Path.Combine(GetDirectory(), FileName)).Trim();
            return text is "light" or "dark" ? text : "system";
        }
        catch
        {
            return "system";
        }
    }

    private static string GetDirectory() =>
        Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "Microsoft",
            "PowerToys",
            "MouseWithoutBorders");
}
