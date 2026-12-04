#!/usr/bin/env python3
"""The ritual blocks: black stone, old blood, and a red that breathes.

    python3 tools/build_demonic_blocks.py

Writes (all original, drawn here pixel by pixel):
  textures/block/ritual_altar.png         top: a blood circle round a grin, animated
  textures/block/ritual_altar_side.png    sides: black stone with blood run down from the top
  textures/block/ritual_altar_bottom.png  bottom: plain black stone
  textures/block/ritual_stone.png         black basalt split by glowing red cracks, animated
and the .mcmeta files for the two animated ones. The animation is a slow pulse:
eight frames, the red rising and falling, like something breathing under it.
"""
import json
import math
import os
import random

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BLOCK_TEX = os.path.join(ROOT, "src/main/resources/assets/thesmile/textures/block")
FRAMES = 8


def black_stone(seed, base=22, spread=10):
    rnd = random.Random(seed)
    img = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            v = base + rnd.randint(-spread // 2, spread)
            # A faint purple-red undertone, so it is not flat grey.
            img.putpixel((x, y), (v + 4, v - 2, v + 1, 255))
    return img


def red(glow):
    """The blood colour at a given glow, 0..1."""
    return (int(110 + 145 * glow), int(4 + 28 * glow * glow), int(8 + 18 * glow * glow), 255)


def dried(rnd):
    return (rnd.randint(70, 96), rnd.randint(4, 10), rnd.randint(6, 12), 255)


def pulse(frame):
    return 0.5 - 0.5 * math.cos(frame / FRAMES * math.tau)


def strip(frames):
    out = Image.new("RGBA", (16, 16 * len(frames)))
    for i, f in enumerate(frames):
        out.paste(f, (0, 16 * i))
    return out


def animated(path, frames, frametime):
    strip(frames).save(path)
    with open(path + ".mcmeta", "w", encoding="utf-8") as handle:
        json.dump({"animation": {"frametime": frametime, "interpolate": True}}, handle, indent=2)


def altar_top(frame):
    img = black_stone(11, base=18, spread=8)
    glow = 0.45 + 0.55 * pulse(frame)
    # The outer ring, a little broken, as if drawn by hand in blood.
    for i in range(64):
        a = i / 64 * math.tau
        x, y = 7.5 + math.cos(a) * 6.3, 7.5 + math.sin(a) * 6.3
        if i % 13 != 7:
            img.putpixel((int(round(x)), int(round(y))), red(glow * 0.85))
    # Four marks where the four stones are, pointing out.
    for x, y in ((7, 0), (8, 0), (7, 15), (8, 15), (0, 7), (0, 8), (15, 7), (15, 8)):
        img.putpixel((x, y), red(glow * 0.7))
    # The grin: a wide curved row of teeth, and two eyes.
    for x, y in ((4, 8), (5, 9), (6, 10), (7, 10), (8, 10), (9, 10), (10, 9), (11, 8)):
        img.putpixel((x, y), red(glow))
    for x in (5, 7, 9):
        img.putpixel((x, 9), (230, 222, 214, 255))  # bone-white teeth between
    for x, y in ((5, 5), (10, 5)):
        img.putpixel((x, y), red(min(1.0, glow * 1.15)))
        img.putpixel((x, y + 1), red(glow * 0.6))
    # A dark pool at the centre-bottom, where the offerings bleed.
    for x, y in ((7, 12), (8, 12), (7, 13)):
        img.putpixel((x, y), (60, 2, 6, 255))
    return img


def altar_side():
    rnd = random.Random(5)
    img = black_stone(23, base=20, spread=9)
    # A carved band near the top.
    for x in range(16):
        img.putpixel((x, 2), (12, 10, 12, 255))
        img.putpixel((x, 13), (12, 10, 12, 255))
    # Blood has run over the edge and down the sides, and dried.
    for x in range(16):
        length = rnd.choice((0, 0, 1, 1, 2, 3, 5, 8))
        for y in range(length):
            img.putpixel((x, y), dried(rnd) if y < length - 1 else (48, 3, 6, 255))
    # A row of small runes in the band.
    for x, y in ((3, 7), (3, 8), (4, 8), (7, 7), (8, 7), (8, 8), (11, 8), (12, 7), (12, 8)):
        img.putpixel((x, y), (120, 10, 16, 255))
    return img


def stone(frame):
    rnd = random.Random(31)
    img = black_stone(41, base=24, spread=12)
    glow = 0.35 + 0.65 * pulse((frame + 3) % FRAMES)
    # Cracks: random walks from the edges inward, glowing.
    cracks = [(0, 4), (15, 11), (6, 0), (10, 15)]
    for sx, sy in cracks:
        x, y = sx, sy
        for step in range(9):
            if 0 <= x < 16 and 0 <= y < 16:
                img.putpixel((x, y), red(glow * (1.0 - step / 14.0)))
            x += 1 if sx == 0 else -1 if sx == 15 else rnd.choice((-1, 0, 1))
            y += 1 if sy == 0 else -1 if sy == 15 else rnd.choice((-1, 0, 1))
    # Dried blood over the top edge.
    rnd2 = random.Random(9)
    for x in range(16):
        for y in range(rnd2.choice((0, 1, 1, 2, 3))):
            img.putpixel((x, y), dried(rnd2))
    return img


def build():
    os.makedirs(BLOCK_TEX, exist_ok=True)
    animated(os.path.join(BLOCK_TEX, "ritual_altar.png"), [altar_top(f) for f in range(FRAMES)], 5)
    animated(os.path.join(BLOCK_TEX, "ritual_stone.png"), [stone(f) for f in range(FRAMES)], 6)
    altar_side().save(os.path.join(BLOCK_TEX, "ritual_altar_side.png"))
    black_stone(77, base=16, spread=6).save(os.path.join(BLOCK_TEX, "ritual_altar_bottom.png"))
    for name in ("ritual_altar", "ritual_stone", "ritual_altar_side", "ritual_altar_bottom"):
        print("texture", f"textures/block/{name}.png")


if __name__ == "__main__":
    build()
