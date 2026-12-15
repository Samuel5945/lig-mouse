# -*- coding: utf-8 -*-
"""橘猫主题预览合成（gen-previews.ps1 的 cat 分支专用）。

为什么单独用 Python：ps1 里走 System.Windows.Forms.Cursor.Draw 画 .cur，
在本机 PerMonitorV2 上下文下实际只栅格化约 64px 且落在格子左上角，
SizeNS/SizeWE/No 等细长角色在预览里又小又偏；而系统实机是按真实 DPI 渲染，
所以「只是预览错、实机正常」。这里直接解 .cur/.ani 的最大帧（256），
按内容长边视觉归一、居中，比例与实机一致。

用法（由 gen-previews.ps1 调用，也可单独跑）：
    python build-local/gen-previews-cat.py [--check]

--check 额外把白底 2x 目检图写到临时目录，不污染仓库。
"""
import os
import struct
import sys

try:
    from PIL import Image
except ImportError:
    sys.exit("需要 Pillow：python -m pip install pillow")

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(HERE)
CURDIR = os.path.join(REPO, "src", "modules", "MouseWithoutBorders",
                      "App", "Assets", "Cursors", "cat")
WWW = os.path.join(REPO, "src", "modules", "MouseWithoutBorders",
                   "App", "wwwroot", "assets")

# 与 gen-previews.ps1 的 $order 保持一致（17 个角色）
ORDER = [
    "Arrow.cur", "IBeam.cur", "Hand.cur", "Wait.ani", "AppStarting.ani",
    "Crosshair.cur", "No.cur", "NWPen.cur", "Help.cur", "Person.cur",
    "Pin.cur", "UpArrow.cur", "SizeNS.cur", "SizeWE.cur", "SizeNWSE.cur",
    "SizeNESW.cur", "SizeAll.cur",
]

CELL, COLS = 144, 6
NORM_SIDE = 106        # 内容长边目标像素（格内留白约 19px）
PAD = 8                # 裁剪外扩，保住柔边与投影


def _frame_at(buf, off, size):
    bi = struct.unpack_from("<I", buf, off)[0]
    start = off + bi
    return Image.frombytes("RGBA", (size, size),
                           buf[start:start + size * size * 4],
                           "raw", "BGRA", size * 4, -1)


def _largest_ico(buf, base, end):
    """在 ICO/CUR 目录里取最大一帧。返回 (size, off)。"""
    count = struct.unpack_from("<H", buf, base + 4)[0]
    best = None
    for i in range(max(1, count)):
        entry = base + 6 + i * 16
        size = buf[entry] or 256
        imoff = struct.unpack_from("<I", buf, entry + 12)[0]
        if best is None or size > best[0]:
            best = (size, base + imoff)
    return best


def decode_cur(path):
    buf = open(path, "rb").read()
    size, off = _largest_ico(buf, 0, len(buf))
    return _frame_at(buf, off, size)


def _find_icon_chunks(buf, start, end, out):
    pos = start
    while pos + 8 <= end:
        cid = buf[pos:pos + 4]
        clen = struct.unpack_from("<I", buf, pos + 4)[0]
        body = pos + 8
        if clen < 0 or body + clen > end:
            break
        if cid == b"icon":
            out.append((body, clen))
        elif cid == b"LIST":
            _find_icon_chunks(buf, body + 4, body + clen, out)
        pos = body + clen + (clen & 1)


def decode_ani(path):
    """取第一帧里最大尺寸的一张。"""
    buf = open(path, "rb").read()
    icons = []
    _find_icon_chunks(buf, 12, len(buf), icons)
    if not icons:
        raise ValueError("没有 icon 帧：" + path)
    off, _ = icons[0]
    size, imoff = _largest_ico(buf, off, off + 4096)
    return _frame_at(buf, imoff, size)


def load(name):
    path = os.path.join(CURDIR, name)
    return decode_ani(path) if name.lower().endswith(".ani") else decode_cur(path)


def _padded_bbox(im, thr=24, pad=PAD):
    bb = im.getchannel("A").point(lambda v: 255 if v > thr else 0).getbbox()
    if not bb:
        return None
    w, h = im.size
    return (max(0, bb[0] - pad), max(0, bb[1] - pad),
            min(w, bb[2] + pad), min(h, bb[3] + pad))


def fit_cell(im, cell=CELL, side=NORM_SIDE, pad=PAD):
    """按内容长边等比缩放并居中到透明方格，保持角色自身比例。"""
    out = Image.new("RGBA", (cell, cell), (0, 0, 0, 0))
    bb = _padded_bbox(im, pad=pad)
    crop = im.crop(bb) if bb else im
    w, h = crop.size
    k = side / max(w, h)
    scaled = crop.resize((max(1, round(w * k)), max(1, round(h * k))),
                         Image.LANCZOS)
    out.alpha_composite(scaled, ((cell - scaled.width) // 2,
                                 (cell - scaled.height) // 2))
    return out


def build_strip():
    rows = (len(ORDER) + COLS - 1) // COLS
    strip = Image.new("RGBA", (COLS * CELL, rows * CELL), (0, 0, 0, 0))
    for i, name in enumerate(ORDER):
        cell = fit_cell(load(name))
        strip.alpha_composite(cell, ((i % COLS) * CELL, (i // COLS) * CELL))
    return strip


def build_thumb(name="Hand.cur", side=80, canvas=96):
    # 缩略图不外扩：部分角色（如 Hand）内容本就顶满方形槽，加了外扩会被裁平
    return fit_cell(load(name), cell=canvas, side=side, pad=0)


def main():
    argv = sys.argv[1:]
    strip = build_strip()
    out_strip = os.path.join(WWW, "theme-preview-cat.png")
    strip.save(out_strip)
    print("wrote {0} ({1}x{2})".format(out_strip, strip.width, strip.height))

    thumb = build_thumb()
    out_thumb = os.path.join(WWW, "theme-thumb-cat.png")
    thumb.save(out_thumb)
    print("wrote {0} ({1}x{2})".format(out_thumb, thumb.width, thumb.height))

    if "--check" in argv:
        import tempfile
        for img, name in ((strip, "preview-cat-white2x.png"),
                          (thumb, "thumb-cat-white4x.png")):
            white = Image.new("RGB", img.size, (255, 255, 255))
            white.paste(img, (0, 0), img)
            z = 2 if img is strip else 4
            path = os.path.join(tempfile.gettempdir(), name)
            white.resize((img.width * z, img.height * z), Image.NEAREST).save(path)
            print("check  " + path)


if __name__ == "__main__":
    main()