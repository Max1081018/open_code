#!/usr/bin/env python3
"""Draws the pictures in the ritual book.

A written book can only hold text, so every picture is a glyph in a small
custom font (assets/thesmile/font/book.json). Each image is drawn at twice its
size in the GUI, so at the usual GUI scale of 2 every pixel lands on a screen
pixel. Everything here is drawn from scratch or from the mod's own block
textures; no vanilla art is copied.

    python3 tools/build_book_pictures.py
"""
from pathlib import Path
import json
import random

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "src/main/resources/assets/thesmile"
OUT = ASSETS / "textures/font/book"
BLOCKS = ASSETS / "textures/block"

INK = (58, 38, 26, 255)
FAINT = (58, 38, 26, 90)
RED = (150, 20, 16, 255)

S = 2  # image pixels per GUI pixel


def tex(name):
    """A block texture; animated ones are strips of frames, so take a bright one."""
    img = Image.open(BLOCKS / f"{name}.png").convert("RGBA")
    if img.height > 16:
        frame = min(4, img.height // 16 - 1)
        img = img.crop((0, 16 * frame, 16, 16 * frame + 16))
    return img


# ------------------------------------------------------------------ icons

def lump(base, dark, light, seed, specks=None):
    """A rough ore lump, 16x16, the shape every raw item shares."""
    rnd = random.Random(seed)
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = img.load()
    cx, cy = 7.5, 8.5
    for y in range(16):
        for x in range(16):
            dx, dy = (x - cx) / 6.2, (y - cy) / 5.4
            r = dx * dx + dy * dy
            r += 0.18 * ((x * 7 + y * 13) % 5) / 5.0
            if r < 1.0:
                shade = base
                if x + y < 13 and r < 0.75:
                    shade = light
                if x + y > 19 or r > 0.82:
                    shade = dark
                px[x, y] = shade
    for x in range(16):
        for y in range(16):
            if px[x, y][3] and not all(
                0 <= x + a < 16 and 0 <= y + b < 16 and px[x + a, y + b][3]
                for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1))
            ):
                px[x, y] = (dark[0] // 2, dark[1] // 2, dark[2] // 2, 255)
    if specks:
        for _ in range(14):
            x, y = rnd.randrange(3, 13), rnd.randrange(4, 14)
            if px[x, y][3] and px[x, y] != specks:
                px[x, y] = specks
                if x + 1 < 16 and px[x + 1, y][3]:
                    px[x + 1, y] = specks
    return img


def cobblestone():
    img = Image.new("RGBA", (16, 16), (74, 74, 74, 255))
    d = ImageDraw.Draw(img)
    stones = [(0, 0, 6, 4), (7, 0, 15, 3), (0, 5, 4, 10), (5, 4, 11, 9), (12, 4, 15, 9),
              (0, 11, 7, 15), (8, 10, 15, 15)]
    for i, (a, b, c, e) in enumerate(stones):
        g = (128, 132, 120, 140, 116, 126, 136)[i]
        d.rectangle((a, b, c, e), fill=(g, g, g, 255))
        d.line((a, b, c, b), fill=(g + 30, g + 30, g + 30, 255))
        d.line((a, b, a, e), fill=(g + 20, g + 20, g + 20, 255))
    return img


def icons():
    return {
        "coal": lump((44, 44, 48, 255), (22, 22, 24, 255), (78, 78, 84, 255), 1),
        "raw_iron": lump((196, 170, 140, 255), (140, 112, 86, 255), (226, 206, 180, 255), 2,
                         specks=(120, 86, 60, 255)),
        "raw_copper": lump((202, 104, 56, 255), (140, 62, 30, 255), (236, 150, 98, 255), 3,
                           specks=(80, 160, 120, 255)),
        "cobblestone": cobblestone(),
        "altar": tex("ritual_altar"),
        "stone": tex("ritual_stone"),
        "altar_side": tex("ritual_altar_side"),
    }


def big(img, factor):
    return img.resize((img.width * factor, img.height * factor), Image.NEAREST)


# ------------------------------------------------------------------ pictures

def tiny_digit(draw, x, y, ch, color, scale):
    font = {
        "2": ["111", "001", "111", "100", "111"],
        "1": ["010", "110", "010", "010", "111"],
    }
    for j, row in enumerate(font[ch]):
        for i, c in enumerate(row):
            if c == "1":
                draw.rectangle((x + i * scale, y + j * scale, x + i * scale + scale - 1,
                                y + j * scale + scale - 1), fill=color)


def circle_from_above(ic):
    """The 5x5 floor plan: altar in the middle, a stone two blocks out on each side."""
    cell = 18 * S
    pad = 2 * S
    size = cell * 5 + pad * 2
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    for gx in range(5):
        for gz in range(5):
            x0, y0 = pad + gx * cell, pad + gz * cell
            d.rectangle((x0 + S, y0 + S, x0 + cell - S - 1, y0 + cell - S - 1), outline=FAINT, width=S)
    def put(icon, gx, gz):
        x0, y0 = pad + gx * cell + S, pad + gz * cell + S
        img.alpha_composite(big(icon, S), (x0, y0))
        d.rectangle((x0 - S, y0 - S, x0 + 16 * S + S - 1, y0 + 16 * S + S - 1), outline=INK, width=S)
    put(ic["altar"], 2, 2)
    for gx, gz in ((2, 0), (0, 2), (4, 2), (2, 4)):
        put(ic["stone"], gx, gz)
    # The empty block between the altar and each stone: a red cross, "leave this empty".
    for gx, gz in ((2, 1), (1, 2), (3, 2), (2, 3)):
        cx, cy = pad + gx * cell + cell // 2, pad + gz * cell + cell // 2
        r = 3 * S
        d.line((cx - r, cy - r, cx + r, cy + r), fill=RED, width=S)
        d.line((cx - r, cy + r, cx + r, cy - r), fill=RED, width=S)
    return img


def iso_view(ic):
    """The same circle, as you would see it standing nearby."""
    a, b, h = 10 * S, 5 * S, 11 * S       # half width, half depth, block height
    W, H = 104 * S, 72 * S
    img = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    px = img.load()
    ox, oy = W // 2, 16 * S

    def proj(x, z, y):
        return ox + (x - z) * a, oy + (x + z) * b - y * h

    def plot(x, y, c):
        x, y = int(x), int(y)
        if 0 <= x < W and 0 <= y < H:
            px[x, y] = c

    def face(t, origin, du, dv, shade):
        """Map a 16x16 texture onto the parallelogram origin + u*du + v*dv."""
        steps = 16 * 4
        for i in range(steps):
            for j in range(steps):
                u, v = (i + 0.5) / steps, (j + 0.5) / steps
                r, g, bl, al = t.getpixel((int(u * 16), int(v * 16)))
                if al < 10:
                    r, g, bl = 18, 18, 22  # see-through texels read as the dark inside
                c = (int(r * shade), int(g * shade), int(bl * shade), 255)
                plot(origin[0] + u * du[0] + v * dv[0], origin[1] + u * du[1] + v * dv[1], c)

    def cube(x, z, y, t, top=None):
        p0 = proj(x, z, y + 1)
        face(top or t, p0, (a, b), (-a, b), 1.0)                     # top
        pl = proj(x, z + 1, y + 1)
        face(t, pl, (a, b), (0, h), 0.72)                           # front left
        pr = proj(x + 1, z + 1, y + 1)
        face(t, pr, (a, -b), (0, h), 0.55)                          # front right

    sides = {(2, 2): (ic["altar_side"], ic["altar"])}

    grass = Image.new("RGBA", (16, 16))
    rnd = random.Random(7)
    for x in range(16):
        for y in range(16):
            g = rnd.choice((112, 118, 124, 106, 130))
            grass.putpixel((x, y), (g - 40, g, g - 56, 255))
    dirt = Image.new("RGBA", (16, 16))
    for x in range(16):
        for y in range(16):
            g = rnd.choice((96, 104, 88, 110))
            dirt.putpixel((x, y), (g, int(g * 0.7), int(g * 0.45), 255))
        for y in range(3):
            dirt.putpixel((x, y), grass.getpixel((x, y)))

    placed = {(2, 2): ic["altar"], (2, 0): ic["stone"], (0, 2): ic["stone"],
              (4, 2): ic["stone"], (2, 4): ic["stone"]}
    order = sorted(((x, z) for x in range(5) for z in range(5)), key=lambda p: p[0] + p[1])
    for x, z in order:
        cube(x, z, -1, dirt, top=grass)
    # The empty blocks between, crossed out on the grass, as on the plan.
    marks = ImageDraw.Draw(img)
    for gx, gz in ((2, 1), (1, 2), (3, 2), (2, 3)):
        c = proj(gx + 0.5, gz + 0.5, 0)
        p1, p2 = proj(gx + 0.25, gz + 0.25, 0), proj(gx + 0.75, gz + 0.75, 0)
        q1, q2 = proj(gx + 0.75, gz + 0.25, 0), proj(gx + 0.25, gz + 0.75, 0)
        marks.line((p1, p2), fill=RED, width=S)
        marks.line((q1, q2), fill=RED, width=S)
    for x, z in order:
        if (x, z) in sides:
            cube(x, z, 0, sides[(x, z)][0], top=sides[(x, z)][1])
        elif (x, z) in placed:
            cube(x, z, 0, placed[(x, z)])
    # A little figure standing at the front, for scale.
    d = ImageDraw.Draw(img)
    fx, fy = proj(5.6, 5.6, 0)
    d.rectangle((fx - 2 * S, fy - 16 * S, fx + 2 * S, fy - 12 * S), fill=INK)          # head
    d.line((fx, fy - 12 * S, fx, fy - 5 * S), fill=INK, width=S)                         # body
    d.line((fx - 3 * S, fy - 10 * S, fx + 3 * S, fy - 10 * S), fill=INK, width=S)       # arms
    d.line((fx, fy - 5 * S, fx - 2 * S, fy), fill=INK, width=S)
    d.line((fx, fy - 5 * S, fx + 2 * S, fy), fill=INK, width=S)
    bbox = img.getbbox()
    img = img.crop((0, 0, W, bbox[3] + S))
    if img.height % 2:
        img = img.crop((0, 0, W, img.height + 1))
    return img


def slot(d, x, y):
    s = 18 * S
    d.rectangle((x, y, x + s - 1, y + s - 1), fill=(139, 139, 139, 255))
    d.line((x, y, x + s - 1, y), fill=(55, 55, 55, 255), width=S)
    d.line((x, y, x, y + s - 1), fill=(55, 55, 55, 255), width=S)
    d.line((x, y + s - S, x + s - 1, y + s - S), fill=(255, 255, 255, 255), width=S)
    d.line((x + s - S, y, x + s - S, y + s - 1), fill=(255, 255, 255, 255), width=S)


def arrow(d, x, y):
    d.rectangle((x, y + 7 * S, x + 10 * S, y + 10 * S), fill=INK)
    d.polygon([(x + 10 * S, y + 3 * S), (x + 16 * S, y + 8 * S + S // 2), (x + 10 * S, y + 14 * S)], fill=INK)


def recipe(ic, grid, result, count):
    rows, cols = len(grid), len(grid[0])
    s = 18 * S
    W = cols * s + 6 * S + 16 * S + 6 * S + s + 8 * S
    H = rows * s
    img = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    for r in range(rows):
        for c in range(cols):
            slot(d, c * s, r * s)
            if grid[r][c]:
                img.alpha_composite(big(ic[grid[r][c]], S), (c * s + S, r * s + S))
    ax = cols * s + 6 * S
    arrow(d, ax, (H - s) // 2)
    rx = ax + 16 * S + 6 * S
    slot(d, rx, (H - s) // 2)
    img.alpha_composite(big(ic[result], S), (rx + S, (H - s) // 2 + S))
    if count > 1:
        dx, dy = rx + s - 6 * S, (H - s) // 2 + s - 8 * S
        tiny_digit(d, dx + S, dy + S, str(count), (62, 62, 62, 255), S)
        tiny_digit(d, dx, dy, str(count), (255, 255, 255, 255), S)
    return img


GLYPHS = [
    # (file, char, height in GUI pixels, ascent)
    ("circle_above", "", None, 7),
    ("circle_view", "", None, 7),
    ("craft_stone", "", None, 7),
    ("craft_altar", "", None, 7),
    ("icon_coal", "", 8, 7),
    ("icon_raw_iron", "", 8, 7),
    ("icon_raw_copper", "", 8, 7),
    ("icon_cobblestone", "", 8, 7),
    ("icon_altar", "", 8, 7),
    ("icon_stone", "", 8, 7),
]


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    ic = icons()
    pictures = {
        "circle_above": circle_from_above(ic),
        "circle_view": iso_view(ic),
        "craft_stone": recipe(ic, [["cobblestone", "coal"]], "stone", 2),
        "craft_altar": recipe(ic, [["cobblestone"] * 3, ["cobblestone", "raw_iron", "cobblestone"],
                                   ["cobblestone"] * 3], "altar", 1),
        "icon_coal": ic["coal"], "icon_raw_iron": ic["raw_iron"], "icon_raw_copper": ic["raw_copper"],
        "icon_cobblestone": ic["cobblestone"], "icon_altar": ic["altar"], "icon_stone": ic["stone"],
    }
    providers = []
    for name, char, height, ascent in GLYPHS:
        img = pictures[name]
        img.save(OUT / f"{name}.png")
        gui_h = height if height else img.height // S
        assert img.width / S <= 112, f"{name} is too wide for a book page"
        providers.append({"type": "bitmap", "file": f"thesmile:font/book/{name}.png",
                          "height": gui_h, "ascent": ascent, "chars": [char]})
        print(f"{name}: {img.width}x{img.height} -> {gui_h} gui px high")
    # Ordinary letters in this font fall back to the default font.
    providers.append({"type": "reference", "id": "minecraft:default"})
    font = ASSETS / "font/book.json"
    font.parent.mkdir(parents=True, exist_ok=True)
    font.write_text(json.dumps({"providers": providers}, indent=2) + "\n")


if __name__ == "__main__":
    main()
