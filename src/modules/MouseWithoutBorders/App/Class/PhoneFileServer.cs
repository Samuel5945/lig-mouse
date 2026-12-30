// Copyright (c) Microsoft Corporation
// The Microsoft Corporation licenses this file to you under the MIT license.
// See the LICENSE file in the project root for more information.

// <summary>
//     手机端附件直传服务（局域网）。手机通过 TCP {TcpPort+3} 发送：
//     "MWBF" + int(nameLen) + UTF-8 文件名 + long(字节数) + 原始字节流。
//     文件保存到 下载\无界鼠标手机端\；图片额外复制到剪贴板（Ctrl+V 即粘贴）。
// </summary>

using System;
using System.Drawing;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Threading;

using MouseWithoutBorders.Core;

namespace MouseWithoutBorders.Class;

internal static class PhoneFileServer
{
    private const string Magic = "MWBF";
    private const long MaxFileSize = 4L * 1024 * 1024 * 1024; // 4GB
    // 图片超过该大小不走剪贴板（大位图会拖垮粘贴），改落盘+路径注入
    private const long ImageClipboardLimit = 8L * 1024 * 1024;

    private static TcpListener listener;
    private static System.Threading.Thread thread;
    private static int runningPort;
    private static volatile bool stopRequested;

    internal static void Start(int port)
    {
        if (runningPort == port && thread?.IsAlive == true)
        {
            return;
        }

        Stop();

        stopRequested = false;
        runningPort = port;
        thread = new System.Threading.Thread(() => Run(port))
        {
            IsBackground = true,
            Name = "PhoneFileServer",
        };
        thread.Start();
    }

    internal static void Stop()
    {
        stopRequested = true;
        try
        {
            listener?.Stop();
        }
        catch
        {
        }

        runningPort = 0;
    }

    private static void Run(int port)
    {
        try
        {
            listener = new TcpListener(IPAddress.Any, port);
            listener.Start();
            Logger.Log($"Phone file server listening on TCP {port}.");
        }
        catch (Exception e)
        {
            Logger.Log($"Phone file server failed to start on TCP {port}: {e.Message}");
            listener = null;
            return;
        }

        while (!stopRequested)
        {
            Socket s;
            try
            {
                s = listener.AcceptSocket();
            }
            catch (ObjectDisposedException)
            {
                break;
            }
            catch (SocketException se)
            {
                if (stopRequested)
                {
                    break;
                }

                Logger.Log($"Phone file accept: {se.Message}.");
                System.Threading.Thread.Sleep(200);
                continue;
            }

            _ = ThreadPool.QueueUserWorkItem(_ =>
            {
                try
                {
                    HandleClient(s);
                }
                catch (Exception e)
                {
                    Logger.Log($"Phone file handle: {e.Message}.");
                }
            });
        }
    }

    /// <summary>附件接收目录（不存在则创建），设置界面「打开接收目录」也用它。</summary>
    internal static string ReceiveDirectory() =>
        Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.UserProfile),
            "Downloads",
            "无界鼠标手机端");

    private static void HandleClient(Socket s)
    {
        try
        {
            s.ReceiveTimeout = 30000;
            s.SendTimeout = 30000;
            using NetworkStream stream = new(s);

            string magic = Encoding.ASCII.GetString(ReadExactly(stream, Magic.Length));
            if (magic != Magic)
            {
                return;
            }

            int nameLen = ReadInt32(stream);
            if (nameLen <= 0 || nameLen > 260)
            {
                return;
            }

            string fileName = SanitizeFileName(Encoding.UTF8.GetString(ReadExactly(stream, nameLen)));
            long size = ReadInt64(stream);
            if (size <= 0 || size > MaxFileSize)
            {
                Common.ShowToolTip(I18n.T($"手机传来的文件超出大小上限（{size} 字节）。", $"File from the phone exceeds the size limit ({size} bytes)."), 3000);
                return;
            }

            string dir = ReceiveDirectory();
            _ = Directory.CreateDirectory(dir);
            string path = UniquePath(Path.Combine(dir, fileName));

            // 先写入临时文件，收满 size 字节后再改成正式文件名。
            // 传输中断（手机断网、连接被掐）时，把半截临时文件删掉，不在接收目录留下残缺文件。
            string partPath = path + "." + Guid.NewGuid().ToString("N") + ".part";
            try
            {
                using (FileStream fs = File.Create(partPath))
                {
                    CopyExactly(stream, fs, size);
                }

                File.Move(partPath, path);
            }
            catch
            {
                try
                {
                    File.Delete(partPath);
                }
                catch
                {
                }

                throw;
            }

            Logger.Log($"Phone file received: {path} ({size} bytes).");
            bool isImage = IsImage(Path.GetExtension(fileName));
            // 小图：剪贴板 + 自动粘贴；大图（>8MB）：仅落盘，由手机端注入路径
            bool useClipboard = isImage && size <= ImageClipboardLimit;
            if (useClipboard)
            {
                TrySetClipboardImage(path);
                // 自动粘贴进当前焦点窗口：聊天框/文档里直接出现图片，无需手动 Ctrl+V
                System.Threading.Thread.Sleep(300);
                PasteToFocusedWindow();
            }

            Common.ShowToolTip(
                isImage
                    ? (useClipboard
                        ? I18n.T($"已收到安卓设备传来的 {fileName}（{path}），图片已放入剪贴板，Ctrl+V 即可粘贴。", $"Received {fileName} ({path}) from the Android device. The image is on the clipboard — press Ctrl+V to paste.")
                        : I18n.T($"已收到安卓设备传来的 {fileName}（{path}）。图片较大未入剪贴板。", $"Received {fileName} ({path}) from the Android device. The image is too large for the clipboard."))
                    : I18n.T($"已收到安卓设备传来的 {fileName}（{path}）。", $"Received {fileName} ({path}) from the Android device."),
                4000);
        }
        finally
        {
            try
            {
                s.Close();
            }
            catch
            {
            }
        }
    }

    private static bool IsImage(string ext) => ext.ToLowerInvariant() is ".jpg" or ".jpeg" or ".png" or ".gif" or ".webp" or ".bmp";

    /// <summary>向当前焦点窗口模拟 Ctrl+V（与 PC 间控制同一个注入通道）。</summary>
    private static void PasteToFocusedWindow()
    {
        const int vkControl = 0x11;
        const int vkV = 0x56;
        const int llkhfUp = (int)WM.LLKHF.UP;

        InputSimulation.SendKey(new KEYBDDATA { wVk = vkControl, dwFlags = 0 });
        InputSimulation.SendKey(new KEYBDDATA { wVk = vkV, dwFlags = 0 });
        InputSimulation.SendKey(new KEYBDDATA { wVk = vkV, dwFlags = llkhfUp });
        InputSimulation.SendKey(new KEYBDDATA { wVk = vkControl, dwFlags = llkhfUp });
        Logger.Log("Phone file: paste (Ctrl+V) sent to focused window.");
    }

    private static string SanitizeFileName(string name)
    {
        foreach (char c in Path.GetInvalidFileNameChars())
        {
            name = name.Replace(c, '_');
        }

        return string.IsNullOrWhiteSpace(name) ? $"附件_{DateTime.Now:yyyyMMdd_HHmmss}" : name;
    }

    private static string UniquePath(string path)
    {
        if (!File.Exists(path))
        {
            return path;
        }

        string dir = Path.GetDirectoryName(path) ?? string.Empty;
        string stem = Path.GetFileNameWithoutExtension(path);
        string ext = Path.GetExtension(path);
        for (int i = 1; ; i++)
        {
            string candidate = Path.Combine(dir, $"{stem}({i}){ext}");
            if (!File.Exists(candidate))
            {
                return candidate;
            }
        }
    }

    private static void TrySetClipboardImage(string path)
    {
        var t = new System.Threading.Thread(() =>
        {
            try
            {
                using Bitmap bmp = new(path);
                System.Windows.Forms.Clipboard.SetImage(bmp);
                Logger.Log($"Phone file: clipboard image set from {path}.");
            }
            catch (Exception e)
            {
                Logger.Log($"Phone file: clipboard image failed: {e.Message}");
            }
        });
        t.SetApartmentState(System.Threading.ApartmentState.STA);
        t.Start();
        _ = t.Join(5000);
    }

    private static byte[] ReadExactly(NetworkStream stream, int count)
    {
        byte[] buf = new byte[count];
        int off = 0;
        while (off < count)
        {
            int n = stream.Read(buf, off, count - off);
            if (n <= 0)
            {
                throw new IOException("Unexpected end of file stream.");
            }

            off += n;
        }

        return buf;
    }

    private static int ReadInt32(NetworkStream stream) => BitConverter.ToInt32(ReadExactly(stream, 4), 0);

    private static long ReadInt64(NetworkStream stream) => BitConverter.ToInt64(ReadExactly(stream, 8), 0);

    private static void CopyExactly(NetworkStream src, FileStream dst, long count)
    {
        byte[] buf = new byte[64 * 1024];
        long copied = 0;
        while (copied < count)
        {
            int n = src.Read(buf, 0, (int)Math.Min(buf.Length, count - copied));
            if (n <= 0)
            {
                throw new IOException("Unexpected end of file stream.");
            }

            dst.Write(buf, 0, n);
            copied += n;
        }

        dst.Flush();
    }
}
