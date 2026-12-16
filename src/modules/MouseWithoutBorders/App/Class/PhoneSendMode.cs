// <summary>
//     「手机上发送等同电脑发送」开关：设置目录 phone-send.txt，默认开启（保持原行为）。
//     开启：手机端点「发送」等同电脑按回车，直接提交；
//     关闭：只把文字输入到当前输入框，不提交。
//     手机端「发送」的回车包带 PhoneSendKeyFlag，由 Receiver 按本开关决定注入或吞掉。
// </summary>

using System;
using System.IO;

namespace MouseWithoutBorders.Class;

internal static class PhoneSendMode
{
    // 自定义键盘标志位（与手机端 MwbProtocol.CUSTOM_PHONE_SEND 对应）：
    // 只标记手机「发送」按钮附带的回车，不影响键盘 ⏎ 键和 Shift+Enter 换行。
    internal const int PhoneSendKeyFlag = 0x200;

    private const string FileName = "phone-send.txt";
    private static bool sendEqualsPc = Load();

    /// <summary>true = 手机上发送等同电脑发送（默认）；false = 只发送到输入框。</summary>
    internal static bool SendEqualsPc
    {
        get => sendEqualsPc;
        set
        {
            if (sendEqualsPc == value)
            {
                return;
            }

            sendEqualsPc = value;
            Core.Logger.Log($"PhoneSendMode: sendEqualsPc={value}");
            Save();
        }
    }

    private static bool Load()
    {
        try
        {
            string path = Path.Combine(I18n.GetDirectory(), FileName);
            if (File.Exists(path))
            {
                string text = File.ReadAllText(path).Trim();
                return text is not "0" and not "false" and not "off";
            }
        }
        catch (Exception e)
        {
            Core.Logger.Log("PhoneSendMode load: " + e.Message);
        }

        return true;
    }

    private static void Save()
    {
        try
        {
            File.WriteAllText(Path.Combine(I18n.GetDirectory(), FileName), sendEqualsPc ? "1" : "0");
        }
        catch (Exception e)
        {
            Core.Logger.Log("PhoneSendMode save: " + e.Message);
        }
    }
}