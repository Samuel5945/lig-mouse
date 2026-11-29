// Copyright (c) Microsoft Corporation
// The Microsoft Corporation licenses this file to you under the MIT license.
// See the LICENSE file in the project root for more information.

// <summary>
//     指针特效：晃动放大 + 指针美化。
//     - 晃动放大：后台线程 15ms 轮询 GetCursorPos，检测短时间内 X 方向的连续往返
//       （方向翻转 ≥3 次；每摆累计幅度 ≥100px 且平均速度 ≥0.7px/ms；整条链净位移
//       ≤位移总量的 40% 或 ≤80px——原地快速晃动才会命中，缓慢平移/来回拖滑块不算），
//       命中后把系统指针临时放大（SetSystemCursor），停下约 1.2 秒自动还原。
//       手机触控板快速左右滑动同样触发（注入的 SendInput 移动同样会体现在
//       GetCursorPos 里）。
//     - 指针美化：按「缩放百分比 + 主题色 + 描边」渲染箭头/工字/忙碌三种形状，
//       替换系统光标（OCR_NORMAL/OCR_IBEAM/OCR_WAIT/OCR_APPSTARTING）。
//     - 替换前用 CopyIcon 保存系统原光标，退出时按原样还原；哪怕进程异常退出，
//       下次会话启动时也会先调 SystemParametersInfo(SPI_SETCURSORS) 重置一次兜底。
//     - 设置存设置目录 pointer.txt（key=value），与 autostart.txt / ui-lang.txt
//       同一套路，不进 settings.json——避免为此改动 Settings.UI.Library 并重编依赖 DLL。
// </summary>

using System;
using System.Collections.Generic;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Globalization;
using System.IO;
using System.Runtime.InteropServices;
using System.Threading;

namespace MouseWithoutBorders.Class;

internal static class PointerFx
{
    private const string FileName = "pointer.txt";

    // ---------- 设置 ----------

    private static bool beautify;
    private static int scalePercent = 150;   // 美化缩放，100-300
    private static string colorHex = "";     // 空 = 系统默认色（白填充+黑描边）
    private static bool outline = true;
    private static int style;                // 箭头样式：0 经典 / 1 圆润 / 2 准星 / 3 圆点 / 4 三角
    // 晃动放大默认开启（用户在设置里关过会存成 0，尊重已保存的偏好）
    private static bool shakeEnlarge = true;

    internal const int StyleCount = 5;

    internal static bool Beautify => beautify;
    internal static int ScalePercent => scalePercent;
    internal static string ColorHex => colorHex;
    internal static bool Outline => outline;
    internal static int Style => style;
    internal static bool ShakeEnlarge => shakeEnlarge;

    // ---------- 光标替换状态 ----------

    private static readonly object gate = new();
    private static bool systemCursorsReset;                 // 本会话是否已动过系统光标
    private static readonly Dictionary<int, IntPtr> savedOriginals = new(); // OCR id -> 原光标副本（CopyIcon）
    private static volatile int zoomState;                  // 0 = 常规，1 = 晃动放大中

    private const int BaseScale = 100;
    private const int ShakeScaleBoost = 220;                // 晃动时的额外放大（百分比叠加）
    private const int MaxScale = 500;

    // ---------- 生命周期 ----------

    internal static void Initialize()
    {
        Load();
        Core.Logger.Log($"PointerFx init: beautify={beautify} scale={scalePercent} color='{colorHex}' outline={outline} style={style} shake={shakeEnlarge}");

        // 兜底：若上一会话异常退出留下了自定义指针，先按注册表主题重置一次。
        try
        {
            _ = SystemParametersInfo(SPI_SETCURSORS, 0, IntPtr.Zero, 0);
        }
        catch (Exception e)
        {
            Core.Logger.Log("PointerFx: reset cursors failed: " + e.Message);
        }

        if (beautify)
        {
            Apply(BeautifyScale());
        }

        if (shakeEnlarge)
        {
            StartShakeWatcher();
        }
    }

    internal static void Shutdown()
    {
        StopShakeWatcher();
        RestoreOriginals();
    }

    // ---------- 对设置界面的写入口 ----------

    internal static void SetBeautify(bool on)
    {
        Core.Logger.Log($"PointerFx: SetBeautify({on})");
        beautify = on;
        Save();
        ReapplyBase();
    }

    internal static void SetScalePercent(int value)
    {
        Core.Logger.Log($"PointerFx: SetScalePercent({value})");
        scalePercent = Math.Max(BaseScale, Math.Min(300, value));
        Save();
        ReapplyBase();
    }

    internal static void SetColorHex(string hex)
    {
        Core.Logger.Log($"PointerFx: SetColorHex('{hex}')");
        colorHex = hex ?? "";
        Save();
        ReapplyBase();
    }

    internal static void SetOutline(bool on)
    {
        Core.Logger.Log($"PointerFx: SetOutline({on})");
        outline = on;
        Save();
        ReapplyBase();
    }

    internal static void SetStyle(int index)
    {
        Core.Logger.Log($"PointerFx: SetStyle({index})");
        style = Math.Max(0, Math.Min(StyleCount - 1, index));
        Save();
        ReapplyBase();
    }

    internal static void SetShakeEnlarge(bool on)
    {
        shakeEnlarge = on;
        Save();
        if (on)
        {
            StartShakeWatcher();
        }
        else
        {
            StopShakeWatcher();
        }
    }

    private static void ReapplyBase()
    {
        lock (gate)
        {
            zoomState = 0;
            if (beautify)
            {
                // Apply 幂等：savedOriginals 只在首次替换前保存一次原光标。
                // （曾有过「只在 systemCursorsReset 时才应用」的写法，首次启用
                // 美化时该标志还是 false，导致开了开关指针毫无变化。）
                Core.Logger.Log($"PointerFx: apply base scale={BeautifyScale()}% style={style} color='{colorHex}' outline={outline}");
                Apply(BeautifyScale());
            }
            else if (systemCursorsReset)
            {
                Core.Logger.Log("PointerFx: restore originals (beautify off)");
                RestoreOriginals();
            }
        }
    }

    private static int BeautifyScale() => Math.Max(BaseScale, Math.Min(MaxScale, scalePercent));

    // ---------- 渲染 + 替换 ----------

    private static void Apply(int scalePercentToUse)
    {
        Color fill = ParseColor(colorHex, Color.FromArgb(255, 255, 255));
        Color edge = outline ? ContrastEdge(fill) : Color.FromArgb(0, 0, 0);

        ReplaceCursor(RoleId.Arrow, RenderArrowByStyle(style, scalePercentToUse, fill, edge));
        ReplaceCursor(RoleId.IBeam, RenderIBeam(scalePercentToUse, fill, edge));
        ReplaceCursor(RoleId.Wait, RenderRing(scalePercentToUse, fill, edge));
        ReplaceCursor(RoleId.AppStarting, RenderRing(scalePercentToUse, fill, edge, hollow: true));

        systemCursorsReset = true;
    }

    // ---------- 箭头样式 ----------

    private static IntPtr RenderArrowByStyle(int styleIndex, int scalePercentToUse, Color fill, Color edge)
    {
        switch (styleIndex)
        {
            case 1: return RenderArrowRounded(scalePercentToUse, fill, edge);
            case 2: return RenderCrosshair(scalePercentToUse, fill, edge);
            case 3: return RenderDot(scalePercentToUse, fill, edge);
            case 4: return RenderTriangle(scalePercentToUse, fill, edge);
            default: return RenderArrow(scalePercentToUse, fill, edge);
        }
    }

    /// <summary>圆润：同经典轮廓，但用宽圆角笔触把箭头「描胖」，观感接近 macOS。</summary>
    private static IntPtr RenderArrowRounded(int scalePercentToUse, Color fill, Color edge)
    {
        PointF[] shape =
        {
            new(0f, 0f),
            new(0f, 21.5f),
            new(5.8f, 16.6f),
            new(8.6f, 23.6f),
            new(11.6f, 22.4f),
            new(8.8f, 15.5f),
            new(14.6f, 15.5f),
        };

        int size = Px(scalePercentToUse, 32);
        int pad = Math.Max(3, Px(scalePercentToUse, 3f));
        int k = size - (pad * 2);
        PointF[] pts = new PointF[shape.Length];
        for (int i = 0; i < shape.Length; i++)
        {
            pts[i] = new PointF(pad + (shape[i].X / 24f * k), pad + (shape[i].Y / 24f * k));
        }

        using Bitmap bmp = new(size, size, System.Drawing.Imaging.PixelFormat.Format32bppArgb);
        using (Graphics g = Graphics.FromImage(bmp))
        {
            g.SmoothingMode = SmoothingMode.AntiAlias;
            float body = Math.Max(3f, k * 0.17f);
            float rim = Math.Max(1.8f, k * 0.06f);

            using Pen back = new(Color.FromArgb(edge.A, edge.R, edge.G, edge.B), body + (rim * 2))
            {
                LineJoin = LineJoin.Round,
                StartCap = LineCap.Round,
                EndCap = LineCap.Round,
            };
            g.DrawPolygon(back, pts);

            using Pen front = new(Color.FromArgb(fill.A, fill.R, fill.G, fill.B), body)
            {
                LineJoin = LineJoin.Round,
                StartCap = LineCap.Round,
                EndCap = LineCap.Round,
            };
            g.DrawPolygon(front, pts);

            using SolidBrush brush = new(fill);
            g.FillPolygon(brush, pts);
        }

        return BuildCursor(bmp, pad, pad, scalePercentToUse);
    }

    /// <summary>准星：十字线 + 中心空隙 + 小圆点，热点在中心。</summary>
    private static IntPtr RenderCrosshair(int scalePercentToUse, Color fill, Color edge)
    {
        int size = Px(scalePercentToUse, 32);
        int c = size / 2;
        int len = (int)(size * 0.44f);
        int gap = (int)(size * 0.11f);

        using Bitmap bmp = new(size, size, System.Drawing.Imaging.PixelFormat.Format32bppArgb);
        using (Graphics g = Graphics.FromImage(bmp))
        {
            g.SmoothingMode = SmoothingMode.AntiAlias;
            float stroke = Math.Max(2.2f, size * 0.07f);
            float rim = Math.Max(1.2f, size * 0.035f);
            using Pen back = new(Color.FromArgb(edge.A, edge.R, edge.G, edge.B), stroke + (rim * 2));
            using Pen front = new(Color.FromArgb(fill.A, fill.R, fill.G, fill.B), stroke);
            foreach (Pen pen in new[] { back, front })
            {
                pen.StartCap = LineCap.Round;
                pen.EndCap = LineCap.Round;
                g.DrawLine(pen, c - len, c, c - gap, c);
                g.DrawLine(pen, c + gap, c, c + len, c);
                g.DrawLine(pen, c, c - len, c, c - gap);
                g.DrawLine(pen, c, c + gap, c, c + len);
            }

            using SolidBrush brush = new(fill);
            int dotR = Math.Max(2, (int)(size * 0.035f));
            g.FillEllipse(brush, c - dotR, c - dotR, dotR * 2, dotR * 2);
        }

        return BuildCursor(bmp, c, c, scalePercentToUse);
    }

    /// <summary>圆点：实心圆点 + 对比描边，热点在中心，极简风。</summary>
    private static IntPtr RenderDot(int scalePercentToUse, Color fill, Color edge)
    {
        int size = Px(scalePercentToUse, 32);
        int r = (int)(size * 0.28f);
        int c = size / 2;

        using Bitmap bmp = new(size, size, System.Drawing.Imaging.PixelFormat.Format32bppArgb);
        using (Graphics g = Graphics.FromImage(bmp))
        {
            g.SmoothingMode = SmoothingMode.AntiAlias;
            float rim = Math.Max(1.6f, size * 0.055f);
            Rectangle rect = new(c - r, c - r, r * 2, r * 2);
            using SolidBrush brush = new(fill);
            g.FillEllipse(brush, rect);
            using Pen pen = new(Color.FromArgb(edge.A, edge.R, edge.G, edge.B), rim);
            g.DrawEllipse(pen, rect);
        }

        return BuildCursor(bmp, c, c, scalePercentToUse);
    }

    /// <summary>三角：实心三角形，顶点朝上微微左倾，热点在顶点。</summary>
    private static IntPtr RenderTriangle(int scalePercentToUse, Color fill, Color edge)
    {
        int size = Px(scalePercentToUse, 32);
        PointF[] pts =
        {
            new(size * 0.48f, size * 0.10f),
            new(size * 0.12f, size * 0.88f),
            new(size * 0.86f, size * 0.82f),
        };

        using Bitmap bmp = new(size, size, System.Drawing.Imaging.PixelFormat.Format32bppArgb);
        using (Graphics g = Graphics.FromImage(bmp))
        {
            g.SmoothingMode = SmoothingMode.AntiAlias;
            using GraphicsPath path = new();
            path.AddPolygon(pts);
            using SolidBrush brush = new(fill);
            g.FillPath(brush, path);
            using Pen pen = new(Color.FromArgb(edge.A, edge.R, edge.G, edge.B), Math.Max(1.8f, size * 0.07f))
            {
                LineJoin = LineJoin.Round,
            };
            g.DrawPath(pen, path);
        }

        return BuildCursor(bmp, pts[0].X, pts[0].Y, scalePercentToUse);
    }

    private static void ReplaceCursor(int roleId, IntPtr hCursor)
    {
        if (hCursor == IntPtr.Zero)
        {
            return;
        }

        if (!savedOriginals.ContainsKey(roleId))
        {
            IntPtr current = LoadCursor(IntPtr.Zero, (IntPtr)roleId);
            IntPtr copy = CopyIcon(current);
            if (copy != IntPtr.Zero)
            {
                savedOriginals[roleId] = copy;
            }
        }

        // SetSystemCursor 会接管并销毁传入的句柄，不需要（也不能）再 DestroyIcon。
        _ = SetSystemCursor(hCursor, roleId);
    }

    private static void RestoreOriginals()
    {
        lock (gate)
        {
            zoomState = 0;
            if (!systemCursorsReset)
            {
                return;
            }

            foreach (KeyValuePair<int, IntPtr> pair in savedOriginals)
            {
                IntPtr copy = CopyIcon(pair.Value);
                if (copy != IntPtr.Zero)
                {
                    _ = SetSystemCursor(copy, pair.Key);
                }
            }

            systemCursorsReset = false;
        }
    }

    // ---------- 形状渲染 ----------

    private static Color ParseColor(string hex, Color fallback)
    {
        if (string.IsNullOrWhiteSpace(hex) || (!hex.StartsWith("#") && hex.Length != 6 && hex.Length != 8))
        {
            return fallback;
        }

        try
        {
            string s = hex.TrimStart('#');
            if (s.Length == 6)
            {
                int rgb = int.Parse(s, NumberStyles.HexNumber, CultureInfo.InvariantCulture);
                return Color.FromArgb(255, (rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF);
            }

            if (s.Length == 8)
            {
                uint argb = uint.Parse(s, NumberStyles.HexNumber, CultureInfo.InvariantCulture);
                return Color.FromArgb((int)((argb >> 24) & 0xFF), (int)((argb >> 16) & 0xFF), (int)((argb >> 8) & 0xFF), (int)(argb & 0xFF));
            }
        }
        catch
        {
        }

        return fallback;
    }

    private static Color ContrastEdge(Color fill)
    {
        // 自动对比描边：浅色指针配深描边，深色指针配白描边。
        double lum = (0.299 * fill.R + 0.587 * fill.G + 0.114 * fill.B) / 255.0;
        return lum > 0.55 ? Color.FromArgb(255, 40, 40, 40) : Color.FromArgb(255, 245, 245, 245);
    }

    private static int Px(int scalePercentToUse, float designUnits)
    {
        // 设计稿 32 单位见方，scalePercent 100 = 32px。
        return Math.Max(1, (int)Math.Round(designUnits * scalePercentToUse / 100.0));
    }

    private static IntPtr BuildCursor(Bitmap bmp, float hotspotX, float hotspotY, int scalePercentToUse)
    {
        IntPtr hColor = IntPtr.Zero;
        IntPtr hMask = IntPtr.Zero;
        try
        {
            hColor = bmp.GetHbitmap(Color.FromArgb(0));
            int w = bmp.Width, h = bmp.Height;
            int rowBytes = ((w + 15) / 16) * 2;
            byte[] maskBits = new byte[rowBytes * h]; // 全 0 = AND 全透明遮罩，透明度交给 alpha 通道
            hMask = CreateBitmap(w, h, 1, 1, maskBits);

            ICONINFO info = new()
            {
                fIcon = false,
                xHotspot = (int)Math.Round(hotspotX),
                yHotspot = (int)Math.Round(hotspotY),
                hbmColor = hColor,
                hbmMask = hMask,
            };
            IntPtr handle = CreateIconIndirect(ref info);
            return handle;
        }
        catch
        {
            return IntPtr.Zero;
        }
        finally
        {
            if (hColor != IntPtr.Zero)
            {
                _ = DeleteObject(hColor);
            }

            if (hMask != IntPtr.Zero)
            {
                _ = DeleteObject(hMask);
            }
        }
    }

    private static IntPtr RenderArrow(int scalePercentToUse, Color fill, Color edge)
    {
        // 经典箭头轮廓（32 单位设计稿，tip 在原点，热点即 (0,0)）
        PointF[] shape =
        {
            new(0f, 0f),
            new(0f, 21.5f),
            new(5.8f, 16.6f),
            new(8.6f, 23.6f),
            new(11.6f, 22.4f),
            new(8.8f, 15.5f),
            new(14.6f, 15.5f),
        };

        int size = Px(scalePercentToUse, 32);
        int pad = Math.Max(2, Px(scalePercentToUse, 1.4f));
        int k = size - (pad * 2);

        using Bitmap bmp = new(size, size, System.Drawing.Imaging.PixelFormat.Format32bppArgb);
        using (Graphics g = Graphics.FromImage(bmp))
        {
            g.SmoothingMode = SmoothingMode.AntiAlias;
            PointF[] pts = new PointF[shape.Length];
            for (int i = 0; i < shape.Length; i++)
            {
                pts[i] = new PointF(pad + (shape[i].X / 24f * k), pad + (shape[i].Y / 24f * k));
            }

            using GraphicsPath path = new();
            path.AddPolygon(pts);
            using SolidBrush brush = new(fill);
            g.FillPath(brush, path);
            float penW = Math.Max(1.6f, k * 0.075f);
            using Pen pen = new(Color.FromArgb(edge.A, edge.R, edge.G, edge.B), penW);
            pen.LineJoin = LineJoin.Round;
            g.DrawPath(pen, path);
        }

        return BuildCursor(bmp, pad, pad, scalePercentToUse);
    }

    private static IntPtr RenderIBeam(int scalePercentToUse, Color fill, Color edge)
    {
        int size = Px(scalePercentToUse, 32);
        float cx = size / 2f;
        float half = size * 0.36f;   // 工字半宽
        float barH = size * 0.10f;

        using Bitmap bmp = new(size, size, System.Drawing.Imaging.PixelFormat.Format32bppArgb);
        using (Graphics g = Graphics.FromImage(bmp))
        {
            g.SmoothingMode = SmoothingMode.AntiAlias;
            using SolidBrush brush = new(fill);
            using Pen pen = new(Color.FromArgb(edge.A, edge.R, edge.G, edge.B), Math.Max(1.4f, size * 0.055f));

            // 上帽、下帽、中柱
            g.FillRectangle(brush, cx - half, size * 0.06f, half * 2, barH);
            g.DrawRectangle(pen, cx - half, size * 0.06f, half * 2, barH);
            g.FillRectangle(brush, cx - half, size * 0.84f, half * 2, barH);
            g.DrawRectangle(pen, cx - half, size * 0.84f, half * 2, barH);
            float stem = Math.Max(2f, size * 0.10f);
            g.FillRectangle(brush, cx - (stem / 2), size * 0.12f, stem, size * 0.76f);
            g.DrawRectangle(pen, cx - (stem / 2), size * 0.12f, stem, size * 0.76f);
        }

        return BuildCursor(bmp, cx, size / 2f, scalePercentToUse);
    }

    private static IntPtr RenderRing(int scalePercentToUse, Color fill, Color edge, bool hollow = false)
    {
        // 忙碌态：圆环。hollow = 背景运行（AppStarting）：环 + 中心留白更像系统沙漏替代
        int size = Px(scalePercentToUse, 32);
        using Bitmap bmp = new(size, size, System.Drawing.Imaging.PixelFormat.Format32bppArgb);
        using (Graphics g = Graphics.FromImage(bmp))
        {
            g.SmoothingMode = SmoothingMode.AntiAlias;
            float inset = size * 0.14f;
            Rectangle rect = new((int)inset, (int)inset, (int)(size - (inset * 2)), (int)(size - (inset * 2)));
            float ringW = Math.Max(2.5f, size * 0.14f);
            using Pen pen = new(Color.FromArgb(fill.A, fill.R, fill.G, fill.B), ringW);
            using Pen edgePen = new(Color.FromArgb(edge.A, edge.R, edge.G, edge.B), Math.Max(1.2f, size * 0.045f));
            if (hollow)
            {
                // 描边画在色环两侧：先粗描边再细色环
                using Pen backPen = new(Color.FromArgb(edge.A, edge.R, edge.G, edge.B), ringW + (edgePen.Width * 2));
                g.DrawEllipse(backPen, rect);
                g.DrawEllipse(pen, rect);
            }
            else
            {
                g.DrawEllipse(pen, rect);
                g.DrawEllipse(edgePen, rect);
            }
        }

        return BuildCursor(bmp, size / 2f, size / 2f, scalePercentToUse);
    }

    // ---------- 晃动检测 ----------

    private static Thread shakeThread;
    private static volatile bool shakeWatcherRunning;
    private const int PollIntervalMs = 15;
    private const int WindowMs = 500;          // 两次翻转的最长间隔
    private const int MinFlips = 3;            // X 方向翻转次数阈值（3 次 = 两轮往返）
    private const int MinSwingPx = 100;        // 每次有效摆动的最小累计幅度（普通移动到不了）
    private const int MinSwingSpeedX10 = 7;    // 每次有效摆动的最小平均速度（0.7 px/ms，慢速平移过不了）
    private const int MaxNetRatioX10 = 4;      // 整条链的净位移占位移总量上限（40%：原地晃动应≈0）
    private const int MinChainNet = 80;        // 净位移绝对豁免（px），与占比任一满足即可
    private const int IdleRestoreMs = 1200;    // 停止晃动后多久还原

    private static void StartShakeWatcher()
    {
        lock (gate)
        {
            if (shakeWatcherRunning)
            {
                return;
            }

            shakeWatcherRunning = true;
            shakeThread = new Thread(ShakeLoop)
            {
                IsBackground = true,
                Name = "PointerFxShake",
            };
            shakeThread.Start();
        }
    }

    private static void StopShakeWatcher()
    {
        Thread t;
        lock (gate)
        {
            shakeWatcherRunning = false;
            t = shakeThread;
            shakeThread = null;
        }

        // 锁外等待线程退出：若在锁内 Join，晃动线程正等 gate 还原光标 → 互等死锁。
        // 必须等它真正退出——否则「关掉再马上打开」会让旧线程复活成第二个轮询线程；
        // 进程退出路径（Shutdown）里不等的话，线程可能刚越过 while 检查又把光标替换一次，
        // 随后被进程终止，ExitZoom 没机会跑，自定义指针就留在系统里了。
        t?.Join(1500);
    }

    private static void ShakeLoop()
    {
        POINT last = default;
        _ = GetCursorPos(out last);

        // 摆动统计
        int dir = 0;            // 上一段有效位移的方向：-1 / +1
        int swings = 0;         // 窗口内的翻转次数
        int swingAccum = 0;     // 当前方向的累计位移
        long swingStart = Environment.TickCount;   // 当前方向段的起点（算摆速用）
        long lastFlipTime = Environment.TickCount;
        long chainNet = 0;      // 合格链条内带符号位移和：真晃动原地往返，应≈0
        long chainTotal = 0;    // 合格链条内位移总量

        while (shakeWatcherRunning)
        {
            Thread.Sleep(PollIntervalMs);
            try
            {
                if (GetCursorPos(out POINT p))
                {
                    int dx = p.X - last.X;
                    last = p;

                    long now = Environment.TickCount;

                    if (Math.Abs(dx) >= 3)
                    {
                        int d = Math.Sign(dx);
                        chainNet += dx;
                        chainTotal += Math.Abs(dx);

                        if (dir != 0 && d != dir)
                        {
                            long dur = now - swingStart;

                            // 每次翻转都要刷新 lastFlipTime：若只在「合格」时刷新，
                            // 第一次翻转（距启动必然超过窗口期）判不合格后，
                            // lastFlipTime 永远陈旧，后续翻转也永远判不合格——死锁在 0。
                            bool qualifies = now - lastFlipTime <= WindowMs
                                && swingAccum >= MinSwingPx
                                && dur > 0
                                && swingAccum * 10L >= (long)MinSwingSpeedX10 * dur;
                            if (qualifies)
                            {
                                swings++;
                            }
                            else
                            {
                                swings = 0; // 距上次翻转太久、这摆太小/太慢：链条断，重新计
                            }

                            if (swings == 1)
                            {
                                // 合格链条的起点：净位移/总量从这里重新累计。
                                chainNet = 0;
                                chainTotal = 0;
                            }

                            lastFlipTime = now;
                            swingAccum = 0;
                            swingStart = now;
                        }
                        else if (dir == 0)
                        {
                            swingStart = now;
                        }

                        dir = d;
                        swingAccum += Math.Abs(dx);

                        // 直接读共享 zoomState，不维护本地 zoomed：UI 线程的
                        // ReapplyBase 会把 zoomState 清 0 并应用基础尺寸（改设置时
                        // 正在放大），本地副本会与全局失步——放大凭空丢失且不再恢复。
                        if (zoomState == 0 && swings >= MinFlips)
                        {
                            // 原地晃动的净位移应接近 0；水平长距离平移（来回拖滚动条、
                            // 划重点）即使够快够远、翻转也够多，净位移占比很大 → 不触发。
                            long net = Math.Abs(chainNet);
                            if (net * 10 <= chainTotal * MaxNetRatioX10 || net <= MinChainNet)
                            {
                                EnterZoom();
                            }
                            else
                            {
                                swings = 0;
                                chainNet = 0;
                                chainTotal = 0;
                            }
                        }
                    }

                    if (zoomState == 1 && now - lastFlipTime > IdleRestoreMs)
                    {
                        swings = 0;
                        swingAccum = 0;
                        ExitZoom();
                    }
                }
            }
            catch (Exception e)
            {
                Core.Logger.Log("PointerFx shake loop: " + e.Message);
                Thread.Sleep(1000);
            }
        }

        if (zoomState == 1)
        {
            ExitZoom();
        }
    }

    private static void EnterZoom()
    {
        lock (gate)
        {
            if (zoomState == 1)
            {
                return;
            }

            zoomState = 1;
            int s = BeautifyScale();
            int boosted = Math.Min(MaxScale, (s * ShakeScaleBoost) / 100);
            Core.Logger.Log($"PointerFx: shake detected -> zoom {s}% -> {boosted}%");
            Apply(boosted);
        }
    }

    private static void ExitZoom()
    {
        lock (gate)
        {
            if (zoomState == 0)
            {
                return;
            }

            zoomState = 0;
            if (beautify)
            {
                Apply(BeautifyScale());
            }
            else
            {
                RestoreOriginals();
            }
        }
    }

    // ---------- 持久化（pointer.txt，key=value） ----------

    private static void Load()
    {
        try
        {
            string path = Path.Combine(I18n.GetDirectory(), FileName);
            if (!File.Exists(path))
            {
                return;
            }

            foreach (string line in File.ReadAllLines(path))
            {
                int eq = line.IndexOf('=');
                if (eq <= 0)
                {
                    continue;
                }

                string key = line[..eq].Trim();
                string val = line[(eq + 1)..].Trim();
                switch (key)
                {
                    case "beautify":
                        beautify = val == "1";
                        break;
                    case "scale":
                        // 解析失败不要落回钳制值（会覆盖默认 150）：保持当前默认不动
                        if (int.TryParse(val, out int s))
                        {
                            scalePercent = Math.Max(BaseScale, Math.Min(300, s));
                        }

                        break;
                    case "color":
                        colorHex = val;
                        break;
                    case "outline":
                        outline = val != "0";
                        break;
                    case "style":
                        if (int.TryParse(val, out int st))
                        {
                            style = Math.Max(0, Math.Min(StyleCount - 1, st));
                        }

                        break;
                    case "shake":
                        shakeEnlarge = val == "1";
                        break;
                }
            }
        }
        catch (Exception e)
        {
            Core.Logger.Log("PointerFx load: " + e.Message);
        }
    }

    private static void Save()
    {
        try
        {
            string[] lines =
            {
                $"beautify={(beautify ? 1 : 0)}",
                $"scale={scalePercent}",
                $"color={colorHex}",
                $"outline={(outline ? 1 : 0)}",
                $"style={style}",
                $"shake={(shakeEnlarge ? 1 : 0)}",
            };
            File.WriteAllLines(Path.Combine(I18n.GetDirectory(), FileName), lines);
        }
        catch (Exception e)
        {
            Core.Logger.Log("PointerFx save: " + e.Message);
        }
    }

    // ---------- Win32 ----------

    private const int SPI_SETCURSORS = 0x002F;

    private static class RoleId
    {
        internal const int Arrow = 32512;      // OCR_NORMAL
        internal const int IBeam = 32513;      // OCR_IBEAM
        internal const int Wait = 32514;       // OCR_WAIT
        internal const int AppStarting = 32650; // OCR_APPSTARTING
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct POINT
    {
        public int X;
        public int Y;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct ICONINFO
    {
        public bool fIcon;
        public int xHotspot;
        public int yHotspot;
        public IntPtr hbmMask;
        public IntPtr hbmColor;
    }

    [DllImport("user32.dll")]
    private static extern bool GetCursorPos(out POINT p);

    [DllImport("user32.dll")]
    private static extern IntPtr LoadCursor(IntPtr hInstance, IntPtr lpCursorName);

    [DllImport("user32.dll")]
    private static extern IntPtr CopyIcon(IntPtr hIcon);

    [DllImport("user32.dll")]
    private static extern bool SetSystemCursor(IntPtr hCursor, int id);

    [DllImport("user32.dll")]
    private static extern bool SystemParametersInfo(uint uiAction, uint uiParam, IntPtr pvParam, uint fWinIni);

    [DllImport("user32.dll")]
    private static extern IntPtr CreateIconIndirect(ref ICONINFO info);

    [DllImport("gdi32.dll")]
    private static extern IntPtr CreateBitmap(int nWidth, int nHeight, uint nPlanes, uint nBitsPerPixel, byte[] lpBits);

    [DllImport("gdi32.dll")]
    private static extern bool DeleteObject(IntPtr hObject);
}
