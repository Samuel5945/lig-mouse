using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.IO.Compression;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Threading;
using System.Windows.Forms;

internal static class Launcher
{
    private const string PayloadResource = "payload.zip";
    // 对外版本号：日志、更新检查拿它跟官网清单比。安装判定仍然只看 payload 内容哈希。
    internal const string AppVersion = "0.1";
    // 仅作日志展示的构建标签；安装判定已改为 payload 内容哈希（PayloadHash），两机出包不再需要协调版本号。
    private const string PayloadVersion = "2026.12.13.1";
    private const string MainExe = "PowerToys.MouseWithoutBorders.exe";
    private const string MainProcessName = "PowerToys.MouseWithoutBorders";
    private const int WM_SHOW_SETTINGS_FORM = 0x406;

    private static readonly string BaseDir = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
        "Programs",
        "MouseWithoutBorders");

    private static string AppDir
    {
        get { return Path.Combine(BaseDir, "app"); }
    }

    private static string appDirOverride;

    private static string ResolvedAppDir
    {
        get { return appDirOverride ?? AppDir; }
    }

    private static string LogFile
    {
        get { return Path.Combine(BaseDir, "launcher.log"); }
    }

    private static void Log(string message)
    {
        try
        {
            Directory.CreateDirectory(BaseDir);
            File.AppendAllText(
                LogFile,
                DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss") + "  " + message + Environment.NewLine);
        }
        catch
        {
        }
    }

    // 把 launcher 自身路径写进 HKCU\Software\MouseWithoutBorders，供主程序
    // 的"开机自启"引用（Run 键指向 launcher，升级重解压后才启动新载荷）。
    private static void RegisterLauncherPath()
    {
        try
        {
            string exePath = Assembly.GetExecutingAssembly().Location;
            if (string.IsNullOrEmpty(exePath))
            {
                Log("register launcher path skipped: no assembly location");
                return;
            }

            using (Microsoft.Win32.RegistryKey key = Microsoft.Win32.Registry.CurrentUser.CreateSubKey("Software\\MouseWithoutBorders"))
            {
                key.SetValue("LauncherPath", exePath);
            }

            Log("launcher path registered: " + exePath);
        }
        catch (Exception ex)
        {
            Log("register launcher path failed: " + ex.Message);
        }
    }

    [STAThread]
    private static void Main()
    {
        Log("launcher start, payload v" + PayloadVersion + " sha256=" + PayloadHash.Substring(0, 12));
        Log("os=" + Environment.OSVersion.VersionString + " x64os=" + Environment.Is64BitOperatingSystem + " clr=" + Environment.Version);
        Log("base=" + BaseDir);
        RegisterLauncherPath();

        if (!Environment.Is64BitOperatingSystem)
        {
            MessageBox.Show(
                "这个版本是 64 位的，需要在 64 位 Windows 上运行。",
                "无界鼠标",
                MessageBoxButtons.OK,
                MessageBoxIcon.Error);
            return;
        }

        using (var mutex = new Mutex(false, "MouseWithoutBorders.SingleExe.Launcher"))
        {
            bool owned;
            try
            {
                owned = mutex.WaitOne(TimeSpan.FromSeconds(30), false);
            }
            catch (AbandonedMutexException)
            {
                owned = true;
            }

            if (!owned)
            {
                return;
            }

            try
            {
                Exception failure = null;
                Log("ready=" + IsReady());
                if (!IsReady())
                {
                    failure = ExtractWithSplash();
                }

                if (failure != null)
                {
                    Log("extract failed: " + failure);
                    MessageBox.Show(
                        "首次启动需要把内置的运行文件解压到本机，这一步失败了：\r\n\r\n" + failure.Message
                        + "\r\n\r\n详细信息已写入日志：\r\n" + LogFile,
                        "无界鼠标",
                        MessageBoxButtons.OK,
                        MessageBoxIcon.Error);
                    return;
                }

                CleanupOldVersions();
                CreateShortcuts();

                // 更新检查挂在启动流程的公共段：不管是新装、还是「已有实例在跑 → 只唤出设置界面」，
                // 都会顺手问一次服务器。后台线程，失败只写日志，绝不挡启动。
                StartUpdateCheck();

                // 主程序是常驻后台的设计。已有一个实例在跑时，双击 exe 的正确反应是
                // 唤出它的设置界面，而不是再起一个进程（第二个实例会自己退出）。
                if (IsMainRunning())
                {
                    int woken = WakeRunningInstance();
                    Log("main already running, woke settings UI via " + woken + " window(s)");
                    if (woken > 0)
                    {
                        return;
                    }

                    // 一个窗口都没找到（实例可能正在启动中），照常启动兜底，
                    // 第二个实例会自行退出，下面会对这种情况静默处理。
                }

                Log("starting main from " + ResolvedAppDir);
                Process child = StartMain();
                if (child != null)
                {
                    try
                    {
                        if (child.WaitForExit(4000))
                        {
                            int code = child.ExitCode;
                            if (code == 0 && IsMainRunning())
                            {
                                // 第二个实例发现已有实例后以退出码 0 结束是正常行为，不是故障。
                                Log("child exited cleanly as second instance, main is running");
                            }
                            else
                            {
                                Log("child exited early, code=" + code);
                                MessageBox.Show(
                                    "主程序启动后立刻退出了（退出代码 " + code + "）。\r\n\r\n"
                                    + "常见原因：系统缺少运行组件、被杀毒软件拦截、或程序文件不完整。\r\n"
                                    + "详细信息已写入日志：\r\n" + LogFile,
                                    "无界鼠标",
                                    MessageBoxButtons.OK,
                                    MessageBoxIcon.Error);
                            }
                        }
                        else
                        {
                            Log("child is running");
                        }
                    }
                    catch (Exception ex)
                    {
                        Log("child monitor failed: " + ex.Message);
                    }
                }
            }
            catch (Exception ex)
            {
                Log("fatal: " + ex);
                MessageBox.Show(
                    "启动失败：\r\n\r\n" + ex.Message + "\r\n\r\n详细信息已写入日志：\r\n" + LogFile,
                    "无界鼠标",
                    MessageBoxButtons.OK,
                    MessageBoxIcon.Error);
            }
            finally
            {
                mutex.ReleaseMutex();
            }
        }
    }

    // 内嵌 payload.zip 的 SHA256（小写十六进制）。作为安装标记：
    // 内容变了必然不匹配 → 自动重解压；没变 → 秒启动。无需手工 bump 版本号。
    private static string PayloadHash
    {
        get
        {
            if (payloadHash == null)
            {
                using (Stream stream = Assembly.GetExecutingAssembly().GetManifestResourceStream(PayloadResource))
                {
                    if (stream == null)
                    {
                        // 与 Extract() 的友好报错呼应：标记永不匹配，重解压时给出提示。
                        payloadHash = "missing-payload";
                    }
                    else
                    {
                        using (var sha = new System.Security.Cryptography.SHA256Managed())
                        {
                            payloadHash = BitConverter.ToString(sha.ComputeHash(stream)).Replace("-", string.Empty).ToLowerInvariant();
                        }
                    }
                }
            }

            return payloadHash;
        }
    }

    private static string payloadHash;

    private static bool IsReady()
    {
        string marker = Path.Combine(AppDir, ".ready");
        return File.Exists(marker)
            && File.ReadAllText(marker).Trim() == PayloadHash
            && File.Exists(Path.Combine(AppDir, MainExe));
    }

    // 解压安装或日常启动时建立开始菜单与桌面快捷方式（已存在则跳过）。
    // 指向安装目录里的主程序：payload 升级重解压不影响快捷方式有效性。
    private static void CreateShortcuts()
    {
        string target = Path.Combine(ResolvedAppDir, MainExe);
        if (!File.Exists(target))
        {
            return;
        }

        string[] dirs =
        {
            Environment.GetFolderPath(Environment.SpecialFolder.Programs),
            Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory),
        };

        foreach (string dir in dirs)
        {
            try
            {
                if (string.IsNullOrEmpty(dir))
                {
                    continue;
                }

                string link = Path.Combine(dir, "无界鼠标.lnk");
                if (File.Exists(link))
                {
                    continue;
                }

                object shell = Activator.CreateInstance(Type.GetTypeFromProgID("WScript.Shell"));
                object shortcut = shell.GetType().InvokeMember(
                    "CreateShortcut",
                    System.Reflection.BindingFlags.InvokeMethod,
                    null,
                    shell,
                    new object[] { link });
                SetShortcutProperty(shortcut, "TargetPath", target);
                SetShortcutProperty(shortcut, "WorkingDirectory", ResolvedAppDir);
                SetShortcutProperty(shortcut, "IconLocation", target + ",0");
                SetShortcutProperty(shortcut, "Description", "无界鼠标（Mouse Without Borders 独立版）");
                shortcut.GetType().InvokeMember(
                    "Save",
                    System.Reflection.BindingFlags.InvokeMethod,
                    null,
                    shortcut,
                    null);
                Log("shortcut created: " + link);
            }
            catch (Exception ex)
            {
                Log("shortcut failed: " + ex.Message);
            }
        }
    }

    private static void SetShortcutProperty(object shortcut, string name, object value)
    {
        shortcut.GetType().InvokeMember(
            name,
            System.Reflection.BindingFlags.SetProperty,
            null,
            shortcut,
            new object[] { value });
    }

    private static bool IsMainRunning()
    {
        try
        {
            return Process.GetProcessesByName(MainProcessName).Length > 0;
        }
        catch
        {
            return false;
        }
    }

    private delegate bool EnumWindowsProc(IntPtr hWnd, IntPtr lParam);

    [DllImport("user32.dll")]
    private static extern bool EnumWindows(EnumWindowsProc lpEnumFunc, IntPtr lParam);

    [DllImport("user32.dll")]
    private static extern uint GetWindowThreadProcessId(IntPtr hWnd, out uint processId);

    [DllImport("user32.dll")]
    private static extern bool PostMessage(IntPtr hWnd, int msg, IntPtr wParam, IntPtr lParam);

    // 通知已运行实例弹出设置界面：给它的所有顶层窗口投 WM_SHOW_SETTINGS_FORM，
    // 主窗口的 WndProc 收到后会调 MachineStuff.ShowMachineMatrix()，其余窗口忽略。
    private static int WakeRunningInstance()
    {
        int[] pids = GetMainProcessIds();
        if (pids.Length == 0)
        {
            return 0;
        }

        int posted = 0;
        EnumWindows(
            (hWnd, lParam) =>
            {
                uint windowPid;
                GetWindowThreadProcessId(hWnd, out windowPid);
                foreach (int pid in pids)
                {
                    if (windowPid == (uint)pid)
                    {
                        if (PostMessage(hWnd, WM_SHOW_SETTINGS_FORM, IntPtr.Zero, IntPtr.Zero))
                        {
                            posted++;
                        }

                        break;
                    }
                }

                return true;
            },
            IntPtr.Zero);
        return posted;
    }

    private static int[] GetMainProcessIds()
    {
        List<int> ids = new List<int>();
        try
        {
            foreach (Process process in Process.GetProcessesByName(MainProcessName))
            {
                ids.Add(process.Id);
                process.Dispose();
            }
        }
        catch
        {
        }

        return ids.ToArray();
    }

    // ---- 自动检查更新 ----------------------------------------------------
    // 清单跟官网共用一份（ligdesign.win/mouse-update.json），发版只改清单。
    // 检查在后台线程做，失败只写日志：没网、被墙、清单 404 都不影响启动。
    private const string SettingsKeyName = "Software\\MouseWithoutBorders";
    private const string SettingCheckedAt = "UpdateCheckedAt";
    private const string SettingSkipped = "UpdateSkippedVersion";
    private static readonly long UpdateIntervalTicks = TimeSpan.TicksPerHour * 12;

    private static void StartUpdateCheck()
    {
        if (Environment.GetEnvironmentVariable("MWB_NO_UPDATE_CHECK") == "1")
        {
            Log("update check disabled by env");
            return;
        }

        try
        {
            // 前台线程：启动器自身的 Main 会因为「已有实例在跑」提前 return，
            // 后台线程会跟着进程一起死，检查永远跑不完。前台线程让进程留到检查结束
            // （本地清单通常几十毫秒，最坏也就 HTTP 超时那 8 秒，界面上没有任何等待感）。
            var thread = new Thread(CheckForUpdates) { IsBackground = false };
            thread.SetApartmentState(ApartmentState.STA);
            thread.Start();
        }
        catch (Exception ex)
        {
            Log("update check start failed: " + ex.Message);
        }
    }

    private static void CheckForUpdates()
    {
        try
        {
            if (!ShouldCheckNow())
            {
                Log("update check skipped, checked less than 12h ago");
                return;
            }

            string url = UpdateCheck.ResolveManifestUrl();
            RemoteRelease remote = UpdateCheck.Fetch(url, 8000);
            MarkChecked();
            Log("update check ok: remote=" + remote.Version + " local=" + AppVersion + " url=" + url);

            if (UpdateCheck.Compare(remote.Version, AppVersion) <= 0)
            {
                return;
            }

            if (string.Equals(remote.Version, ReadSetting(SettingSkipped), StringComparison.OrdinalIgnoreCase))
            {
                Log("update " + remote.Version + " skipped by user");
                return;
            }

            PromptUpdate(remote);
        }
        catch (Exception ex)
        {
            // 常见于没网、DNS 失败、清单还没部署（软 404 回来一段 HTML）。
            Log("update check failed: " + ex.Message);
        }
    }

    private static bool ShouldCheckNow()
    {
        string last = ReadSetting(SettingCheckedAt);
        long ticks;
        if (string.IsNullOrEmpty(last) || !long.TryParse(last, out ticks))
        {
            return true;
        }

        return DateTime.UtcNow.Ticks - ticks >= UpdateIntervalTicks;
    }

    private static void MarkChecked()
    {
        WriteSetting(SettingCheckedAt, DateTime.UtcNow.Ticks.ToString());
    }

    private static void PromptUpdate(RemoteRelease remote)
    {
        using (var form = new UpdateForm(AppVersion, remote))
        {
            DialogResult result = form.ShowDialog();
            if (result == DialogResult.OK && form.SkipRequested)
            {
                WriteSetting(SettingSkipped, remote.Version);
                Log("update " + remote.Version + " will be skipped from now on");
                return;
            }

            if (result == DialogResult.OK && form.DownloadRequested)
            {
                string target = string.IsNullOrEmpty(remote.PageUrl) ? UpdateCheck.FallbackPageUrl : remote.PageUrl;
                Log("opening update page " + target);
                try
                {
                    Process.Start(new ProcessStartInfo { FileName = target, UseShellExecute = true });
                }
                catch (Exception ex)
                {
                    Log("open update page failed: " + ex.Message);
                    MessageBox.Show(
                        "更新页面没能打开，可以手动访问：\r\n" + target,
                        "无界鼠标",
                        MessageBoxButtons.OK,
                        MessageBoxIcon.Warning);
                }
            }
        }
    }

    private static string ReadSetting(string name)
    {
        try
        {
            using (Microsoft.Win32.RegistryKey key = Microsoft.Win32.Registry.CurrentUser.OpenSubKey(SettingsKeyName))
            {
                if (key == null)
                {
                    return string.Empty;
                }

                return Convert.ToString(key.GetValue(name, string.Empty));
            }
        }
        catch
        {
            return string.Empty;
        }
    }

    private static void WriteSetting(string name, string value)
    {
        try
        {
            using (Microsoft.Win32.RegistryKey key = Microsoft.Win32.Registry.CurrentUser.CreateSubKey(SettingsKeyName))
            {
                if (key != null)
                {
                    key.SetValue(name, value);
                }
            }
        }
        catch (Exception ex)
        {
            Log("write setting " + name + " failed: " + ex.Message);
        }
    }

    private static Exception ExtractWithSplash()
    {
        Exception error = null;
        var finished = new ManualResetEvent(false);

        var splash = new SplashForm();
        var timer = new System.Windows.Forms.Timer { Interval = 250 };
        timer.Tick += (s, e) =>
        {
            if (finished.WaitOne(0))
            {
                timer.Stop();
                splash.Close();
            }
        };

        var worker = new Thread(() =>
        {
            try
            {
                Extract();
            }
            catch (Exception ex)
            {
                error = ex;
            }
            finally
            {
                finished.Set();
            }
        });
        worker.IsBackground = true;
        worker.Start();

        timer.Start();
        Application.Run(splash);
        finished.WaitOne();
        return error;
    }

    private static void Extract()
    {
        Directory.CreateDirectory(BaseDir);
        TryStopRunning();

        string temp = Path.Combine(BaseDir, ".extract-tmp");
        if (Directory.Exists(temp))
        {
            Directory.Delete(temp, true);
        }

        Directory.CreateDirectory(temp);

        using (Stream stream = Assembly.GetExecutingAssembly().GetManifestResourceStream(PayloadResource))
        {
            if (stream == null)
            {
                throw new InvalidOperationException("内置运行文件丢失，请重新下载完整的单文件版。");
            }

            using (var archive = new ZipArchive(stream, ZipArchiveMode.Read))
            {
                foreach (ZipArchiveEntry entry in archive.Entries)
                {
                    string destination = Path.GetFullPath(Path.Combine(temp, entry.FullName));
                    if (!destination.StartsWith(Path.GetFullPath(temp), StringComparison.OrdinalIgnoreCase))
                    {
                        continue;
                    }

                    if (string.IsNullOrEmpty(entry.Name))
                    {
                        Directory.CreateDirectory(destination);
                        continue;
                    }

                    string directory = Path.GetDirectoryName(destination);
                    if (directory != null)
                    {
                        Directory.CreateDirectory(directory);
                    }

                    using (Stream source = entry.Open())
                    using (var target = new FileStream(destination, FileMode.Create, FileAccess.Write, FileShare.None))
                    {
                        source.CopyTo(target);
                    }
                }
            }
        }

        File.WriteAllText(Path.Combine(temp, ".ready"), PayloadHash);

        if (Directory.Exists(AppDir))
        {
            try
            {
                Directory.Delete(AppDir, true);
            }
            catch
            {
                // 旧目录仍被占用时改用带时间戳的备用目录。
            }
        }

        if (Directory.Exists(AppDir))
        {
            string fallback = AppDir + "-" + DateTime.Now.ToString("HHmmss");
            Directory.Move(temp, fallback);
            appDirOverride = fallback;
        }
        else
        {
            Directory.Move(temp, AppDir);
        }
    }

    private static void TryStopRunning()
    {
        string[] names = new[]
        {
            "PowerToys.MouseWithoutBorders",
            "PowerToys.MouseWithoutBordersHelper",
            "PowerToys.MouseWithoutBordersService",
        };

        foreach (string name in names)
        {
            foreach (Process process in Process.GetProcessesByName(name))
            {
                try
                {
                    string path = process.MainModule.FileName;
                    if (path.StartsWith(BaseDir, StringComparison.OrdinalIgnoreCase))
                    {
                        process.Kill();
                        process.WaitForExit(3000);
                    }
                }
                catch
                {
                }
                finally
                {
                    process.Dispose();
                }
            }
        }
    }

    private static Process StartMain()
    {
        string exe = Path.Combine(ResolvedAppDir, MainExe);
        if (!File.Exists(exe))
        {
            throw new FileNotFoundException("解压后找不到主程序：" + exe);
        }

        var info = new ProcessStartInfo
        {
            FileName = exe,
            WorkingDirectory = ResolvedAppDir,
            UseShellExecute = true,
        };
        return Process.Start(info);
    }

    private static void CleanupOldVersions()
    {
        try
        {
            foreach (string dir in Directory.GetDirectories(BaseDir, "app-*"))
            {
                if (string.Equals(dir, ResolvedAppDir, StringComparison.OrdinalIgnoreCase))
                {
                    continue;
                }

                try
                {
                    Directory.Delete(dir, true);
                }
                catch
                {
                }
            }
        }
        catch
        {
        }
    }
}

internal sealed class SplashForm : Form
{
    public SplashForm()
    {
        Text = "无界鼠标";
        FormBorderStyle = FormBorderStyle.None;
        StartPosition = FormStartPosition.CenterScreen;
        ClientSize = new Size(420, 150);
        BackColor = Color.White;
        ShowInTaskbar = true;
        TopMost = true;
        DoubleBuffered = true;

        var title = new Label
        {
            Text = "无界鼠标",
            Font = new Font("Microsoft YaHei UI", 15f, FontStyle.Bold),
            ForeColor = Color.FromArgb(17, 24, 39),
            AutoSize = true,
            Location = new Point(28, 30),
        };
        Controls.Add(title);

        var hint = new Label
        {
            Text = "正在准备运行文件，首次启动需要几秒钟…",
            Font = new Font("Microsoft YaHei UI", 9f, FontStyle.Regular),
            ForeColor = Color.FromArgb(107, 114, 128),
            AutoSize = true,
            Location = new Point(29, 66),
        };
        Controls.Add(hint);

        var bar = new ProgressBar
        {
            Style = ProgressBarStyle.Marquee,
            MarqueeAnimationSpeed = 30,
            Location = new Point(30, 100),
            Size = new Size(360, 8),
        };
        Controls.Add(bar);

        var border = new Panel
        {
            Dock = DockStyle.Fill,
            BackColor = Color.Transparent,
        };
        border.Paint += (s, e) =>
        {
            using (var pen = new Pen(Color.FromArgb(226, 229, 234), 1))
            {
                e.Graphics.DrawRectangle(pen, 0, 0, Width - 1, Height - 1);
            }
        };
        Controls.Add(border);
        border.SendToBack();
    }
}

