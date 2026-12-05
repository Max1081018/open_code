#!/usr/bin/env python3
"""
Draws THE SMILE's mod icon (the picture Mod Menu and launchers show).

Black Smile's face, close enough to fill the frame: the same 32x32 face the
skin uses (so it is the reference picture's grin, fangs and eyes), with the two
ears and a ragged outline, glowing red eyes, on a dark crimson glow that fades
to black. Drawn in plain pixels and then blown up, so it stays crisp at 32x32 in
a mod list and at 256x256 on a mod page.

Run from the repository root:  python3 tools/build_icon.py
"""
import os
import random
import sys

from PIL import Image, ImageChops, ImageFilter

sys.path.insert(0, os.path.dirname(__file__))
from build_character_skins import black_face_cells  # noqa: E402

OUT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources",
                   "assets", "thesmile", "icon.png")
GRID = 44          # the icon is drawn on a 44x44 pixel grid ...
SCALE = 8          # ... and every grid pixel becomes 8x8: 352x352
HEAD_X, HEAD_Y = 6, 8   # where the 32x32 face sits on the grid


def main():
    rng = random.Random(2024)
    size = GRID * SCALE

    # A crimson glow behind the head, fading to black, in visible steps (it is
    # pixel art: the bands stay square, not smooth).
    img = Image.new("RGBA", (GRID, GRID), (0, 0, 0, 255))
    px = img.load()
    cx, cy = GRID / 2, GRID / 2 + 3
    for y in range(GRID):
        for x in range(GRID):
            d = ((x + 0.5 - cx) ** 2 + (y + 0.5 - cy) ** 2) ** 0.5 / (GRID * 0.62)
            t = max(0.0, 1.0 - d)
            t = round(t * 6) / 6  # banded
            r = int(8 + 120 * t * t)
            px[x, y] = (r, int(r * 0.06), int(r * 0.08), 255)

    def dark(v):
        v += rng.randint(-2, 2)
        return (v, v, v + 2, 255)

    # The head block and its ears (two points at the top corners, as in the picture).
    for y in range(32):
        for x in range(32):
            px[HEAD_X + x, HEAD_Y + y] = dark(13)
    for ex in (HEAD_X + 1, HEAD_X + 26):
        for y in range(HEAD_Y - 5, HEAD_Y):
            for x in range(ex, ex + 5):
                px[x, y] = dark(12)
    # Ragged fur: the outline is never a clean box.
    for y in range(HEAD_Y - 1, HEAD_Y + 33):
        for x in (HEAD_X - 1, HEAD_X + 32):
            if 0 <= x < GRID and 0 <= y < GRID and rng.random() < 0.5:
                px[x, y] = dark(9)
    for x in range(HEAD_X, HEAD_X + 32):
        if rng.random() < 0.45 and not (HEAD_X + 1 <= x < HEAD_X + 6 or HEAD_X + 26 <= x < HEAD_X + 31):
            px[x, HEAD_Y - 1] = dark(9)

    # The face, straight from the skin (1 grid pixel per face pixel).
    face = black_face_cells("red")
    for (fx, fy), c in face.items():
        px[HEAD_X + fx, HEAD_Y + fy] = c

    big = img.resize((size, size), Image.NEAREST)

    # Bloom: the eyes and the grin bleed light, the way they glow in the dark.
    glow = Image.new("RGBA", (GRID, GRID), (0, 0, 0, 255))
    gp = glow.load()
    for (fx, fy), (r, g, b, a) in face.items():
        if r > 150 and g < 90:            # eyes
            gp[HEAD_X + fx, HEAD_Y + fy] = (255, 30, 20, 255)
        elif r > 200 and g > 200:          # grin
            gp[HEAD_X + fx, HEAD_Y + fy] = (90, 90, 96, 255)
    glow = glow.resize((size, size), Image.NEAREST).filter(ImageFilter.GaussianBlur(SCALE * 2.2))
    big = ImageChops.add(big.convert("RGB"), glow.convert("RGB")).convert("RGBA")
    # Put the crisp face back on top of its own glow.
    sharp = img.resize((size, size), Image.NEAREST)
    mask = Image.new("L", (GRID, GRID), 0)
    mp = mask.load()
    for (fx, fy), (r, g, b, a) in face.items():
        if max(r, g, b) > 150:
            mp[HEAD_X + fx, HEAD_Y + fy] = 255
    big.paste(sharp, (0, 0), mask.resize((size, size), Image.NEAREST))

    big.save(OUT, optimize=True)
    print("icon written to", os.path.normpath(OUT), big.size)


if __name__ == "__main__":
    main()
