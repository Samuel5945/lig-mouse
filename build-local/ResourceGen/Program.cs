// 临时工具：在本机 net10 运行时下用 PreserializedResourceWriter 重建 .resources。
// 借用 payload 的 apphost + 自包含运行时执行，产物写到 dist/build。
using System;
using System.Collections.Generic;
using System.IO;
using System.Resources.Extensions;
using System.Xml;

internal static class ResourceGen
{
    // 本工具以 dist\tool-run\<apphost>.exe 身份运行，仓库根 = BaseDirectory 上两级。
    private static readonly string RepoRoot = Path.GetFullPath(Path.Combine(AppContext.BaseDirectory, @"..\..\"));
    private static string App => Path.Combine(RepoRoot, "src", "modules", "MouseWithoutBorders", "App");
    private static string OutDir => Path.Combine(RepoRoot, "dist", "build");
    private const string BmType = "System.Drawing.Bitmap, System.Drawing";
    private const string IcoType = "System.Drawing.Icon, System.Drawing";

    private static readonly (string resx, string name)[] Map =
    {
        (@"Form\frmScreen.resx", "MouseWithoutBorders.FrmScreen.resources"),
        (@"Form\frmAbout.resx", "MouseWithoutBorders.FrmAbout.resources"),
        (@"Form\frmMatrix.resx", "MouseWithoutBorders.FrmMatrix.resources"),
        (@"Form\frmMessage.resx", "MouseWithoutBorders.FrmMessage.resources"),
        (@"Form\frmMouseCursor.resx", "MouseWithoutBorders.FrmMouseCursor.resources"),
        (@"Form\frmInputCallback.resx", "MouseWithoutBorders.FrmInputCallback.resources"),
        (@"Control\Machine.resx", "MouseWithoutBorders.Machine.resources"),
        (@"Control\ColorBorderField.resx", "MouseWithoutBorders.ColorBorderField.resources"),
        (@"Control\ImageButton.resx", "MouseWithoutBorders.ImageButton.resources"),
        (@"Control\ImageRadioButton.resx", "MouseWithoutBorders.ImageRadioButton.resources"),
        (@"Form\Settings\SettingsForm.resx", "MouseWithoutBorders.SettingsForm.resources"),
        (@"Form\Settings\SettingsFormPage.resx", "MouseWithoutBorders.SettingsFormPage.resources"),
        (@"Form\Settings\SetupPage1.resx", "MouseWithoutBorders.SetupPage1.resources"),
        (@"Form\Settings\SetupPage2a.resx", "MouseWithoutBorders.SetupPage2a.resources"),
        (@"Form\Settings\SetupPage2aa.resx", "MouseWithoutBorders.SetupPage2aa.resources"),
        (@"Form\Settings\SetupPage2ab.resx", "MouseWithoutBorders.SetupPage2ab.resources"),
        (@"Form\Settings\SetupPage2b.resx", "MouseWithoutBorders.SetupPage2b.resources"),
        (@"Form\Settings\SetupPage3a.resx", "MouseWithoutBorders.SetupPage3a.resources"),
        (@"Form\Settings\SetupPage4.resx", "MouseWithoutBorders.SetupPage4.resources"),
        (@"Form\Settings\SetupPage5.resx", "MouseWithoutBorders.SetupPage5.resources"),
        (@"Properties\Images.resx", "MouseWithoutBorders.Properties.Images.resources"),
        (@"Assets\CursorThemes.resx", "MouseWithoutBorders.CursorThemes.resources"),
    };

    private static readonly (string resx, string name)[] HelperMap =
    {
        (@"Helper\FormDot.resx", "MouseWithoutBorders.FormDot.resources"),
        (@"Helper\FormHelper.resx", "MouseWithoutBorders.FormHelper.resources"),
    };

    private static int Main()
    {
        foreach (var m in Map)
        {
            Emit(Path.Combine(App, m.resx), Path.Combine(OutDir, m.name));
        }

        // Helper 单独重编时用：放子目录，避免被 mkresrsp.ps1 混进主程序资源
        string helperOut = Path.Combine(OutDir, "helper");
        Directory.CreateDirectory(helperOut);
        foreach (var m in HelperMap)
        {
            Emit(Path.Combine(App, m.resx), Path.Combine(helperOut, m.name));
        }

        return 0;
    }

    private static void Emit(string resxPath, string outPath)
    {
        string nameForLog = Path.GetFileName(outPath);
        var xml = new XmlDocument();
        xml.Load(resxPath);
        using (var fs = File.Create(outPath))
        using (var w = new PreserializedResourceWriter(fs))
        {
            int count = 0;
            foreach (XmlNode node in xml.DocumentElement.SelectNodes("data"))
            {
                string name = node.Attributes["name"].Value;
                string type = node.Attributes["type"]?.Value ?? string.Empty;
                string mime = node.Attributes["mimetype"]?.Value ?? string.Empty;
                string value = node.SelectSingleNode("value").InnerText;
                try
                {
                    if (type.StartsWith("System.Resources.ResXFileRef", StringComparison.Ordinal))
                    {
                        string rel = value.Split(';')[0].Trim();
                        string filePath = Path.Combine(Path.GetDirectoryName(resxPath), rel);
                        byte[] bytes = File.ReadAllBytes(filePath);
                        if (filePath.EndsWith(".ico", StringComparison.OrdinalIgnoreCase))
                        {
                            w.AddTypeConverterResource(name, bytes, IcoType);
                        }
                        else if (filePath.EndsWith(".cur", StringComparison.OrdinalIgnoreCase)
                                 || filePath.EndsWith(".ani", StringComparison.OrdinalIgnoreCase))
                        {
                            // 光标文件按原始字节存，运行时自己解出来写盘再 LoadCursorFromFile。
                            w.AddResource(name, bytes);
                        }
                        else
                        {
                            w.AddTypeConverterResource(name, bytes, BmType);
                        }
                    }
                    else if (mime == "application/x-microsoft.net.object.bytearray.base64")
                    {
                        byte[] bytes = Convert.FromBase64String(value);
                        if (type.StartsWith("System.Drawing.Icon", StringComparison.Ordinal))
                        {
                            w.AddTypeConverterResource(name, bytes, IcoType);
                        }
                        else if (type.StartsWith("System.Drawing.Bitmap", StringComparison.Ordinal))
                        {
                            w.AddTypeConverterResource(name, bytes, BmType);
                        }
                        else
                        {
                            w.AddResource(name, bytes);
                        }
                    }
                    else if (mime == "application/x-microsoft.net.object.binary.base64")
                    {
                        // 代码从不读取这些二进制条目（GetObject 只有 5 处，全是 Icon/Image，
                        // 且都是 bytearray/FileRef 形式），net10 又没有 BinaryFormatter，直接跳过。
                        Console.WriteLine("skip binary: " + nameForLog + " :: " + name);
                    }
                    else
                    {
                        w.AddResource(name, value);
                    }

                    count++;
                }
                catch (Exception ex)
                {
                    Console.WriteLine("ERROR " + nameForLog + " :: " + name + " : " + ex.Message);
                }
            }

            w.Generate();
            Console.WriteLine(nameForLog + ": " + count + " entries");
        }
    }
}
