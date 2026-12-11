#!/usr/bin/env python3
"""
신화 시리즈 앱 아이콘 (미다스 · 므네메 · 헬리오스) — 세 앱이 같은 크기·같은 느낌이 되게 같은 순서·같은 숫자로 만든다.

  python3 make_icon.py <받은 그림.png> <res 폴더> [--fit 58.9] [--dx 1.28] [--dy 3.71] [--preview 미리보기.png]

1. 받은 그림에서 바깥 틀(어두운 테두리)과 바깥 흰 바탕을 지운다 — 얼굴 안의 흰 칸은 그대로 (구석에서부터 채우기)
2. 그림의 가장 긴 변을 108dp 판의 --fit dp로 맞추고 가운데에서 --dx dp 오른쪽 · --dy dp 아래 — 시리즈는 얼굴 크기·위치로 맞춘다
   (얼굴 기준점 = 눈 가운데와 코끝의 중간점을 (73, 57)dp에, docs/icon-series.md 2절)
3. 적응형 아이콘: 바탕 흰색(#FFFFFF) / 앞 그림 / 테마 아이콘용 단색(선의 진하기 → 불투명도)
   mipmap-{mdpi..xxxhdpi}/ic_launcher_foreground.png · ic_launcher_monochrome.png
4. 원·둥근네모 가면 미리보기와 dp 눈금 그림
필요: Pillow
"""
import argparse
import os
from collections import deque

from PIL import Image, ImageDraw

DENSITIES = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}


def lum(c):
    return (c[0] * 299 + c[1] * 587 + c[2] * 114) // 1000


def extract(path):
    src = Image.open(path).convert("RGBA")
    flat = Image.new("RGBA", src.size, (255, 255, 255, 255))
    flat.alpha_composite(src)  # 투명 바탕도 흰 바탕으로 보고 지운다
    w, h = flat.size
    px = flat.load()
    out = [[0] * w for _ in range(h)]  # 1 = 지울 바탕

    def fill(seeds, ok):
        q = deque()
        for x, y in seeds:
            if not out[y][x]:
                out[y][x] = 1
                q.append((x, y))
        while q:
            x, y = q.popleft()
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, ny = x + dx, y + dy
                if 0 <= nx < w and 0 <= ny < h and not out[ny][nx] and ok(px[nx, ny]):
                    out[ny][nx] = 1
                    q.append((nx, ny))

    near = ((1, 0), (-1, 0), (0, 1), (0, -1))
    # 1) 구석에서부터 어두운 틀(앱 아이콘 스크린샷의 바깥)
    fill([(0, 0), (w - 1, 0), (0, h - 1), (w - 1, h - 1)], lambda c: lum(c) < 235)
    # 2) 그 틀에 닿은 흰 바탕 (그림 선에 막혀 얼굴 안의 흰 칸까지는 안 들어감)
    seeds = [(x, y) for y in range(h) for x in range(w)
             if not out[y][x] and lum(px[x, y]) >= 235 and any(0 <= x + a < w and 0 <= y + b < h and out[y + b][x + a] for a, b in near)]
    fill(seeds, lambda c: lum(c) > 215)
    xs = [x for y in range(h) for x in range(w) if not out[y][x]]
    ys = [y for y in range(h) for x in range(w) if not out[y][x]]
    x0, x1, y0, y1 = min(xs), max(xs), min(ys), max(ys)
    art = Image.new("RGBA", (x1 - x0 + 1, y1 - y0 + 1), (0, 0, 0, 0))
    ap = art.load()
    around = near + ((1, 1), (-1, -1), (1, -1), (-1, 1))
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            c = px[x, y]
            if not out[y][x]:
                ap[x - x0, y - y0] = (c[0], c[1], c[2], 255)
            elif lum(c) < 250 and any(0 <= x + a < w and 0 <= y + b < h and not out[y + b][x + a] for a, b in around):
                ap[x - x0, y - y0] = (c[0], c[1], c[2], max(0, min(255, int((255 - lum(c)) / 40 * 255))))  # 가장자리 부드럽게
    return art


def monochrome(art):
    m = Image.new("RGBA", art.size, (0, 0, 0, 0))
    mp, ap = m.load(), art.load()
    for y in range(art.size[1]):
        for x in range(art.size[0]):
            c = ap[x, y]
            if c[3]:
                mp[x, y] = (255, 255, 255, int(c[3] * min(1.0, (255 - lum(c)) / 255 * 1.6)))
    return m


def place(img, size, fit_dp, dy_dp, dx_dp=0.0):
    k = size / 108.0
    sc = fit_dp * k / max(img.size)
    a = img.resize((max(1, round(img.size[0] * sc)), max(1, round(img.size[1] * sc))), Image.LANCZOS)
    c = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    c.paste(a, ((size - a.size[0]) // 2 + round(dx_dp * k), (size - a.size[1]) // 2 + round(dy_dp * k)), a)
    return c


def preview(fg, path):
    s = fg.size[0]
    v = 72 * s // 108
    o = (s - v) // 2
    sheet = Image.new("RGBA", (v * 3 + 80, v + 40), (40, 40, 40, 255))
    for i, shape in enumerate(("circle", "squircle")):
        layer = Image.new("RGBA", (s, s), (255, 255, 255, 255))
        layer.alpha_composite(fg)
        m = Image.new("L", (s, s), 0)
        d = ImageDraw.Draw(m)
        if shape == "circle":
            d.ellipse([o, o, o + v, o + v], fill=255)
        else:
            d.rounded_rectangle([o, o, o + v, o + v], radius=int(v * 0.32), fill=255)
        cut = Image.new("RGBA", (s, s), (0, 0, 0, 0))
        cut.paste(layer, (0, 0), m)
        sheet.paste(cut.crop((o, o, o + v, o + v)), (20 + i * (v + 20), 20), cut.crop((o, o, o + v, o + v)))
    # dp 눈금 (108dp 판 전체를 72dp 칸 크기로 줄여서)
    grid = Image.new("RGBA", (s, s), (255, 255, 255, 255))
    grid.alpha_composite(fg)
    d = ImageDraw.Draw(grid)
    for dp in range(0, 109, 6):
        y = dp * s // 108
        d.line([(0, y), (s, y)], fill=(255, 0, 0, 255) if dp % 18 == 0 else (255, 180, 180, 255))
        d.text((2, y + 1), str(dp), fill=(255, 0, 0, 255))
    g = grid.resize((v, v))
    sheet.paste(g, (20 + 2 * (v + 20), 20))
    sheet.save(path)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("src")
    ap.add_argument("res", help="app/src/main/res")
    ap.add_argument("--fit", type=float, default=58.9, help="그림의 가장 긴 변 (dp, 108dp 판 기준) — Midas 58.9 (0.48)")
    ap.add_argument("--dx", type=float, default=1.28, help="오른쪽으로 옮길 dp — Midas 1.28 (얼굴 기준점을 (73, 57)dp에)")
    ap.add_argument("--dy", type=float, default=3.71, help="아래로 옮길 dp — Midas 3.71")
    ap.add_argument("--preview")
    a = ap.parse_args()
    art = extract(a.src)
    mono = monochrome(art)
    for dens, size in DENSITIES.items():
        d = os.path.join(a.res, f"mipmap-{dens}")
        os.makedirs(d, exist_ok=True)
        place(art, size, a.fit, a.dy, a.dx).save(os.path.join(d, "ic_launcher_foreground.png"), optimize=True)
        place(mono, size, a.fit, a.dy, a.dx).save(os.path.join(d, "ic_launcher_monochrome.png"), optimize=True)
    fg = place(art, 432, a.fit, a.dy, a.dx)
    bb = fg.split()[3].getbbox()
    print("그림", art.size, "→ 108dp 판에서 x %.1f–%.1f dp, y %.1f–%.1f dp" % tuple(v / 4 for v in (bb[0], bb[2], bb[1], bb[3])))
    if a.preview:
        preview(fg, a.preview)


if __name__ == "__main__":
    main()
