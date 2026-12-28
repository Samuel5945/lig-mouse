// <summary>
//     指针母版按目标尺寸合成。
//     内嵌的主题光标是「母版」（猫咪 / 像素都是 32-256px 多档）。系统光标尺寸随 DPI 与
//     用户缩放变化，直接让 LoadImage 拉伸母版会糊；这里按目标尺寸重新光栅化，
//     写出单尺寸 .cur/.ani 再加载，保证任何尺寸都命中精确像素：
//       - 像素主题：最近邻，硬边；32 的整数倍与母版逐像素一致；
//       - 猫咪主题：预乘面积平均，干净抗锯齿；目标超过母版时钳到母版尺寸（不放大）。
//     合成失败时返回 null，调用方退回「直接加载母版」的旧路径。
//     .cur 目录项的宽高是字节（0 表示 256），所以可写出的最大尺寸是 256。
// </summary>

using System;
using System.Collections.Generic;
using System.IO;
using System.Text;

namespace MouseWithoutBorders.Class;

internal static class CursorSynth
{
    internal const int MaxCursorSize = 256;

    private sealed class Entry
    {
        internal int W;
        internal int H;
        internal int Hx;
        internal int Hy;
        internal byte[] Dib;
    }

    private sealed class Image
    {
        internal int W;
        internal int H;
        internal byte[] Bgra; // 自上而下，B/G/R/A，直通 alpha
    }

    private sealed class AniInfo
    {
        internal List<List<Entry>> Frames = new();
        internal int Rate = 6;
    }

    /// <summary>按目标尺寸合成并写出到 cacheDir，返回可加载路径；失败返回 null。</summary>
    internal static string TrySynthesize(string sourcePath, int size, bool hardEdge, string cacheDir)
    {
        try
        {
            size = Math.Max(16, Math.Min(MaxCursorSize, size));
            byte[] bytes = File.ReadAllBytes(sourcePath);
            Directory.CreateDirectory(cacheDir);
            string outPath = Path.Combine(cacheDir, Path.GetFileName(sourcePath));

            if (IsAni(bytes))
            {
                AniInfo ani = ParseAni(bytes);
                if (ani == null || ani.Frames.Count == 0)
                {
                    return null;
                }

                var frames = new List<(Image Img, int Hx, int Hy)>();
                foreach (List<Entry> entries in ani.Frames)
                {
                    Entry pick = PickFor(entries, size);
                    if (pick == null)
                    {
                        return null;
                    }

                    Image img = DecodeDib(pick.Dib);
                    TargetSize(img, size, hardEdge, out int dstW, out int dstH);
                    Image scaled = Resample(img, dstW, dstH, hardEdge);
                    int hx = ScaleHot(pick.Hx, img.W, scaled.W);
                    int hy = ScaleHot(pick.Hy, img.H, scaled.H);
                    frames.Add((scaled, hx, hy));
                }

                File.WriteAllBytes(outPath, BuildAni(frames, ani.Rate));
            }
            else
            {
                List<Entry> entries = ParseCur(bytes);
                Entry pick = PickFor(entries, size);
                if (pick == null)
                {
                    return null;
                }

                Image img = DecodeDib(pick.Dib);
                TargetSize(img, size, hardEdge, out int dstW, out int dstH);
                Image scaled = Resample(img, dstW, dstH, hardEdge);
                int hx = ScaleHot(pick.Hx, img.W, scaled.W);
                int hy = ScaleHot(pick.Hy, img.H, scaled.H);
                File.WriteAllBytes(outPath, BuildCur(scaled, hx, hy));
            }

            return outPath;
        }
        catch (Exception e)
        {
            Core.Logger.Log("CursorSynth: " + e.Message);
            return null;
        }
    }

    // 热点随图像严格等比缩放，并夹在目标画布合法像素范围内（0..W-1 / 0..H-1），
    // 不再向附近不透明像素吸附——细尾尖/笔尖的尖端附近常是透明像素，吸附会把热点拽离尖端。
    private static int ScaleHot(int value, int from, int to)
    {
        int scaled = from <= 0 ? value : (int)Math.Round(value * (double)to / from, MidpointRounding.AwayFromZero);
        return Math.Max(0, Math.Min(Math.Max(0, to - 1), scaled));
    }

    // 非正方形母版保持原始宽高比缩放，最长边取目标尺寸，避免拉伸变形或纵向只采上半截
    private static void TargetSize(Image src, int size, bool hardEdge, out int dstW, out int dstH)
    {
        double scale = (double)size / Math.Max(src.W, src.H);
        if (!hardEdge && scale > 1.0)
        {
            scale = 1.0; // 抗锯齿主题不放大：超过母版就钳到母版尺寸
        }

        dstW = Math.Max(1, Math.Min(MaxCursorSize, (int)Math.Round(src.W * scale, MidpointRounding.AwayFromZero)));
        dstH = Math.Max(1, Math.Min(MaxCursorSize, (int)Math.Round(src.H * scale, MidpointRounding.AwayFromZero)));
    }

    private static bool IsAni(byte[] b) =>
        b.Length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'A' && b[9] == 'C' && b[10] == 'O' && b[11] == 'N';

    // 选「不小于目标尺寸的最小档」：小尺寸用小母版，避免从大母版大幅缩小把描边洗淡；
    // 没有更大档位时退回最大档。
    private static Entry PickFor(List<Entry> entries, int size)
    {
        if (entries == null || entries.Count == 0)
        {
            return null;
        }

        Entry best = null;
        foreach (Entry e in entries)
        {
            if (e.W >= size && (best == null || e.W < best.W))
            {
                best = e;
            }
        }

        if (best != null)
        {
            return best;
        }

        best = entries[0];
        foreach (Entry e in entries)
        {
            if (e.W > best.W)
            {
                best = e;
            }
        }

        return best;
    }

    private static List<Entry> ParseCur(byte[] b)
    {
        if (b.Length < 6 || BitConverter.ToUInt16(b, 0) != 0 || BitConverter.ToUInt16(b, 2) != 2)
        {
            return null;
        }

        int n = BitConverter.ToUInt16(b, 4);
        var list = new List<Entry>();
        for (int i = 0; i < n; i++)
        {
            int o = 6 + (i * 16);
            if (o + 16 > b.Length)
            {
                break;
            }

            int size = (int)BitConverter.ToUInt32(b, o + 8);
            int off = (int)BitConverter.ToUInt32(b, o + 12);
            if (size <= 0 || off < 0 || off + size > b.Length)
            {
                continue;
            }

            var dib = new byte[size];
            Buffer.BlockCopy(b, off, dib, 0, size);
            list.Add(new Entry
            {
                W = b[o] == 0 ? 256 : b[o],
                H = b[o + 1] == 0 ? 256 : b[o + 1],
                Hx = BitConverter.ToUInt16(b, o + 4),
                Hy = BitConverter.ToUInt16(b, o + 6),
                Dib = dib,
            });
        }

        return list;
    }

    private static AniInfo ParseAni(byte[] b)
    {
        var info = new AniInfo();
        WalkRiff(b, 12, b.Length, info);
        return info.Frames.Count == 0 ? null : info;
    }

    private static void WalkRiff(byte[] b, int start, int end, AniInfo info)
    {
        int off = start;
        while (off + 8 <= end)
        {
            string id = Encoding.ASCII.GetString(b, off, 4);
            int size = (int)BitConverter.ToUInt32(b, off + 4);
            int dataStart = off + 8;
            if (size < 0 || dataStart + size > end)
            {
                break;
            }

            if (id == "anih" && size >= 36)
            {
                info.Rate = (int)BitConverter.ToUInt32(b, dataStart + 28);
            }
            else if (id == "rate" && size >= 4)
            {
                info.Rate = (int)BitConverter.ToUInt32(b, dataStart);
            }
            else if (id == "icon")
            {
                var sub = new byte[size];
                Buffer.BlockCopy(b, dataStart, sub, 0, size);
                List<Entry> entries = ParseCur(sub);
                if (entries != null && entries.Count > 0)
                {
                    info.Frames.Add(entries);
                }
            }
            else if (id == "LIST" && size >= 4)
            {
                WalkRiff(b, dataStart + 4, dataStart + size, info);
            }

            off = dataStart + size + (size % 2);
        }
    }

    private static Image DecodeDib(byte[] dib)
    {
        int biSize = BitConverter.ToInt32(dib, 0);
        int w = BitConverter.ToInt32(dib, 4);
        int h = Math.Abs(BitConverter.ToInt32(dib, 8)) / 2;
        int bpp = BitConverter.ToInt16(dib, 14);
        int rowBytes = ((w * bpp) + 31) / 32 * 4;
        int andRow = (w + 31) / 32 * 4;
        int xorOff = biSize + (bpp <= 8 ? (1 << bpp) * 4 : 0);
        int andOff = xorOff + (rowBytes * h);

        var img = new Image { W = w, H = h, Bgra = new byte[w * h * 4] };
        for (int y = 0; y < h; y++)
        {
            int srcRow = h - 1 - y;
            for (int x = 0; x < w; x++)
            {
                byte r = 0, g = 0, b = 0, a = 255;
                if (bpp == 32)
                {
                    int p = xorOff + (srcRow * rowBytes) + (x * 4);
                    b = dib[p];
                    g = dib[p + 1];
                    r = dib[p + 2];
                    a = dib[p + 3];
                }
                else if (bpp == 24)
                {
                    int p = xorOff + (srcRow * rowBytes) + (x * 3);
                    b = dib[p];
                    g = dib[p + 1];
                    r = dib[p + 2];
                }
                else if (bpp <= 8)
                {
                    int bitIndex = x * bpp;
                    int by = dib[xorOff + (srcRow * rowBytes) + (bitIndex >> 3)];
                    int idx = (by >> (8 - bpp - (bitIndex & 7))) & ((1 << bpp) - 1);
                    int pp = biSize + (idx * 4);
                    b = dib[pp];
                    g = dib[pp + 1];
                    r = dib[pp + 2];
                }

                int mp = andOff + (srcRow * andRow) + (x >> 3);
                bool transparent = mp < dib.Length && ((dib[mp] >> (7 - (x & 7))) & 1) == 1;
                if (bpp == 32)
                {
                    if (a == 0 && !transparent)
                    {
                        a = 255;
                    }
                }
                else if (transparent)
                {
                    a = 0;
                }

                int o = ((y * w) + x) * 4;
                img.Bgra[o] = b;
                img.Bgra[o + 1] = g;
                img.Bgra[o + 2] = r;
                img.Bgra[o + 3] = a;
            }
        }

        return img;
    }

    private static Image Resample(Image src, int dstW, int dstH, bool hardEdge)
    {
        if (dstW == src.W && dstH == src.H)
        {
            return src;
        }

        var dst = new Image { W = dstW, H = dstH, Bgra = new byte[dstW * dstH * 4] };
        double kx = (double)src.W / dstW;
        double ky = (double)src.H / dstH;

        if (hardEdge)
        {
            for (int y = 0; y < dstH; y++)
            {
                int sy = Math.Min(src.H - 1, (int)((y + 0.5) * ky));
                for (int x = 0; x < dstW; x++)
                {
                    int sx = Math.Min(src.W - 1, (int)((x + 0.5) * kx));
                    int p = ((sy * src.W) + sx) * 4;
                    int o = ((y * dstW) + x) * 4;
                    dst.Bgra[o] = src.Bgra[p];
                    dst.Bgra[o + 1] = src.Bgra[p + 1];
                    dst.Bgra[o + 2] = src.Bgra[p + 2];
                    dst.Bgra[o + 3] = src.Bgra[p + 3];
                }
            }

            return dst;
        }

        // 预乘面积平均：先横后纵，权重按重叠面积
        var tmp = new float[src.H * dstW * 4];
        for (int y = 0; y < src.H; y++)
        {
            for (int x = 0; x < dstW; x++)
            {
                double a0 = x * kx, a1 = (x + 1) * kx;
                double sr = 0, sg = 0, sb = 0, sa = 0, sw = 0;
                for (int i = (int)Math.Floor(a0); i < (int)Math.Ceiling(a1); i++)
                {
                    double ov = Math.Min(a1, i + 1) - Math.Max(a0, i);
                    if (ov <= 0 || i < 0 || i >= src.W)
                    {
                        continue;
                    }

                    int p = ((y * src.W) + i) * 4;
                    double al = src.Bgra[p + 3] / 255.0;
                    sr += src.Bgra[p + 2] * al * ov;
                    sg += src.Bgra[p + 1] * al * ov;
                    sb += src.Bgra[p] * al * ov;
                    sa += al * ov;
                    sw += ov;
                }

                int o = ((y * dstW) + x) * 4;
                if (sw > 0)
                {
                    tmp[o] = (float)(sr / sw);
                    tmp[o + 1] = (float)(sg / sw);
                    tmp[o + 2] = (float)(sb / sw);
                    tmp[o + 3] = (float)(sa / sw);
                }
            }
        }

        for (int y = 0; y < dstH; y++)
        {
            double a0 = y * ky, a1 = (y + 1) * ky;
            for (int x = 0; x < dstW; x++)
            {
                double sr = 0, sg = 0, sb = 0, sa = 0, sw = 0;
                for (int i = (int)Math.Floor(a0); i < (int)Math.Ceiling(a1); i++)
                {
                    double ov = Math.Min(a1, i + 1) - Math.Max(a0, i);
                    if (ov <= 0 || i < 0 || i >= src.H)
                    {
                        continue;
                    }

                    int p = ((i * dstW) + x) * 4;
                    sr += tmp[p] * ov;
                    sg += tmp[p + 1] * ov;
                    sb += tmp[p + 2] * ov;
                    sa += tmp[p + 3] * ov;
                    sw += ov;
                }

                if (sw <= 0)
                {
                    continue;
                }

                double alpha = sa / sw;
                int o = ((y * dstW) + x) * 4;
                // sr/sg/sb 是「已乘 alpha 的面积加权和」，sa 是同权重的 alpha 和；
                // 还原直通色要除以 sa（再除 sw 会把亮度放大 k=src.W/size 倍 -> 过曝）
                if (sa > 1e-4)
                {
                    dst.Bgra[o] = (byte)Math.Round(Math.Min(255, sb / sa));
                    dst.Bgra[o + 1] = (byte)Math.Round(Math.Min(255, sg / sa));
                    dst.Bgra[o + 2] = (byte)Math.Round(Math.Min(255, sr / sa));
                }

                dst.Bgra[o + 3] = (byte)Math.Round(Math.Min(255, alpha * 255));
            }
        }

        return dst;
    }

    private static byte[] BuildCur(Image img, int hx, int hy)
    {
        int w = img.W;
        int h = img.H;
        hx = Math.Max(0, Math.Min(w - 1, hx));
        hy = Math.Max(0, Math.Min(h - 1, hy));
        int rowBytes = w * 4;
        int andRow = ((w + 31) / 32) * 4;
        int dibSize = 40 + (rowBytes * h) + (andRow * h);
        var buf = new byte[6 + 16 + dibSize];

        buf[2] = 2;      // type = cursor
        buf[4] = 1;      // 1 个尺寸档
        int o = 6;
        buf[o] = (byte)(w == 256 ? 0 : w);
        buf[o + 1] = (byte)(h == 256 ? 0 : h);
        BitConverter.GetBytes((ushort)hx).CopyTo(buf, o + 4);
        BitConverter.GetBytes((ushort)hy).CopyTo(buf, o + 6);
        BitConverter.GetBytes((uint)dibSize).CopyTo(buf, o + 8);
        BitConverter.GetBytes((uint)(6 + 16)).CopyTo(buf, o + 12);

        int d = 6 + 16;
        BitConverter.GetBytes(40).CopyTo(buf, d);
        BitConverter.GetBytes(w).CopyTo(buf, d + 4);
        BitConverter.GetBytes(h * 2).CopyTo(buf, d + 8);
        BitConverter.GetBytes((ushort)1).CopyTo(buf, d + 12);
        BitConverter.GetBytes((ushort)32).CopyTo(buf, d + 14);
        BitConverter.GetBytes(0).CopyTo(buf, d + 16);
        BitConverter.GetBytes((rowBytes * h) + (andRow * h)).CopyTo(buf, d + 20);
        BitConverter.GetBytes(2835).CopyTo(buf, d + 24);
        BitConverter.GetBytes(2835).CopyTo(buf, d + 28);

        int xorOff = d + 40;
        int andOff = xorOff + (rowBytes * h);
        for (int y = 0; y < h; y++)
        {
            int srcRow = h - 1 - y;
            for (int x = 0; x < w; x++)
            {
                int p = ((srcRow * w) + x) * 4;
                int q = xorOff + (y * rowBytes) + (x * 4);
                buf[q] = img.Bgra[p];
                buf[q + 1] = img.Bgra[p + 1];
                buf[q + 2] = img.Bgra[p + 2];
                buf[q + 3] = img.Bgra[p + 3];
                if (img.Bgra[p + 3] == 0)
                {
                    buf[andOff + (y * andRow) + (x >> 3)] |= (byte)(0x80 >> (x & 7));
                }
            }
        }

        return buf;
    }

    private static byte[] RiffChunk(string id, byte[] data)
    {
        int pad = data.Length % 2;
        var buf = new byte[8 + data.Length + pad];
        Encoding.ASCII.GetBytes(id).CopyTo(buf, 0);
        BitConverter.GetBytes(data.Length).CopyTo(buf, 4);
        data.CopyTo(buf, 8);
        return buf;
    }

    private static byte[] BuildAni(List<(Image Img, int Hx, int Hy)> frames, int rate)
    {
        var icons = new List<byte[]>();
        int framBodyLen = 4;
        foreach ((Image img, int hx, int hy) in frames)
        {
            byte[] chunk = RiffChunk("icon", BuildCur(img, hx, hy));
            icons.Add(chunk);
            framBodyLen += chunk.Length;
        }

        var anih = new byte[36];
        int aniW = 0, aniH = 0;
        foreach ((Image img, int hx, int hy) in frames)
        {
            if (img.W > aniW) { aniW = img.W; }
            if (img.H > aniH) { aniH = img.H; }
        }

        BitConverter.GetBytes(36).CopyTo(anih, 0);
        BitConverter.GetBytes(frames.Count).CopyTo(anih, 4);
        BitConverter.GetBytes(frames.Count).CopyTo(anih, 8);
        BitConverter.GetBytes(aniW).CopyTo(anih, 12);
        BitConverter.GetBytes(aniH).CopyTo(anih, 16);
        BitConverter.GetBytes(32).CopyTo(anih, 20);
        BitConverter.GetBytes(1).CopyTo(anih, 24);
        BitConverter.GetBytes(rate).CopyTo(anih, 28);
        BitConverter.GetBytes(1).CopyTo(anih, 32);

        var rateBuf = new byte[4 * frames.Count];
        for (int i = 0; i < frames.Count; i++)
        {
            BitConverter.GetBytes(rate).CopyTo(rateBuf, i * 4);
        }

        var fram = new byte[8 + framBodyLen];
        Encoding.ASCII.GetBytes("LIST").CopyTo(fram, 0);
        BitConverter.GetBytes(framBodyLen).CopyTo(fram, 4);
        Encoding.ASCII.GetBytes("fram").CopyTo(fram, 8);
        int pos = 12;
        foreach (byte[] chunk in icons)
        {
            chunk.CopyTo(fram, pos);
            pos += chunk.Length;
        }

        var body = new List<byte>();
        body.AddRange(Encoding.ASCII.GetBytes("ACON"));
        body.AddRange(RiffChunk("anih", anih));
        body.AddRange(RiffChunk("rate", rateBuf));
        body.AddRange(fram);
        byte[] bodyArr = body.ToArray();

        var head = new byte[8];
        Encoding.ASCII.GetBytes("RIFF").CopyTo(head, 0);
        BitConverter.GetBytes(bodyArr.Length).CopyTo(head, 4);

        var result = new byte[8 + bodyArr.Length];
        head.CopyTo(result, 0);
        bodyArr.CopyTo(result, 8);
        return result;
    }
}
