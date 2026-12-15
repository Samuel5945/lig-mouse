// <summary>
//     设置窗 Web 版宿主：无边框 WinForms 窗口内嵌 WebView2，加载磁盘上的
//     wwwroot（虚拟主机 ui.local）。前端与后端用 postMessage 双向桥通信：
//     JS → {op, id, payload}，C# 回 {type:"reply", id, ok, data|error}；
//     C# 每秒巡检一次状态，变化才推 {type:"push", event:"status", data}。
//     标题栏拖动/贴边缩放由前端转成 window.drag / window.resize 操作，
//     这里用 ReleaseCapture + WM_NCLBUTTONDOWN 完成，不依赖系统标题栏。
//     WebView2 运行时缺失时弹提示引导安装（Evergreen 链接），不自动降级浏览器。
// </summary>

using System;
using System.Drawing;
using System.IO;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Threading.Tasks;
using System.Windows.Forms;

using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;

using Newtonsoft.Json;
using Newtonsoft.Json.Linq;

using MouseWithoutBorders.Class;
using MouseWithoutBorders.Core;

namespace MouseWithoutBorders;

// 基类用全限定名：代码库里存在 MouseWithoutBorders.Form.Settings 命名空间，
// 在 namespace MouseWithoutBorders 下裸写 Form 会被解析成那个命名空间。
internal class WebUiWindow : System.Windows.Forms.Form
{
    private static WebUiWindow instance;

    internal static void ShowSingleton()
    {
        if (instance == null || instance.IsDisposed)
        {
            I18n.Reload();
            UiTheme.Reload();
            try
            {
                EnsureWebView2Assemblies();
                instance = new WebUiWindow();
            }
            catch (Exception ex)
            {
                Logger.Log(ex);
                ShowRuntimeMissingDialog(ex);
                return;
            }
        }

        // 隐藏中的实例也要重新显示（最小化按钮现在是 Hide）。
        instance.Show();

        if (instance.WindowState == FormWindowState.Minimized)
        {
            instance.WindowState = FormWindowState.Normal;
        }

        instance.Activate();
        instance.BringToFront();
    }

    private static bool webviewAssembliesLoaded;

    // 自包含部署的默认 ALC 只从 deps.json（TPA 清单）解析程序集，不探测 app 目录，
    // 后放进 app 目录的 WebView2 DLL 会直接 FileNotFoundException。这里在构造窗体前
    // 主动 LoadFrom 预载：载入后按名称绑定即可命中。失败时交给上层的运行时缺失提示。
    private static void EnsureWebView2Assemblies()
    {
        if (webviewAssembliesLoaded)
        {
            return;
        }

        webviewAssembliesLoaded = true;
        string dir = AppContext.BaseDirectory;
        _ = Assembly.LoadFrom(Path.Combine(dir, "Microsoft.Web.WebView2.Core.dll"));
        _ = Assembly.LoadFrom(Path.Combine(dir, "Microsoft.Web.WebView2.WinForms.dll"));
    }

    private const string VirtualHost = "ui.local";
    private const int WM_NCLBUTTONDOWN = 0xA1;
    private const int WM_DPICHANGED = 0x02E0;
    private const int HTCAPTION = 2;
    private const int HTLEFT = 10;
    private const int HTRIGHT = 11;
    private const int HTTOP = 12;
    private const int HTTOPLEFT = 13;
    private const int HTTOPRIGHT = 14;
    private const int HTBOTTOM = 15;
    private const int HTBOTTOMLEFT = 16;
    private const int HTBOTTOMRIGHT = 17;

    private readonly WebView2 webView = new()
    {
        Dock = DockStyle.Fill,
        DefaultBackgroundColor = BootBackColor,
    };

    private Timer statusTimer;
    private string lastStatusJson;
    private bool webReady;

    // 原生启动遮罩：WebView2 运行时进程冷启动 + 环境创建的一两秒里，网页还没开始
    // 绘制，前端加载层也不存在，只能由宿主铺一层与网页同底色的品牌占位，避免灰/白空窗。
    private Panel bootOverlay;
    private Panel bootThumb;
    private Timer bootAnimTimer;
    private Timer bootFallbackTimer;
    private int bootThumbX;

    internal WebUiWindow()
    {
        FormBorderStyle = FormBorderStyle.None;
        StartPosition = FormStartPosition.CenterScreen;
        AutoScaleMode = AutoScaleMode.None;
        ShowInTaskbar = false;
        BackColor = BootBackColor;
        Text = I18n.T("无界鼠标", "Boundless Mouse");
        ClientSize = ScaledSize(1020, 700);
        MinimumSize = ScaledSize(760, 520);
        Logger.Log($"WebUiWindow ctor: DeviceDpi={DeviceDpi} client={ClientSize.Width}x{ClientSize.Height}");

        Controls.Add(webView);
        BuildBootOverlay();
        _ = InitializeAsync();
    }

    // 首屏底色/文字/强调色与 wwwroot/app.css 的设计令牌一致，深浅色按
    // UiTheme 偏好 + 系统 AppsUseLightTheme 解析。网页 CSS 加载后无缝接管。
    private static bool IsSystemDarkTheme()
    {
        try
        {
            object value = Microsoft.Win32.Registry.GetValue(
                @"HKEY_CURRENT_USER\Software\Microsoft\Windows\CurrentVersion\Themes\Personalize",
                "AppsUseLightTheme",
                1);
            return Convert.ToInt32(value) == 0;
        }
        catch
        {
            return false;
        }
    }

    private static bool IsDarkBoot =>
        UiTheme.Pref == "dark" || (UiTheme.Pref != "light" && IsSystemDarkTheme());

    private static Color BootBackColor =>
        ColorTranslator.FromHtml(IsDarkBoot ? "#14171d" : "#f5f6f8");

    private static Color BootForeColor =>
        ColorTranslator.FromHtml(IsDarkBoot ? "#e7ebf2" : "#1f2937");

    private static Color BootAccentColor =>
        ColorTranslator.FromHtml(IsDarkBoot ? "#6d87ff" : "#4f6ef7");

    private int BootScale(int v) => v * DeviceDpi / 96;

    private void BuildBootOverlay()
    {
        Color bg = BootBackColor;
        Color fg = BootForeColor;
        Color accent = BootAccentColor;

        bootOverlay = new Panel
        {
            Dock = DockStyle.Fill,
            BackColor = bg,
        };

        int barW = BootScale(132);
        int barH = Math.Max(2, BootScale(3));

        // 外层只负责把内容块在客户区正中居中（Percent 吃掉全部剩余高度）。
        var center = new TableLayoutPanel
        {
            Dock = DockStyle.Fill,
            BackColor = bg,
            ColumnCount = 1,
            RowCount = 1,
        };
        center.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));
        center.RowStyles.Add(new RowStyle(SizeType.Percent, 100));

        // 内层 AutoSize 紧凑块：logo / 间距 / 名称 / 间距 / 进度条。
        // 不能直接在 Fill 表格里放 AutoSize 行——富余高度会反灌进该行，
        // 把进度条单独顶到窗口中部；AutoSize 块自身高度即内容高，再由外层居中。
        var stack = new TableLayoutPanel
        {
            AutoSize = true,
            AutoSizeMode = AutoSizeMode.GrowAndShrink,
            Anchor = AnchorStyles.None,
            BackColor = bg,
            ColumnCount = 1,
            RowCount = 5,
        };
        stack.ColumnStyles.Add(new ColumnStyle(SizeType.AutoSize));
        stack.RowStyles.Add(new RowStyle(SizeType.Absolute, BootScale(44)));
        stack.RowStyles.Add(new RowStyle(SizeType.Absolute, BootScale(9)));
        stack.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        stack.RowStyles.Add(new RowStyle(SizeType.Absolute, BootScale(11)));
        stack.RowStyles.Add(new RowStyle(SizeType.Absolute, barH));

        var logo = new PictureBox
        {
            Size = new Size(BootScale(44), BootScale(44)),
            SizeMode = PictureBoxSizeMode.Zoom,
            Anchor = AnchorStyles.None,
            BackColor = bg,
        };
        TryLoadBootLogo(logo);

        var name = new Label
        {
            Text = I18n.T("无界鼠标", "Boundless Mouse"),
            ForeColor = fg,
            BackColor = bg,
            Font = new Font("Segoe UI", 10.5f, FontStyle.Bold, GraphicsUnit.Point),
            AutoSize = true,
            Anchor = AnchorStyles.None,
            TextAlign = ContentAlignment.MiddleCenter,
        };

        var track = new Panel
        {
            Size = new Size(barW, barH),
            Anchor = AnchorStyles.None,
            BackColor = Color.FromArgb(IsDarkBoot ? 46 : 36, accent),
        };
        int thumbW = BootScale(56);
        bootThumb = new Panel
        {
            Size = new Size(thumbW, barH),
            BackColor = accent,
            Left = -thumbW,
            Top = 0,
        };
        track.Controls.Add(bootThumb);

        stack.Controls.Add(logo, 0, 0);
        stack.Controls.Add(name, 0, 2);
        stack.Controls.Add(track, 0, 4);
        center.Controls.Add(stack, 0, 0);
        bootOverlay.Controls.Add(center);

        // 后 Add 的 Fill 控件在 z-order 上方，再显式 BringToFront 保险。
        Controls.Add(bootOverlay);
        bootOverlay.BringToFront();

        bootThumbX = -thumbW;
        bootAnimTimer = new Timer { Interval = 16 };
        bootAnimTimer.Tick += (s, e) =>
        {
            if (bootThumb == null || bootThumb.Parent == null || bootOverlay == null)
            {
                return;
            }

            int trackW = bootThumb.Parent.ClientSize.Width;
            int tw = bootThumb.Width;
            bootThumbX += BootScale(4);
            if (bootThumbX > trackW + tw)
            {
                bootThumbX = -tw;
            }

            bootThumb.Left = bootThumbX;
        };
        bootAnimTimer.Start();
    }

    private static void TryLoadBootLogo(PictureBox box)
    {
        try
        {
            string path = Path.Combine(AppContext.BaseDirectory, "wwwroot", "assets", "logo.ico");
            if (!File.Exists(path))
            {
                return;
            }

            // 复制成独立位图后立即释放文件句柄，避免锁住 wwwroot 里的 ico。
            using Image src = Image.FromFile(path);
            box.Image = new Bitmap(src);
        }
        catch
        {
            // 没有 logo 时只剩文字与进度条，不影响启动。
        }
    }

    // 前端首帧上屏（ui.ready）或兜底超时后移除原生遮罩。
    private void HideBootOverlay()
    {
        if (IsDisposed || Disposing)
        {
            return;
        }

        if (InvokeRequired)
        {
            try
            {
                BeginInvoke((Action)HideBootOverlay);
            }
            catch
            {
            }

            return;
        }

        try
        {
            bootAnimTimer?.Stop();
            bootAnimTimer?.Dispose();
            bootAnimTimer = null;

            bootFallbackTimer?.Stop();
            bootFallbackTimer?.Dispose();
            bootFallbackTimer = null;

            if (bootOverlay != null)
            {
                Controls.Remove(bootOverlay);
                bootOverlay.Dispose();
                bootOverlay = null;
                bootThumb = null;
            }
        }
        catch
        {
        }
    }

    // 句柄建好才能拿到真实显示器 DPI（ctor 时 DeviceDpi 不可靠）。
    // 不按它重设物理尺寸的话，200% 屏上窗口只有一半大小，而 Chromium 按
    // 窗口真实 DPI 光栅化，内容和命中区域错位——界面点不动。
    protected override void OnHandleCreated(EventArgs e)
    {
        base.OnHandleCreated(e);
        uint dpi = GetDpiForWindow(Handle);
        Logger.Log($"WebUiWindow handle created: realDpi={dpi} deviceDpi={DeviceDpi}");
        ClientSize = ScaledSize(1020, 700);
        MinimumSize = ScaledSize(760, 520);
    }

    [DllImport("user32.dll")]
    private static extern uint GetDpiForWindow(IntPtr hWnd);

    private Size ScaledSize(int w, int h) => new(w * DeviceDpi / 96, h * DeviceDpi / 96);

    private async Task InitializeAsync()
    {
        try
        {
            string wwwroot = ResolveWwwroot();
            if (wwwroot == null)
            {
                ShowFatal(
                    I18n.T("找不到设置界面资源目录 wwwroot，请重新安装无界鼠标。",
                           "Couldn't find the wwwroot folder for the settings UI. Please reinstall Boundless Mouse."));
                return;
            }

            string userDataFolder = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                "Microsoft", "PowerToys", "MouseWithoutBorders", "Webview2");

            // 禁 HTTP 缓存：虚拟主机的静态文件没有 Cache-Control 头，Chromium 会启发式
            // 缓存 app.js/PNG，改完前端文件刷新仍拿旧代码（"改了没反应"的元凶之一）。
            // --disable-http-cache 参数实测对磁盘缓存不可靠，ClearBrowsingDataAsync 又
            // 超出本机引用的 Core.dll 版本——直接在环境创建前删缓存目录（此时无文件锁）。
            try
            {
                string cacheRoot = Path.Combine(userDataFolder, "EBWebView", "Default");
                foreach (string sub in new[] { "Cache", "Code Cache", "GPUCache" })
                {
                    string dir = Path.Combine(cacheRoot, sub);
                    if (Directory.Exists(dir))
                    {
                        Directory.Delete(dir, true);
                    }
                }
            }
            catch
            {
                // 删不掉（文件被占）就退回 --disable-http-cache 兜底
            }
            CoreWebView2EnvironmentOptions options = new()
            {
                AdditionalBrowserArguments = "--disable-http-cache",
            };
            CoreWebView2Environment environment = await CoreWebView2Environment.CreateAsync(null, userDataFolder, options);
            await webView.EnsureCoreWebView2Async(environment);

            CoreWebView2 core = webView.CoreWebView2;
            core.SetVirtualHostNameToFolderMapping(
                VirtualHost,
                wwwroot,
                CoreWebView2HostResourceAccessKind.Allow);
            core.WebMessageReceived += OnWebMessage;
            core.ProcessFailed += OnProcessFailed;
            core.NavigationCompleted += (s, ev) =>
            {
                if (!ev.IsSuccess)
                {
                    Logger.Log($"WebUi navigation failed: {ev.WebErrorStatus}");
                }
            };

            // 手动深浅色通过 query 传给内联首屏脚本；system 不传，由 CSS 媒体查询处理。
            string themeQuery = UiTheme.Pref is "light" or "dark"
                ? "?theme=" + UiTheme.Pref
                : string.Empty;
            core.Navigate($"https://{VirtualHost}/index.html{themeQuery}");

            // 兜底：前端脚本异常或桥无响应时，不能让原生遮罩永久挡住窗口。
            bootFallbackTimer = new Timer { Interval = 12000 };
            bootFallbackTimer.Tick += (s, e) => HideBootOverlay();
            bootFallbackTimer.Start();

            webReady = true;
            statusTimer = new Timer { Interval = 1000 };
            statusTimer.Tick += (s, e) => PushStatus();
            statusTimer.Start();
        }
        catch (Exception ex)
        {
            ShowRuntimeMissingDialog(ex);
        }
    }

    // wwwroot 位置：默认 exe 同目录；设置目录存在 webui-dev.txt（内容为路径）
    // 则改从该路径加载，改前端文件刷新窗口即可生效，无需重新编译。
    private static string ResolveWwwroot()
    {
        try
        {
            string devFile = Path.Combine(I18n.GetDirectory(), "webui-dev.txt");
            if (File.Exists(devFile))
            {
                string path = File.ReadAllText(devFile).Trim();
                if (path.Length > 0 && Directory.Exists(path))
                {
                    return path;
                }
            }
        }
        catch
        {
        }

        string baseDir = Path.Combine(AppContext.BaseDirectory, "wwwroot");
        return Directory.Exists(baseDir) ? baseDir : null;
    }

    private void OnWebMessage(object sender, CoreWebView2WebMessageReceivedEventArgs e)
    {
        long id = 0;
        try
        {
            JObject msg = JObject.Parse(e.WebMessageAsJson);
            id = msg.Value<long?>("id") ?? 0;
            string op = msg.Value<string>("op");
            Logger.Log($"WebUi recv op={op} id={id}");
            JObject payload = msg["payload"] as JObject;

            // 窗口操作由宿主直接处理，其余交给 WebUiApi。
            // 全部统一回 ack（data=null）：window.* 这类无返回值的操作不回包
            // 会撞上前端的 5 秒超时诊断（拖动/缩放是高频操作，每次都误报）。
            object data = null;
            switch (op)
            {
                case "window.min":
                    Hide();
                    break;
                case "window.close":
                    Close();
                    break;
                case "window.drag":
                    StartNonClient(HTCAPTION);
                    break;
                case "window.resize":
                    StartNonClient(ResizeHit((string)payload?["edge"]));
                    break;
                case "ui.ready":
                    // 前端首帧已上屏，撤掉原生启动遮罩。
                    HideBootOverlay();
                    break;
                case "reload":
                    if (webReady)
                    {
                        webView.CoreWebView2.Reload();
                    }

                    break;
                case "devtools":
                    if (webReady)
                    {
                        webView.CoreWebView2.OpenDevToolsWindow();
                    }

                    break;
                default:
                    data = WebUiApi.Handle(op, payload);
                    break;
            }

            Post(new { type = "reply", id, ok = true, data });
            Logger.Log($"WebUi reply ok op={op} id={id}");
        }
        catch (Exception ex)
        {
            Logger.Log(ex);
            object detail = ex is WebUiApiException apiEx ? apiEx.Detail : null;
            Post(new { type = "reply", id, ok = false, error = ex.Message, errorData = detail });
            Logger.Log($"WebUi reply err id={id}: {ex.Message}");
        }
    }

    private DateTime lastRenderRecovery;

    // 渲染进程崩溃/挂起时 WebView2 呈现白屏且无任何提示——日志记录并自动
    // Reload 恢复（节流 10 秒，防崩溃循环刷日志）。
    private void OnProcessFailed(object sender, CoreWebView2ProcessFailedEventArgs e)
    {
        Logger.Log($"WebView2 process failed: {e.ProcessFailedKind}");
        switch (e.ProcessFailedKind)
        {
            case CoreWebView2ProcessFailedKind.RenderProcessExited:
            case CoreWebView2ProcessFailedKind.RenderProcessUnresponsive:
                if ((DateTime.UtcNow - lastRenderRecovery).TotalSeconds > 10)
                {
                    lastRenderRecovery = DateTime.UtcNow;
                    try
                    {
                        webView.CoreWebView2?.Reload();
                        Logger.Log("WebView2 render process recovered via Reload");
                    }
                    catch
                    {
                    }
                }

                break;
        }
    }

    private void Post(object message)
    {
        if (!webReady || webView.CoreWebView2 == null || Disposing || IsDisposed)
        {
            return;
        }

        try
        {
            webView.CoreWebView2.PostWebMessageAsJson(JsonConvert.SerializeObject(message));
        }
        catch
        {
        }
    }

    private void PushStatus()
    {
        if (!webReady || webView.CoreWebView2 == null || Disposing || IsDisposed)
        {
            return;
        }

        try
        {
            string json = JsonConvert.SerializeObject(WebUiApi.BuildStatus());
            if (json == lastStatusJson)
            {
                return;
            }

            lastStatusJson = json;
            webView.CoreWebView2.PostWebMessageAsJson(
                "{\"type\":\"push\",\"event\":\"status\",\"data\":" + json + "}");
        }
        catch
        {
            // 窗口正在关闭时忽略。
        }
    }

    private static int ResizeHit(string edge)
    {
        return edge switch
        {
            "l" => HTLEFT,
            "r" => HTRIGHT,
            "t" => HTTOP,
            "tl" => HTTOPLEFT,
            "tr" => HTTOPRIGHT,
            "b" => HTBOTTOM,
            "bl" => HTBOTTOMLEFT,
            "br" => HTBOTTOMRIGHT,
            _ => HTBOTTOMRIGHT,
        };
    }

    private void StartNonClient(int hit)
    {
        if (!IsHandleCreated || !webReady)
        {
            return;
        }

        _ = ReleaseCapture();
        _ = SendMessage(Handle, WM_NCLBUTTONDOWN, (IntPtr)hit, IntPtr.Zero);
    }

    [DllImport("user32.dll")]
    private static extern bool ReleaseCapture();

    [DllImport("user32.dll")]
    private static extern IntPtr SendMessage(IntPtr hWnd, int msg, IntPtr wParam, IntPtr lParam);

    private void ShowFatal(string message)
    {
        MessageBox.Show(this, message, Text, MessageBoxButtons.OK, MessageBoxIcon.Warning);
        Close();
    }

    private static void ShowRuntimeMissingDialog(Exception ex)
    {
        Logger.Log(ex);
        const string downloadUrl = "https://go.microsoft.com/fwlink/?LinkId=2124703";
        DialogResult choice = MessageBox.Show(
            I18n.T(
                $"WebView2 运行时或组件未安装/不可用，设置界面无法打开。\r\n\r\n{ex.Message}\r\n\r\n现在打开 Microsoft Edge WebView2 运行时的下载页面吗？",
                $"The WebView2 runtime or its components are missing or unavailable, so the settings UI can't open.\r\n\r\n{ex.Message}\r\n\r\nOpen the Microsoft Edge WebView2 runtime download page now?"),
            I18n.T("无界鼠标", "Boundless Mouse"),
            MessageBoxButtons.YesNo,
            MessageBoxIcon.Warning,
            MessageBoxDefaultButton.Button1);
        if (choice == DialogResult.Yes)
        {
            try
            {
                _ = System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo(downloadUrl) { UseShellExecute = true });
            }
            catch
            {
            }
        }

        // 初始化半途失败的实例（宿主已建但运行时挂了）直接丢弃。
        if (instance != null && !instance.IsDisposed)
        {
            instance.Close();
            instance = null;
        }
    }

    // PerMonitorV2：跨不同缩放率的显示器拖动时，按系统建议的矩形同步窗口物理
    // 尺寸/位置，并通知 WebView2 重新布局。不处理的话 Chromium 的坐标换算会和
    // 窗口实际像素错位——内容看着正常，但鼠标命中全部偏移，界面点不动。
    protected override void WndProc(ref Message m)
    {
        if (m.Msg == WM_DPICHANGED && m.LParam != IntPtr.Zero)
        {
            RECT suggested = (RECT)Marshal.PtrToStructure(m.LParam, typeof(RECT));
            int dpi = (short)(m.WParam.ToInt64() & 0xFFFF);
            Logger.Log($"WebUiWindow WM_DPICHANGED: dpi={dpi} suggested={suggested.Left},{suggested.Top} {suggested.Right - suggested.Left}x{suggested.Bottom - suggested.Top}");
            Bounds = new Rectangle(suggested.Left, suggested.Top, suggested.Right - suggested.Left, suggested.Bottom - suggested.Top);
            m.Result = IntPtr.Zero;
            return;
        }

        base.WndProc(ref m);
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct RECT
    {
        public int Left;
        public int Top;
        public int Right;
        public int Bottom;
    }

    protected override void OnFormClosed(FormClosedEventArgs e)
    {
        base.OnFormClosed(e);
        HideBootOverlay();
        statusTimer?.Stop();
        statusTimer?.Dispose();
        statusTimer = null;
    }
}
