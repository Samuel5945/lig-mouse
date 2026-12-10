using System;
using System.Drawing;
using System.Windows.Forms;

// 「发现新版本」提示窗。
// 布局按 96 DPI 设计，AutoScaleMode.Dpi 跟着系统缩放走；窗口固定大小、不可缩放，
// 所以按钮位置写死也不会在高 DPI 下错位。
internal sealed class UpdateForm : Form
{
    private static readonly Color Ink = Color.FromArgb(17, 24, 39);
    private static readonly Color Muted = Color.FromArgb(107, 114, 128);
    private static readonly Color Faint = Color.FromArgb(156, 163, 175);
    private static readonly Color Line = Color.FromArgb(229, 231, 235);
    private static readonly Color Surface = Color.FromArgb(249, 250, 251);

    public bool DownloadRequested { get; private set; }

    public bool SkipRequested { get; private set; }

    public UpdateForm(string currentVersion, RemoteRelease remote)
    {
        SuspendLayout();

        Text = "无界鼠标 · 发现新版本";
        AutoScaleMode = AutoScaleMode.Dpi;
        AutoScaleDimensions = new SizeF(96F, 96F);
        Font = new Font("Microsoft YaHei UI", 9f, FontStyle.Regular);
        FormBorderStyle = FormBorderStyle.FixedDialog;
        StartPosition = FormStartPosition.CenterScreen;
        MaximizeBox = false;
        MinimizeBox = false;
        ShowInTaskbar = false;
        TopMost = true;
        BackColor = Color.White;
        ClientSize = new Size(552, 412);

        var title = new Label
        {
            Text = "有新版本 " + remote.Version,
            Font = new Font("Microsoft YaHei UI", 15f, FontStyle.Bold),
            ForeColor = Ink,
            AutoSize = true,
            Location = new Point(28, 24),
        };
        Controls.Add(title);

        string subtitle = "当前 " + currentVersion + " → " + remote.Version;
        if (!string.IsNullOrEmpty(remote.Released))
        {
            subtitle += " · " + remote.Released;
        }

        var sub = new Label
        {
            Text = subtitle,
            Font = new Font("Microsoft YaHei UI", 9f, FontStyle.Regular),
            ForeColor = Muted,
            AutoSize = true,
            Location = new Point(30, 64),
        };
        Controls.Add(sub);

        var divider = new Panel
        {
            BackColor = Line,
            Location = new Point(28, 96),
            Size = new Size(ClientSize.Width - 56, 1),
        };
        Controls.Add(divider);

        string notes = remote.Notes.Count > 0
            ? "• " + string.Join("\r\n• ", remote.Notes.ToArray())
            : "这一版以修复和细节调整为主，完整说明在官网。";

        // 外框 1px 描边 + 内层 10px 留白，TextBox 本身不带内边距，靠两层 Panel 拼出来。
        var bodyFrame = new Panel
        {
            BackColor = Line,
            Location = new Point(28, 110),
            Size = new Size(ClientSize.Width - 56, 212),
            Padding = new Padding(1),
        };
        Controls.Add(bodyFrame);

        var bodyInner = new Panel
        {
            BackColor = Surface,
            Dock = DockStyle.Fill,
            Padding = new Padding(10, 8, 6, 8),
        };
        bodyFrame.Controls.Add(bodyInner);

        var body = new TextBox
        {
            Text = notes,
            Font = new Font("Microsoft YaHei UI", 9f, FontStyle.Regular),
            ForeColor = Color.FromArgb(55, 65, 81),
            Multiline = true,
            ReadOnly = true,
            ScrollBars = ScrollBars.Vertical,
            BorderStyle = BorderStyle.None,
            BackColor = Surface,
            Dock = DockStyle.Fill,
            TabStop = false,
        };
        bodyInner.Controls.Add(body);

        var hint = new Label
        {
            Text = "跳过这一版之后不再提示 " + remote.Version + "，下个版本照常提醒。",
            Font = new Font("Microsoft YaHei UI", 8.5f, FontStyle.Regular),
            ForeColor = Faint,
            AutoSize = true,
            Location = new Point(28, 376),
        };
        Controls.Add(hint);

        var download = new Button
        {
            Text = "去下载",
            Font = new Font("Microsoft YaHei UI", 9f, FontStyle.Regular),
            FlatStyle = FlatStyle.Flat,
            BackColor = Ink,
            ForeColor = Color.White,
            Size = new Size(112, 36),
            Location = new Point(ClientSize.Width - 28 - 112, 334),
            TabIndex = 0,
        };
        download.FlatAppearance.BorderSize = 0;
        download.FlatAppearance.MouseOverBackColor = Color.FromArgb(31, 41, 55);
        download.FlatAppearance.MouseDownBackColor = Color.FromArgb(55, 65, 81);
        download.Click += (s, e) =>
        {
            DownloadRequested = true;
            DialogResult = DialogResult.OK;
        };
        Controls.Add(download);

        var later = new Button
        {
            Text = "以后再说",
            Font = new Font("Microsoft YaHei UI", 9f, FontStyle.Regular),
            FlatStyle = FlatStyle.Flat,
            BackColor = Color.FromArgb(243, 244, 246),
            ForeColor = Ink,
            Size = new Size(112, 36),
            Location = new Point(download.Left - 14 - 112, 334),
            TabIndex = 1,
        };
        later.FlatAppearance.BorderColor = Line;
        later.FlatAppearance.BorderSize = 1;
        later.Click += (s, e) => DialogResult = DialogResult.Cancel;
        Controls.Add(later);

        var skip = new Button
        {
            Text = "跳过此版本",
            Font = new Font("Microsoft YaHei UI", 9f, FontStyle.Regular),
            FlatStyle = FlatStyle.Flat,
            BackColor = Color.White,
            ForeColor = Muted,
            Size = new Size(112, 36),
            Location = new Point(later.Left - 8 - 108, 334),
            TabIndex = 2,
        };
        skip.FlatAppearance.BorderSize = 0;
        skip.FlatAppearance.MouseOverBackColor = Color.FromArgb(249, 250, 251);
        skip.Click += (s, e) =>
        {
            SkipRequested = true;
            DialogResult = DialogResult.OK;
        };
        Controls.Add(skip);

        AcceptButton = download;
        CancelButton = later;

        ResumeLayout(false);
    }
}
