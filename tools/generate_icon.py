#!/usr/bin/env python3
"""Generates the unique Floating app icon set (pure stdlib PNG rasterizer)."""
import math
import os
import struct
import zlib

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def clamp(v, lo=0.0, hi=1.0):
    return lo if v < lo else hi if v > hi else v


def smooth(edge0, edge1, x):
    if edge0 == edge1:
        return 0.0 if x < edge0 else 1.0
    t = clamp((x - edge0) / (edge1 - edge0))
    return t * t * (3.0 - 2.0 * t)


def mix(a, b, t):
    return a + (b - a) * t


def mix3(a, b, t):
    return (mix(a[0], b[0], t), mix(a[1], b[1], t), mix(a[2], b[2], t))


def blend(dst, src, alpha):
    if alpha <= 0.0:
        return dst
    dr, dg, db, da = dst
    sr, sg, sb = src
    a = clamp(alpha)
    oa = a + da * (1.0 - a)
    if oa <= 1e-9:
        return (0.0, 0.0, 0.0, 0.0)
    orr = (sr * a + dr * da * (1.0 - a)) / oa
    og = (sg * a + dg * da * (1.0 - a)) / oa
    ob = (sb * a + db * da * (1.0 - a)) / oa
    return (orr, og, ob, oa)


def sdf_round_rect(x, y, cx, cy, hx, hy, r):
    qx = abs(x - cx) - hx + r
    qy = abs(y - cy) - hy + r
    ax = max(qx, 0.0)
    ay = max(qy, 0.0)
    return math.sqrt(ax * ax + ay * ay) + min(max(qx, qy), 0.0) - r


def sdf_circle(x, y, cx, cy, r):
    return math.hypot(x - cx, y - cy) - r


def sdf_poly(x, y, pts):
    # Convex polygon signed distance (negative inside).
    cx = sum(p[0] for p in pts) / len(pts)
    cy = sum(p[1] for p in pts) / len(pts)
    sign = 1.0
    d = -1e9
    n = len(pts)
    for i in range(n):
        ax, ay = pts[i]
        bx, by = pts[(i + 1) % n]
        ex, ey = bx - ax, by - ay
        el = math.hypot(ex, ey)
        if el <= 1e-9:
            continue
        # cross(edge, point - a)
        c = (ex * (y - ay) - ey * (x - ax)) / el
        cc = (ex * (cy - ay) - ey * (cx - ax)) / el
        if i == 0:
            sign = -1.0 if cc >= 0 else 1.0
        d = max(d, sign * c)
    return d


def render(size, with_bg, emblem_scale=1.0):
    aa = 2.0 / size
    rows = []
    # Emblem center used when scaling down for the adaptive foreground safe zone.
    ecx, ecy = 0.06, 0.12
    inv_scale = 1.0 / emblem_scale
    for iy in range(size):
        row = bytearray()
        v = ((iy + 0.5) / size) * 2.0 - 1.0
        for ix in range(size):
            u = ((ix + 0.5) / size) * 2.0 - 1.0
            if with_bg:
                t = clamp((u + v + 2.0) / 4.0)
                base = mix3((9.0, 14.0, 34.0), (26.0, 38.0, 96.0), t)
                # Soft glow top-left.
                g1 = clamp(1.0 - math.hypot(u + 0.55, v + 0.60) / 1.25, 0.0, 1.0)
                g1 = g1 * g1 * 0.45
                base = mix3(base, (46.0, 86.0, 190.0), g1)
                # Soft mint glow bottom-right.
                g2 = clamp(1.0 - math.hypot(u - 0.72, v - 0.78) / 1.0, 0.0, 1.0)
                g2 = g2 * g2 * 0.22
                base = mix3(base, (42.0, 176.0, 156.0), g2)
                px = (base[0], base[1], base[2], 1.0)
            else:
                px = (0.0, 0.0, 0.0, 0.0)

            # Transform into emblem-local coordinates.
            x = ecx + (u - ecx) * inv_scale
            y = ecy + (v - ecy) * inv_scale

            # Decorative floating dots (back layer).
            d = sdf_circle(x, y, -0.66, 0.70, 0.062)
            a = clamp(0.5 - d / aa)
            if a > 0.0:
                px = blend(px, (0.22 * 255, 0.84 * 255, 0.69 * 255), a * 0.85)
            d = sdf_circle(x, y, -0.47, 0.79, 0.036)
            a = clamp(0.5 - d / aa)
            if a > 0.0:
                px = blend(px, (0.31 * 255, 0.55 * 255, 1.0 * 255), a * 0.75)

            # Window shadow.
            d = sdf_round_rect(x, y, -0.15, -0.02, 0.62, 0.46, 0.14)
            a = clamp(0.5 - (d - 0.045) / (aa + 0.09)) * 0.38
            if a > 0.0:
                px = blend(px, (2.0, 4.0, 12.0), a)

            # Window body fill.
            d = sdf_round_rect(x, y, -0.17, -0.06, 0.62, 0.46, 0.14)
            cov = clamp(0.5 - d / aa)
            if cov > 0.0:
                wt = clamp((x + 0.79) / 1.24 * 0.45 + (y + 0.52) / 0.92 * 0.55)
                wcol = mix3((34.0, 54.0, 116.0), (13.0, 22.0, 52.0), wt)
                px = blend(px, wcol, cov)

            # Window gradient border (outer coverage minus inner coverage).
            inner_cov = clamp(0.5 - (d + 0.028) / aa)
            border_cov = max(0.0, cov - inner_cov)
            if border_cov > 0.0:
                bt = clamp((x + 0.79) / 1.24)
                bcol = mix3((90.0, 182.0, 255.0), (55.0, 214.0, 176.0), bt)
                px = blend(px, bcol, border_cov * 0.95)

            # Top bar separator.
            d = sdf_round_rect(x, y, -0.17, -0.315, 0.585, 0.018, 0.018)
            a = clamp(0.5 - d / aa)
            if a > 0.0:
                px = blend(px, (110.0, 160.0, 255.0), a * 0.45)

            # Traffic dots.
            for dx, col in ((-0.665, (255.0, 107.0, 122.0)),
                            (-0.565, (255.0, 200.0, 87.0)),
                            (-0.465, (55.0, 214.0, 176.0))):
                d = sdf_circle(x, y, dx, -0.415, 0.038)
                a = clamp(0.5 - d / aa)
                if a > 0.0:
                    px = blend(px, col, a)

            # Paper-plane: upper wing.
            d = sdf_poly(x, y, [(-0.50, 0.02), (0.30, -0.28), (-0.10, 0.08)])
            a = clamp(0.5 - d / aa)
            if a > 0.0:
                px = blend(px, (214.0, 236.0, 255.0), a)
            # Paper-plane: lower wing.
            d = sdf_poly(x, y, [(0.30, -0.28), (-0.10, 0.08), (-0.10, 0.34)])
            a = clamp(0.5 - d / aa)
            if a > 0.0:
                px = blend(px, (95.0, 174.0, 255.0), a)
            # Thin bright crease along the fold.
            d = sdf_poly(x, y, [(0.30, -0.28), (-0.12, 0.11), (-0.10, 0.05)])
            a = clamp(0.5 - d / aa)
            if a > 0.0:
                px = blend(px, (255.0, 255.0, 255.0), a * 0.75)

            # Cut-out ring behind the floating bubble.
            d = sdf_circle(x, y, 0.57, 0.43, 0.336)
            a = clamp(0.5 - d / aa)
            if a > 0.0:
                px = blend(px, (9.0, 14.0, 34.0), a * 0.96)

            # Bubble shadow.
            d = sdf_circle(x, y, 0.59, 0.47, 0.31)
            a = clamp(0.5 - (d - 0.035) / (aa + 0.075)) * 0.45
            if a > 0.0:
                px = blend(px, (2.0, 4.0, 12.0), a)

            # Bubble fill.
            d = sdf_circle(x, y, 0.57, 0.43, 0.31)
            cov = clamp(0.5 - d / aa)
            if cov > 0.0:
                bt = clamp((x - 0.57 + y - 0.43 + 0.62) / 1.24)
                bcol = mix3((86.0, 236.0, 202.0), (58.0, 112.0, 255.0), bt)
                px = blend(px, bcol, cov)

            # Bubble rim (outer coverage minus inner coverage).
            bubble_inner_cov = clamp(0.5 - (d + 0.03) / aa)
            rim = max(0.0, cov - bubble_inner_cov)
            if rim > 0.0:
                px = blend(px, (255.0, 255.0, 255.0), rim * 0.55)

            # Mini white floating-window glyph inside the bubble.
            d = sdf_round_rect(x, y, 0.57, 0.43, 0.145, 0.108, 0.05)
            a = clamp(0.5 - d / aa)
            if a > 0.0:
                px = blend(px, (255.0, 255.0, 255.0), a * 0.96)
            # Mini top bar inside glyph.
            d = sdf_round_rect(x, y, 0.57, 0.383, 0.115, 0.026, 0.026)
            a = clamp(0.5 - d / aa)
            if a > 0.0:
                px = blend(px, (45.0, 95.0, 204.0), a * 0.95)
            # Mini window dot.
            d = sdf_circle(x, y, 0.475, 0.383, 0.018)
            a = clamp(0.5 - d / aa)
            if a > 0.0:
                px = blend(px, (55.0, 214.0, 176.0), a)

            r, g, b, alpha = px
            row.extend((
                int(clamp(r + 0.5, 0, 255)),
                int(clamp(g + 0.5, 0, 255)),
                int(clamp(b + 0.5, 0, 255)),
                int(clamp(alpha * 255.0 + 0.5, 0, 255)),
            ))
        rows.append(row)
    return rows


def write_png(path, size, rows):
    raw = b"".join(b"\x00" + bytes(row) for row in rows)

    def chunk(tag, data):
        return (
            struct.pack(">I", len(data))
            + tag
            + data
            + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)
        )

    png = (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0))
        + chunk(b"IDAT", zlib.compress(raw, 9))
        + chunk(b"IEND", b"")
    )
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(png)
    print("wrote", path, size)


def main():
    # Store the canonical icon in the repo root assets folder.
    write_png(os.path.join(ROOT, "assets", "app_icon.png"), 1024, render(1024, True, 1.0))

    # Adaptive icon foreground (transparent, scaled into the adaptive safe zone).
    write_png(
        os.path.join(ROOT, "app", "src", "main", "res", "drawable-nodpi", "ic_launcher_foreground.png"),
        432,
        render(432, False, 0.70),
    )

    # Legacy launcher mipmaps.
    for folder, size in (("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)):
        write_png(
            os.path.join(ROOT, "app", "src", "main", "res", f"mipmap-{folder}", "ic_launcher.png"),
            size,
            render(size, True, 1.0),
        )


if __name__ == "__main__":
    main()
