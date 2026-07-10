#!/usr/bin/env python3
"""
生成 MyWorkAgent 的 Windows 图标 app.ico。
纯标准库实现：手写 PNG 编码 + ICO 封装，4 倍超采样抗锯齿。
设计：圆角方形蓝紫渐变背景 + 白色对勾。
"""
import struct, zlib, math, os

SIZE = 256          # 主图尺寸
SS   = 4            # 超采样倍数
FULL = SIZE * SS    # 渲染分辨率


def clamp(v, lo=0.0, hi=1.0):
    return lo if v < lo else hi if v > hi else v


def smoothstep(edge0, edge1, x):
    t = clamp((x - edge0) / (edge1 - edge0))
    return t * t * (3 - 2 * t)


def lerp(a, b, t):
    return a + (b - a) * t


def blend(dst, idx, color, alpha):
    """alpha 混合到 dst 像素 (idx 为像素起始下标，RGBA)"""
    a = alpha
    dst[idx]     = int(dst[idx]     * (1 - a) + color[0] * a)
    dst[idx + 1] = int(dst[idx + 1] * (1 - a) + color[1] * a)
    dst[idx + 2] = int(dst[idx + 2] * (1 - a) + color[2] * a)
    dst[idx + 3] = int(dst[idx + 3] * (1 - a) + 255 * a)


def rounded_rect_coverage(x, y, x0, y0, x1, y1, r):
    """点 (x,y) 在圆角矩形内的覆盖率 [0,1]"""
    cx = clamp(x, x0 + r, x1 - r)
    cy = clamp(y, y0 + r, y1 - r)
    dx = x - cx
    dy = y - cy
    d = math.hypot(dx, dy)
    if d <= r - 1:
        return 1.0
    if d >= r + 1:
        return 0.0
    return clamp(r - d)  # 1px 软边


def seg_coverage(px, py, ax, ay, bx, by, w):
    """点 (px,py) 到线段 ab 的距离，返回覆盖率（粗细 w 的圆头描边）"""
    vx, vy = bx - ax, by - ay
    seg_len2 = vx * vx + vy * vy
    t = 0.0 if seg_len2 < 1e-9 else clamp(((px - ax) * vx + (py - ay) * vy) / seg_len2)
    cx, cy = ax + t * vx, ay + t * vy
    d = math.hypot(px - cx, py - cy)
    half = w / 2
    if d <= half - 1:
        return 1.0
    if d >= half + 1:
        return 0.0
    return clamp(half - d)


def render(scaled_size):
    """渲染 scaled_size 尺寸的 RGBA 图像，返回 bytes"""
    s = scaled_size
    full = s * SS
    # 圆角矩形与对勾坐标（按 scaled_size 归一化）
    m = s * 0.03125            # 外边距
    x0, y0, x1, y1 = m, m, s - m, s - m
    r = s * 0.22               # 圆角半径
    # 对勾三点
    p1 = (s * 0.30, s * 0.52)
    p2 = (s * 0.44, s * 0.66)
    p3 = (s * 0.72, s * 0.34)
    w = s * 0.118              # 描边粗细
    # 渐变色
    top = (79, 70, 229)        # indigo-600
    bot = (37, 99, 235)        # blue-600
    white = (255, 255, 255)

    buf = bytearray(full * full * 4)
    inv = 1.0 / full
    for j in range(full):
        y = j * inv * s
        row = j * full * 4
        for i in range(full):
            x = i * inv * s
            # 背景圆角矩形 + 渐变
            cov = rounded_rect_coverage(x, y, x0, y0, x1, y1, r)
            if cov > 0:
                gt = y / s  # 0 顶 → 1 底
                col = (int(lerp(top[0], bot[0], gt)), int(lerp(top[1], bot[1], gt)), int(lerp(top[2], bot[2], gt)))
            else:
                col = (0, 0, 0)
            idx = row + i * 4
            buf[idx]     = col[0]
            buf[idx + 1] = col[1]
            buf[idx + 2] = col[2]
            buf[idx + 3] = int(255 * cov)
            # 对勾
            d1 = seg_coverage(x, y, p1[0], p1[1], p2[0], p2[1], w)
            d2 = seg_coverage(x, y, p2[0], p2[1], p3[0], p3[1], w)
            cv = d1 if d1 > d2 else d2
            if cv > 0:
                blend(buf, idx, white, cv * (cov if cov < 1 else 1))

    # 下采样 (SS x SS 块平均)
    out = bytearray(s * s * 4)
    for j in range(s):
        for i in range(s):
            sr, sg, sb, sa = 0, 0, 0, 0
            for dj in range(SS):
                base = ((j * SS + dj) * full + i * SS) * 4
                for di in range(SS):
                    sr += buf[base + di * 4]
                    sg += buf[base + di * 4 + 1]
                    sb += buf[base + di * 4 + 2]
                    sa += buf[base + di * 4 + 3]
            n = SS * SS
            o = (j * s + i) * 4
            out[o]     = sr // n
            out[o + 1] = sg // n
            out[o + 2] = sb // n
            out[o + 3] = sa // n
    return bytes(out)


def png_encode(rgba, w, h):
    """把 RGBA 像素编码为 PNG bytes"""
    def chunk(typ, data):
        c = struct.pack(">I", len(data)) + typ + data
        return c + struct.pack(">I", zlib.crc32(typ + data) & 0xffffffff)
    sig = b"\x89PNG\r\n\x1a\n"
    ihdr = struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)
    # 每行前加 filter byte 0
    raw = bytearray()
    stride = w * 4
    for j in range(h):
        raw.append(0)
        raw += rgba[j * stride:(j + 1) * stride]
    idat = zlib.compress(bytes(raw), 9)
    return sig + chunk(b"IHDR", ihdr) + chunk(b"IDAT", idat) + chunk(b"IEND", b"")


def ico_encode(images):
    """images: [(size, png_bytes), ...] → ICO bytes"""
    count = len(images)
    header = struct.pack("<HHH", 0, 1, count)
    entries = b""
    data = b""
    offset = 6 + count * 16
    for size, png in images:
        w = 0 if size == 256 else size
        h = 0 if size == 256 else size
        entries += struct.pack("<BBBBHHII", w, h, 0, 0, 1, 32, len(png), offset)
        data += png
        offset += len(png)
    return header + entries + data


def main():
    sizes = [256, 64, 48, 32, 16]
    imgs = []
    for s in sizes:
        print(f"渲染 {s}x{s} ...")
        rgba = render(s)
        png = png_encode(rgba, s, s)
        imgs.append((s, png))
    ico = ico_encode(imgs)
    out = os.path.join(os.path.dirname(__file__), "app.ico")
    with open(out, "wb") as f:
        f.write(ico)
    print(f"已生成 {out} ({len(ico)} 字节, {len(sizes)} 个尺寸)")


if __name__ == "__main__":
    main()
