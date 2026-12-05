// 指针主题生成器：按几何造型直接光栅化，不依赖任何旧位图。
//   node build-local\pointer-gen.cjs
//   POINTER_GEN_OUT=<目录>  只写该目录（验证用），不碰仓库文件
//
// 造型全部用有符号距离场（SDF）描述，32 单位坐标系：
//   - 极简主题：抗锯齿渲染（1px 解析 AA），外圈纸白 + 墨线 + 纸白填充；
//   - 像素主题：顶点吸附到像素网格、墨线宽度取整、硬边无抗锯齿；
//   任何尺寸都由同一份造型直接生成，边缘天然干净，不存在发虚外晕与透明破洞。
// 产出：内嵌母版（极简 256px / 像素 32px）、dist 下完整 8 档套装、设置页预览图。
const fs = require('fs');
const path = require('path');
const zlib = require('zlib');

const repo = path.resolve(__dirname, '..');
const outRoot = process.env.POINTER_GEN_OUT || '';
const curRoot = outRoot ? path.join(outRoot, 'Cursors') : path.join(repo, 'src/modules/MouseWithoutBorders/App/Assets/Cursors');
const previewDir = outRoot ? path.join(outRoot, 'assets') : path.join(repo, 'src/modules/MouseWithoutBorders/App/wwwroot/assets');
const fullSetDir = outRoot ? path.join(outRoot, 'full8') : path.join(repo, 'dist/pointer-assets-8sizes');
const reportFile = outRoot ? path.join(outRoot, 'report.json') : path.join(repo, 'dist/pointer-gen-report.json');

const ORDER = ['Arrow.cur', 'IBeam.cur', 'Hand.cur', 'Wait.ani', 'AppStarting.ani', 'Crosshair.cur', 'No.cur', 'NWPen.cur', 'Help.cur', 'Person.cur', 'Pin.cur', 'UpArrow.cur', 'SizeNS.cur', 'SizeWE.cur', 'SizeNWSE.cur', 'SizeNESW.cur', 'SizeAll.cur'];
const FULL_SIZES = [32, 48, 64, 96, 128, 160, 192, 256];
const MASTER_SIZES = { minimal: [32, 64, 128, 256], pixel: [32] };
const PREVIEW = { cell: 144, icon: 128, cols: 6 };

const THEME = {
  // minInkPx：小尺寸下墨线至少这么宽（px），否则斜边上没有全深像素，描边会发灰
  minimal: { ink: [15, 18, 23], paper: [255, 255, 255], accent: [150, 152, 155], rim: 1.2, inkW: 1.35, minInkPx: 2.0, aa: true },
  pixel: { ink: [20, 20, 28], paper: [255, 255, 255], accent: [255, 163, 0], rim: 0, inkW: 1.0, minInkPx: 1.0, aa: false },
};
const FRAMES = { minimal: { Wait: 12, AppStarting: 12 }, pixel: { Wait: 8, AppStarting: 8 } };
const RATE = { minimal: 4, pixel: 7 };

/* ---------------- PNG ---------------- */
const crcTable = (() => { const t = new Uint32Array(256); for (let n = 0; n < 256; n++) { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xEDB88320 ^ (c >>> 1) : c >>> 1; t[n] = c >>> 0; } return t; })();
function crc32(b) { let c = 0xFFFFFFFF; for (let i = 0; i < b.length; i++) c = crcTable[(c ^ b[i]) & 0xFF] ^ (c >>> 8); return (c ^ 0xFFFFFFFF) >>> 0; }
function pngChunk(type, data) { const len = Buffer.alloc(4); len.writeUInt32BE(data.length); const td = Buffer.concat([Buffer.from(type, 'ascii'), data]); const crc = Buffer.alloc(4); crc.writeUInt32BE(crc32(td)); return Buffer.concat([len, td, crc]); }
function writePng(file, w, h, rgba) {
  const stride = w * 4 + 1, raw = Buffer.alloc(stride * h);
  for (let y = 0; y < h; y++) { raw[y * stride] = 0; rgba.copy(raw, y * stride + 1, y * w * 4, (y + 1) * w * 4); }
  const ihdr = Buffer.alloc(13); ihdr.writeUInt32BE(w, 0); ihdr.writeUInt32BE(h, 4); ihdr[8] = 8; ihdr[9] = 6;
  fs.writeFileSync(file, Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), pngChunk('IHDR', ihdr), pngChunk('IDAT', zlib.deflateSync(raw, { level: 9 })), pngChunk('IEND', Buffer.alloc(0))]));
}

/* ---------------- SDF 基元 ---------------- */
const clamp = (v, lo, hi) => (v < lo ? lo : v > hi ? hi : v);
function sdSegment(ax, ay, bx, by, x, y) {
  const px = x - ax, py = y - ay, bxx = bx - ax, byy = by - ay;
  const h = clamp((px * bxx + py * byy) / (bxx * bxx + byy * byy || 1), 0, 1);
  return Math.hypot(px - bxx * h, py - byy * h);
}
function sdPolygon(pts, x, y) {
  let d = Infinity, inside = false;
  for (let i = 0, j = pts.length - 1; i < pts.length; j = i++) {
    const [ax, ay] = pts[i], [bx, by] = pts[j];
    d = Math.min(d, sdSegment(ax, ay, bx, by, x, y));
    if ((ay > y) !== (by > y) && x < ((bx - ax) * (y - ay)) / (by - ay) + ax) inside = !inside;
  }
  return inside ? -d : d;
}
function sdCircle(cx, cy, r, x, y) { return Math.hypot(x - cx, y - cy) - r; }
function sdRing(cx, cy, r, half, x, y) { return Math.abs(Math.hypot(x - cx, y - cy) - r) - half; }
function sdBox(cx, cy, hw, hh, x, y) {
  const dx = Math.abs(x - cx) - hw, dy = Math.abs(y - cy) - hh;
  return Math.hypot(Math.max(dx, 0), Math.max(dy, 0)) + Math.min(Math.max(dx, dy), 0);
}
function sdPolyline(pts, x, y) {
  let d = Infinity;
  for (let i = 0; i + 1 < pts.length; i++) d = Math.min(d, sdSegment(pts[i][0], pts[i][1], pts[i + 1][0], pts[i + 1][1], x, y));
  return d;
}
function arcPoints(cx, cy, r, a0, a1, steps) {
  const pts = [];
  for (let i = 0; i <= steps; i++) {
    const a = ((a0 + ((a1 - a0) * i) / steps) * Math.PI) / 180;
    pts.push([cx + r * Math.cos(a), cy + r * Math.sin(a)]);
  }
  return pts;
}
const union = (...ds) => (x, y) => { let m = Infinity; for (const f of ds) m = Math.min(m, f(x, y)); return m; };
const subtract = (a, b) => (x, y) => Math.max(a(x, y), -b(x, y));
const round = (f, r) => (x, y) => f(x, y) - r;

/* ---------------- 造型（32 单位坐标） ---------------- */
// 每个角色返回 { body, accent, hot }；body 为轮廓 SDF（内部为负）。
// snap=true 时顶点吸附到目标像素网格（像素主题用）。
function buildRole(name, scale, snap, frameAngle, themeName) {
  const P = (x, y) => (snap ? [Math.round(x * scale) / scale, Math.round(y * scale) / scale] : [x, y]);
  const poly = pts => { const q = pts.map(p => P(p[0], p[1])); return (x, y) => sdPolygon(q, x, y); };
  const capsule = (ax, ay, bx, by, r) => { const a = P(ax, ay), b = P(bx, by); const rr = snap ? Math.max(1, Math.round(r * scale)) / scale : r; return (x, y) => sdSegment(a[0], a[1], b[0], b[1], x, y) - rr; };
  const circle = (cx, cy, r) => { const c = P(cx, cy); const rr = snap ? Math.max(1, Math.round(r * scale)) / scale : r; return (x, y) => sdCircle(c[0], c[1], rr, x, y); };
  const ring = (cx, cy, r, half) => { const c = P(cx, cy); const rr = snap ? Math.max(1, Math.round(r * scale)) / scale : r; const hh = snap ? Math.max(0.5, Math.round(half * scale)) / scale : half; return (x, y) => sdRing(c[0], c[1], rr, hh, x, y); };
  const box = (cx, cy, hw, hh) => { const c = P(cx, cy); return (x, y) => sdBox(c[0], c[1], hw, hh, x, y); };
  const rot = (pts, deg, cx, cy) => pts.map(([x, y]) => { const a = (deg * Math.PI) / 180, dx = x - cx, dy = y - cy; return [cx + dx * Math.cos(a) - dy * Math.sin(a), cy + dx * Math.sin(a) + dy * Math.cos(a)]; });

  const arrowPts = [[1, 1], [1, 20.5], [5.6, 16], [9.6, 25], [13.4, 23.4], [9.4, 14.6], [16.6, 14.6]];
  const arrow = () => poly(arrowPts);

  switch (name) {
    case 'Arrow':
      return { body: arrow(), accent: null, hot: [1, 1] };

    case 'IBeam':
      return {
        body: union(capsule(16, 4.4, 16, 27.6, 0.7), capsule(11.4, 4.4, 20.6, 4.4, 0.7), capsule(11.4, 27.6, 20.6, 27.6, 0.7)),
        accent: null,
        hot: [16, 16],
      };

    case 'Hand':
      return {
        body: union(
          round(box(15.4, 12.5, 2.6, 8.6), 1.2),
          round(box(20.2, 16.5, 2.3, 5.6), 1.1),
          round(box(24.2, 17.6, 2.1, 4.6), 1.0),
          round(box(17.8, 21.8, 8.4, 5.4), 2.6),
          capsule(10.2, 17.6, 12.6, 22.6, 2.1),
        ),
        accent: null,
        hot: [15.4, 3.4],
      };

    case 'Crosshair': {
      // 中心点只属于像素主题（原图如此）；极简主题保持纯十字
      const dot = themeName === 'pixel' ? circle(16, 16, 1.5) : null;
      return {
        body: union(capsule(4.4, 16, 27.6, 16, 1.5), capsule(16, 4.4, 16, 27.6, 1.5)),
        accent: dot,
        hot: [16, 16],
      };
    }

    case 'No':
      return {
        body: union(ring(16, 16, 9.6, 1.5), capsule(8.4, 8.4, 23.6, 23.6, 1.5)),
        accent: null,
        hot: [16, 16],
      };

    case 'NWPen':
      return {
        body: union(
          round(poly([[20.6, 5.2], [26.4, 11], [14.6, 22.8], [10.4, 21.6], [9.2, 17.4]]), 0.4),
          poly([[9.4, 17.6], [14.2, 22.4], [7.4, 24.8]]),
        ),
        accent: null,
        hot: [7.4, 24.8],
      };

    case 'Help': {
      const hook = arcPoints(22.6, 18.2, 2.3, 195, 345, 10).map(p => P(p[0], p[1]));
      const qr = snap ? Math.max(1, Math.round(0.75 * scale)) / scale : 0.75;
      const q = union(
        (x, y) => sdPolyline(hook, x, y) - qr,
        capsule(24.9, 18.2, 24.9, 20.4, 0.75),
        capsule(24.9, 20.4, 22.6, 21.6, 0.75),
        capsule(22.6, 21.6, 22.6, 22.8, 0.75),
        circle(22.6, 25.6, 1.0),
      );
      return { body: union(arrow(), ring(22.6, 21.4, 7.4, 1.1)), accent: null, hot: [1, 1], extraInk: q };
    }

    case 'Person':
      return {
        body: union(circle(16, 9.4, 4.6), round(box(16, 23.4, 8.6, 4.6), 3.4)),
        accent: null,
        hot: [16, 9.4],
      };

    case 'Pin':
      return {
        body: union(circle(16, 12.2, 7.2), poly([[9.6, 15.4], [22.4, 15.4], [16, 28.4]])),
        accent: null,
        hot: [16, 28.4],
      };

    case 'UpArrow':
      return {
        body: poly([[16, 3], [24.6, 13.4], [19, 13.4], [19, 28], [13, 28], [13, 13.4], [7.4, 13.4]]),
        accent: null,
        hot: [16, 3],
      };

    case 'SizeNS': {
      const pts = [[16, 3], [22.4, 10.4], [18, 10.4], [18, 21.6], [22.4, 21.6], [16, 29], [9.6, 21.6], [14, 21.6], [14, 10.4], [9.6, 10.4]];
      return { body: poly(pts), accent: null, hot: [16, 16] };
    }

    case 'SizeWE': {
      const pts = [[3, 16], [10.4, 9.6], [10.4, 14], [21.6, 14], [21.6, 9.6], [29, 16], [21.6, 22.4], [21.6, 18], [10.4, 18], [10.4, 22.4]];
      return { body: poly(pts), accent: null, hot: [16, 16] };
    }

    case 'SizeNWSE': {
      const base = [[16, 3], [22.4, 10.4], [18, 10.4], [18, 21.6], [22.4, 21.6], [16, 29], [9.6, 21.6], [14, 21.6], [14, 10.4], [9.6, 10.4]];
      return { body: poly(rot(base, 45, 16, 16)), accent: null, hot: [16, 16] };
    }

    case 'SizeNESW': {
      const base = [[16, 3], [22.4, 10.4], [18, 10.4], [18, 21.6], [22.4, 21.6], [16, 29], [9.6, 21.6], [14, 21.6], [14, 10.4], [9.6, 10.4]];
      return { body: poly(rot(base, -45, 16, 16)), accent: null, hot: [16, 16] };
    }

    case 'SizeAll': {
      const v = [[16, 3], [21.6, 9.6], [18, 9.6], [18, 22.4], [21.6, 22.4], [16, 29], [10.4, 22.4], [14, 22.4], [14, 9.6], [10.4, 9.6]];
      const h = [[3, 16], [9.6, 10.4], [9.6, 14], [22.4, 14], [22.4, 10.4], [29, 16], [22.4, 21.6], [22.4, 18], [9.6, 18], [9.6, 21.6]];
      return { body: union(poly(v), poly(h)), accent: null, hot: [16, 16] };
    }

    case 'Wait': {
      const a0 = frameAngle || 0;
      const arc = arcPoints(16, 16, 6.4, a0, a0 + 130, 14);
      return {
        body: ring(16, 16, 10.4, 1.6),
        accent: (x, y) => sdPolyline(arc, x, y) - 1.0,
        hot: [16, 16],
      };
    }

    case 'AppStarting': {
      const a0 = frameAngle || 0;
      const arc = arcPoints(23.4, 23.4, 2.6, a0, a0 + 140, 10);
      return {
        body: union(arrow(), ring(23.4, 23.4, 5.6, 1.1)),
        accent: (x, y) => sdPolyline(arc, x, y) - 0.75,
        hot: [1, 1],
      };
    }

    default:
      throw new Error('unknown role ' + name);
  }
}

/* ---------------- 渲染 ---------------- */
function render(name, themeName, S, frameAngle) {
  const th = THEME[themeName];
  const scale = S / 32;
  const snap = !th.aa;
  const role = buildRole(name, scale, snap, frameAngle, themeName);
  const inkW = th.aa ? Math.max(th.inkW, th.minInkPx / scale) : Math.max(1, Math.round(th.inkW * scale)) / scale;
  const rim = th.aa ? th.rim : 0;
  const aa = 1 / scale; // 1px 对应的单位长度
  const rgba = Buffer.alloc(S * S * 4);
  const cov = (d) => (th.aa ? clamp(0.5 - d / aa, 0, 1) : (d <= 0 ? 1 : 0));

  for (let y = 0; y < S; y++) {
    for (let x = 0; x < S; x++) {
      const ux = (x + 0.5) / scale, uy = (y + 0.5) / scale;
      const d = role.body(ux, uy);
      const outer = cov(d - rim);
      // 点缀（旋转弧、中心点）与"?"字形可能落在主体空洞里，必须计入轮廓，否则会被透明掉
      const acc = role.accent ? cov(role.accent(ux, uy)) : 0;
      const extra = role.extraInk ? cov(role.extraInk(ux, uy)) : 0;
      const alpha = Math.max(outer, acc, extra);
      if (alpha <= 0) continue;
      const bodyIn = cov(d);
      const innerIn = cov(d + inkW);
      let inkAmt = bodyIn * (1 - innerIn);
      if (extra > inkAmt) inkAmt = extra;
      if (inkAmt > 1) inkAmt = 1;
      let r = th.paper[0] + (th.ink[0] - th.paper[0]) * inkAmt;
      let g = th.paper[1] + (th.ink[1] - th.paper[1]) * inkAmt;
      let b = th.paper[2] + (th.ink[2] - th.paper[2]) * inkAmt;
      if (acc > 0) {
        r += (th.accent[0] - r) * acc;
        g += (th.accent[1] - g) * acc;
        b += (th.accent[2] - b) * acc;
      }
      const o = (y * S + x) * 4;
      rgba[o] = Math.round(r); rgba[o + 1] = Math.round(g); rgba[o + 2] = Math.round(b);
      rgba[o + 3] = Math.round(alpha * 255);
    }
  }

  // 热点：按造型给出，再吸附到最近的可见像素
  let hx = clamp(Math.round(role.hot[0] * scale), 0, S - 1);
  let hy = clamp(Math.round(role.hot[1] * scale), 0, S - 1);
  if (rgba[(hy * S + hx) * 4 + 3] === 0) {
    let best = Infinity, bx = hx, by = hy;
    const radius = Math.max(4, S / 8);
    for (let yy = Math.max(0, hy - radius); yy <= Math.min(S - 1, hy + radius); yy++) {
      for (let xx = Math.max(0, hx - radius); xx <= Math.min(S - 1, hx + radius); xx++) {
        if (rgba[(yy * S + xx) * 4 + 3] === 0) continue;
        const dd = (xx - hx) * (xx - hx) + (yy - hy) * (yy - hy);
        if (dd < best) { best = dd; bx = xx; by = yy; }
      }
    }
    hx = bx; hy = by;
  }

  return { size: S, hx, hy, rgba };
}

/* ---------------- 像素主题档位：与运行时一致，由 32px 母版最近邻放大 ---------------- */
function nearestScale(rgba, from, to) {
  if (from === to) return rgba;
  const out = Buffer.alloc(to * to * 4), k = from / to;
  for (let y = 0; y < to; y++) for (let x = 0; x < to; x++) {
    const p = (Math.min(from - 1, Math.floor((y + 0.5) * k)) * from + Math.min(from - 1, Math.floor((x + 0.5) * k))) * 4;
    const o = (y * to + x) * 4;
    out[o] = rgba[p]; out[o + 1] = rgba[p + 1]; out[o + 2] = rgba[p + 2]; out[o + 3] = rgba[p + 3];
  }
  return out;
}
function scaleHot(v, from, to) { return Math.round(v * to / from); }
function snapHot(rgba, S, hx, hy) {
  if (rgba[(hy * S + hx) * 4 + 3] !== 0) return [hx, hy];
  let best = Infinity, bx = hx, by = hy;
  const radius = Math.max(4, S / 8);
  for (let yy = Math.max(0, hy - radius); yy <= Math.min(S - 1, hy + radius); yy++) {
    for (let xx = Math.max(0, hx - radius); xx <= Math.min(S - 1, hx + radius); xx++) {
      if (rgba[(yy * S + xx) * 4 + 3] === 0) continue;
      const d = (xx - hx) * (xx - hx) + (yy - hy) * (yy - hy);
      if (d < best) { best = d; bx = xx; by = yy; }
    }
  }
  return [bx, by];
}

/* ---------------- 写出 ---------------- */
function dibFor(rgba, S) {
  const rowBytes = S * 4, andRow = Math.floor((S + 31) / 32) * 4;
  const dib = Buffer.alloc(40 + rowBytes * S + andRow * S);
  dib.writeUInt32LE(40, 0); dib.writeInt32LE(S, 4); dib.writeInt32LE(S * 2, 8);
  dib.writeUInt16LE(1, 12); dib.writeUInt16LE(32, 14); dib.writeUInt32LE(0, 16);
  dib.writeUInt32LE(rowBytes * S + andRow * S, 20);
  dib.writeInt32LE(2835, 24); dib.writeInt32LE(2835, 28);
  for (let y = 0; y < S; y++) {
    const srcRow = S - 1 - y;
    for (let x = 0; x < S; x++) {
      const p = (srcRow * S + x) * 4, q = 40 + y * rowBytes + x * 4;
      dib[q] = rgba[p + 2]; dib[q + 1] = rgba[p + 1]; dib[q + 2] = rgba[p]; dib[q + 3] = rgba[p + 3];
    }
  }
  const andOff = 40 + rowBytes * S;
  for (let y = 0; y < S; y++) {
    const srcRow = S - 1 - y;
    for (let x = 0; x < S; x++) {
      if (rgba[(srcRow * S + x) * 4 + 3] === 0) dib[andOff + y * andRow + (x >> 3)] |= 0x80 >> (x & 7);
    }
  }
  return dib;
}
function curBuffer(entries) {
  const n = entries.length, header = Buffer.alloc(6 + 16 * n), dibs = [];
  header.writeUInt16LE(0, 0); header.writeUInt16LE(2, 2); header.writeUInt16LE(n, 4);
  let offset = header.length;
  entries.forEach((e, i) => {
    const dib = dibFor(e.rgba, e.size); dibs.push(dib);
    const o = 6 + i * 16;
    header[o] = e.size === 256 ? 0 : e.size; header[o + 1] = e.size === 256 ? 0 : e.size;
    header.writeUInt16LE(e.hx, o + 4); header.writeUInt16LE(e.hy, o + 6);
    header.writeUInt32LE(dib.length, o + 8); header.writeUInt32LE(offset, o + 12);
    offset += dib.length;
  });
  return Buffer.concat([header, ...dibs]);
}
function riffChunk(id, data) {
  const head = Buffer.alloc(8); head.write(id, 0, 'ascii'); head.writeUInt32LE(data.length, 4);
  return Buffer.concat([head, data, data.length % 2 ? Buffer.alloc(1) : Buffer.alloc(0)]);
}
function aniBuffer(frames, rate) {
  const icons = frames.map(f => riffChunk('icon', curBuffer(f)));
  const anih = Buffer.alloc(36);
  anih.writeUInt32LE(36, 0); anih.writeUInt32LE(frames.length, 4); anih.writeUInt32LE(frames.length, 8);
  anih.writeUInt32LE(32, 12); anih.writeUInt32LE(32, 16); anih.writeUInt32LE(32, 20);
  anih.writeUInt32LE(1, 24); anih.writeUInt32LE(rate, 28); anih.writeUInt32LE(1, 32);
  const rateBuf = Buffer.alloc(4 * frames.length);
  for (let i = 0; i < frames.length; i++) rateBuf.writeUInt32LE(rate, i * 4);
  const framBody = Buffer.concat([Buffer.from('fram', 'ascii'), ...icons]);
  const framHead = Buffer.alloc(8); framHead.write('LIST', 0, 'ascii'); framHead.writeUInt32LE(framBody.length, 4);
  const body = Buffer.concat([Buffer.from('ACON', 'ascii'), riffChunk('anih', anih), riffChunk('rate', rateBuf), framHead, framBody]);
  const head = Buffer.alloc(8); head.write('RIFF', 0, 'ascii'); head.writeUInt32LE(body.length, 4);
  return Buffer.concat([head, body]);
}

/* ---------------- 指标 ---------------- */
function metrics(rgba, S) {
  let ink = 0, semi = 0, holes = 0;
  const ramps = [];
  for (let y = 0; y < S; y++) {
    let first = -1;
    for (let x = 0; x < S; x++) if (rgba[(y * S + x) * 4 + 3] > 0) { first = x; break; }
    if (first >= 0) { let r = 0, x = first; while (x < S && rgba[(y * S + x) * 4 + 3] < 200) { r++; x++; } ramps.push(r); }
    for (let x = 0; x < S; x++) {
      const a = rgba[(y * S + x) * 4 + 3];
      if (a > 0) { ink++; if (a < 255) semi++; }
      if (x > 0 && x < S - 1 && a === 0 && rgba[(y * S + x - 1) * 4 + 3] > 0 && rgba[(y * S + x + 1) * 4 + 3] > 0) holes++;
    }
  }
  const med = a => { const s = [...a].sort((x, y) => x - y); return s.length ? s[Math.floor(s.length / 2)] : 0; };
  return { ink, semi, holes, rampMedian: med(ramps) };
}

/* ---------------- 主流程 ---------------- */
const report = { generated: new Date().toISOString(), themes: {} };
for (const theme of ['minimal', 'pixel']) {
  const th = THEME[theme];
  const outDir = path.join(curRoot, theme);
  const fullDir = path.join(fullSetDir, theme);
  fs.mkdirSync(outDir, { recursive: true });
  fs.mkdirSync(previewDir, { recursive: true });
  fs.mkdirSync(fullDir, { recursive: true });
  const masterSizes = MASTER_SIZES[theme];
  const masterSize = Math.max(...masterSizes);
  const themeReport = { masterSizes, theme: th, files: {} };
  const cells = [];

  for (const file of ORDER) {
    const role = file.replace(/\.(cur|ani)$/, '');
    const isAni = file.endsWith('.ani');
    const frames = isAni ? FRAMES[theme][role] : 1;
    const angleOf = i => (i * 360) / frames;

    const master = [];
    const full = [];
    for (let i = 0; i < frames; i++) {
      master.push(masterSizes.map(S => render(role, theme, S, angleOf(i))));
      if (theme === 'pixel') {
        // 与运行时同一画法：32px 母版最近邻放大，热点同比缩放后吸附到指针上
        const base = master[i][0];
        full.push(FULL_SIZES.map(S => {
          const rgba = nearestScale(base.rgba, base.size, S);
          const [hx, hy] = snapHot(rgba, S, clamp(scaleHot(base.hx, base.size, S), 0, S - 1), clamp(scaleHot(base.hy, base.size, S), 0, S - 1));
          return { size: S, hx, hy, rgba };
        }));
      } else {
        full.push(FULL_SIZES.map(S => render(role, theme, S, angleOf(i))));
      }
    }

    if (isAni) {
      fs.writeFileSync(path.join(outDir, file), aniBuffer(master, RATE[theme]));
      fs.writeFileSync(path.join(fullDir, file), aniBuffer(full, RATE[theme]));
    } else {
      fs.writeFileSync(path.join(outDir, file), curBuffer(master[0]));
      fs.writeFileSync(path.join(fullDir, file), curBuffer(full[0]));
    }

    const m = master[0][master[0].length - 1];
    themeReport.files[file] = {
      frames,
      rate: isAni ? RATE[theme] : 0,
      masterSizes,
      masterHot: [m.hx, m.hy],
      masterHotInsideInk: m.rgba[(m.hy * masterSize + m.hx) * 4 + 3] > 0,
      masterMetrics: metrics(m.rgba, masterSize),
      fullSizes: FULL_SIZES,
    };
    cells.push({ role, rgba: render(role, theme, PREVIEW.icon, 0).rgba });
  }

  const rows = Math.ceil(cells.length / PREVIEW.cols);
  const W = PREVIEW.cols * PREVIEW.cell, H = rows * PREVIEW.cell;
  const sheet = Buffer.alloc(W * H * 4);
  cells.forEach((c, i) => {
    const cx = (i % PREVIEW.cols) * PREVIEW.cell + Math.floor((PREVIEW.cell - PREVIEW.icon) / 2);
    const cy = Math.floor(i / PREVIEW.cols) * PREVIEW.cell + Math.floor((PREVIEW.cell - PREVIEW.icon) / 2);
    const S = PREVIEW.icon;
    for (let y = 0; y < S; y++) for (let x = 0; x < S; x++) {
      const p = (y * S + x) * 4, a = c.rgba[p + 3] / 255;
      if (a === 0) continue;
      const o = ((cy + y) * W + cx + x) * 4;
      sheet[o] = Math.round(c.rgba[p] * a + sheet[o] * (1 - a));
      sheet[o + 1] = Math.round(c.rgba[p + 1] * a + sheet[o + 1] * (1 - a));
      sheet[o + 2] = Math.round(c.rgba[p + 2] * a + sheet[o + 2] * (1 - a));
      sheet[o + 3] = Math.round(a * 255 + sheet[o + 3] * (1 - a));
    }
  });
  writePng(path.join(previewDir, `theme-preview-${theme}.png`), W, H, sheet);

  report.themes[theme] = themeReport;
  console.log(`[${theme}] masters=${masterSizes.join('/')}px files=${ORDER.length}`);
  for (const [file, info] of Object.entries(themeReport.files)) {
    console.log(`  ${file.padEnd(16)} frames=${info.frames} hot=${JSON.stringify(info.masterHot)} inside=${info.masterHotInsideInk} ink=${info.masterMetrics.ink} semi=${info.masterMetrics.semi} holes=${info.masterMetrics.holes} ramp=${info.masterMetrics.rampMedian}px`);
  }
}
fs.writeFileSync(reportFile, JSON.stringify(report, null, 2));
console.log('report: ' + reportFile);
console.log('full 8-size set: ' + fullSetDir);
