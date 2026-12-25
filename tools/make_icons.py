#!/usr/bin/env python3
"""Generate legacy launcher PNGs + preview icon for LIGHT-Flow (adaptive icon covers API 26+)."""
from PIL import Image, ImageDraw
import math
import os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "app", "src", "main", "res")
SIZES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
SCALE = 4  # supersample


def lerp(a, b, t):
    return tuple(int(round(a[i] + (b[i] - a[i]) * t)) for i in range(3))


def mix3(c0, c1, c2, t):
    return lerp(c0, c1, t * 2) if t < 0.5 else lerp(c1, c2, (t - 0.5) * 2)


def draw_gradient(size, bg_stops, round_mask=False):
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    px = img.load()
    c0, c1, c2 = bg_stops
    for y in range(size):
        for x in range(size):
            t = (x + y) / (2.0 * (size - 1))
            r, g, b = mix3(c0, c1, c2, t)
            px[x, y] = (r, g, b, 255)
    if round_mask:
        mask = Image.new("L", (size, size), 0)
        ImageDraw.Draw(mask).ellipse((0, 0, size - 1, size - 1), fill=255)
        img.putalpha(mask)
    return img


def draw_icon(size, round_mask=False):
    S = size * SCALE
    img = draw_gradient(S, ((0x12, 0x36, 0x5C), (0x08, 0x17, 0x2C), (0x03, 0x08, 0x0F)), round_mask)

    # Coordinates are based on a 108-unit canvas (foreground vector viewport).
    def u(v):
        return v / 108.0 * S

    d = ImageDraw.Draw(img)
    # gauge arc: circle center (54,54), r=30, from 37deg to 323deg (the long arc over the top in y-down coords)
    cx, cy, r = u(54), u(54), u(30)
    width = max(1, int(round(u(6))))
    # PIL angles: 0 = 3 o'clock, clockwise positive. We need from 323deg around through top (270) to 37deg.
    d.arc((cx - r, cy - r, cx + r, cy + r), start=323, end=360 + 37, fill=(0x22, 0xD3, 0xEE, 255), width=width)
    # round caps
    for ang in (37, -37):
        rad = math.radians(ang)
        px_, py_ = cx + (r - width / 2) * math.cos(rad), cy + (r - width / 2) * math.sin(rad)
        rr = width / 2
        d.ellipse((px_ - rr, py_ - rr, px_ + rr, py_ + rr), fill=(0x22, 0xD3, 0xEE, 255))

    # inner accent arc
    r2 = u(24)
    width2 = max(1, int(round(u(4))))
    d.arc((u(54) - r2, u(54) - r2, u(54) + r2, u(54) + r2), start=140, end=225, fill=(0x3B, 0x82, 0xF6, 190), width=width2)

    # bolt polygon with vertical gradient
    pts = [(57, 30), (38, 58), (51, 58), (48, 82), (70, 50), (56, 50)]
    bolt_mask = Image.new("L", (S, S), 0)
    ImageDraw.Draw(bolt_mask).polygon([(u(x), u(y)) for x, y in pts], fill=255)
    grad = Image.new("RGBA", (S, S))
    gpx = grad.load()
    c0, c1, c2 = (255, 255, 255), (165, 243, 252), (34, 211, 238)
    for y in range(S):
        t = y / (S - 1)
        r_, g_, b_ = mix3(c0, c1, c2, t)
        for x in range(S):
            gpx[x, y] = (r_, g_, b_, 255)
    img.paste(grad, (0, 0), bolt_mask)

    return img.resize((size, size), Image.LANCZOS)


def main():
    for dpi, size in SIZES.items():
        folder = os.path.join(RES, "mipmap-" + dpi)
        os.makedirs(folder, exist_ok=True)
        draw_icon(size, False).save(os.path.join(folder, "ic_launcher.png"))
        draw_icon(size, True).save(os.path.join(folder, "ic_launcher_round.png"))
    # preview icon + adaptive foreground preview
    draw_icon(512, False).save(os.path.join(ROOT, "icon.png"))
    print("icons generated")


if __name__ == "__main__":
    main()
