#!/usr/bin/env python3
"""
Paints every character texture for THE SMILE from the two reference images.

All skins use the vanilla 64x64 player layout, painted at 2x (128x128) so the
face can carry the reference details (fang notches, the red halo around Black
Smile's eyes) while the model's UVs stay exactly the vanilla player UVs.
Minecraft normalises UVs by the declared 64x64 size, so a 128x128 image simply
renders at twice the detail.

Run from the repository root:  python3 tools/build_character_skins.py
"""
import os
import random
from PIL import Image

ROOT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources",
                    "assets", "thesmile", "textures")
ENTITY = os.path.join(ROOT, "entity")
PARTICLE = os.path.join(ROOT, "particle")
S = 2  # pixels per skin pixel

# (u, v, w, h, d) of every cuboid in the vanilla player layout, in 64-space.
BASE = {
    "head": (0, 0, 8, 8, 8),
    "body": (16, 16, 8, 12, 4),
    "right_arm": (40, 16, 4, 12, 4),
    "left_arm": (32, 48, 4, 12, 4),
    "right_leg": (0, 16, 4, 12, 4),
    "left_leg": (16, 48, 4, 12, 4),
}
OUTER = {
    "head": (32, 0, 8, 8, 8),
    "body": (16, 32, 8, 12, 4),
    "right_arm": (40, 32, 4, 12, 4),
    "left_arm": (48, 48, 4, 12, 4),
    "right_leg": (0, 32, 4, 12, 4),
    "left_leg": (0, 48, 4, 12, 4),
}


def faces(u, v, w, h, d):
    """Yield (name, x0, y0, width, height) of the six faces, in 64-space."""
    yield "top", u + d, v, w, d
    yield "bottom", u + d + w, v, w, d
    yield "right", u, v + d, d, h
    yield "front", u + d, v + d, w, h
    yield "left", u + d + w, v + d, d, h
    yield "back", u + d + w + d, v + d, w, h


def paint_box(img, box, colour_fn):
    """colour_fn(face, fx, fy, fw, fh) -> RGBA or None, in hi-res face pixels."""
    px = img.load()
    for face, x0, y0, w, h in faces(*box):
        fw, fh = w * S, h * S
        for fy in range(fh):
            for fx in range(fw):
                c = colour_fn(face, fx, fy, fw, fh)
                if c is not None:
                    px[x0 * S + fx, y0 * S + fy] = c


def clamp(v):
    return max(0, min(255, int(v)))


def rgba(r, g, b, a=255):
    return clamp(r), clamp(g), clamp(b), clamp(a)


def cell(face_px, col, row, colour):
    """Paint one 8-grid cell of a head face (2x2 hi-res pixels)."""
    for dy in range(S):
        for dx in range(S):
            face_px[(col * S + dx, row * S + dy)] = colour


# --------------------------------------------------------------------------
# Black Smile
# --------------------------------------------------------------------------

def black_body(rng):
    def fn(face, fx, fy, fw, fh):
        base = {"top": 20, "bottom": 6, "front": 12, "back": 11,
                "right": 10, "left": 10}[face]
        n = rng.randint(-3, 3)
        # Faint vertical folds: the body is cloth-like, not flat paint.
        fold = -3 if (fx // 3) % 4 == 0 and face in ("front", "back") else 0
        v = base + n + fold
        return rgba(v, v, v + 2)
    return fn


def black_face_cells(variant):
    """Returns {(x, y) hi-res: colour} for the front of the head."""
    out = {}
    eye_core = (226, 22, 18, 255)
    eye_hot = (255, 96, 74, 255)
    halo1 = (112, 6, 6, 255)
    halo2 = (54, 2, 3, 255)
    grin = (238, 238, 232, 255)
    grin_low = (196, 196, 190, 255)
    gap = (14, 12, 14, 255)

    # Eyes: one 8-grid cell each, at columns 2 and 5, row 3, with a halo
    # that bleeds sideways the way the reference glow does.
    if variant in ("red", "white"):
        for col in (2, 5):
            for hx in (-2, -1, 2, 3):
                for hy in (0, 1):
                    out[(col * S + hx, 3 * S + hy)] = halo2 if hx in (-2, 3) else halo1
            for hy in (-1, 2):
                for hx in (0, 1):
                    out[(col * S + hx, 3 * S + hy)] = halo2
            core = eye_core if variant == "red" else (236, 230, 226, 255)
            hot = eye_hot if variant == "red" else (255, 255, 255, 255)
            for dx in range(S):
                for dy in range(S):
                    out[(col * S + dx, 3 * S + dy)] = core
            out[(col * S, 3 * S)] = hot
    elif variant == "blink":
        for col in (2, 5):
            for hx in (-1, 0, 1, 2):
                out[(col * S + hx, 3 * S + 1)] = halo1 if hx in (-1, 2) else eye_core

    # The grin: corners turned up at row 4, a full row at 5, a narrower row
    # at 6, with two dark notches between the teeth.
    if variant != "blank":
        for col in (1, 6):
            for dx in range(S):
                for dy in range(S):
                    out[(col * S + dx, 4 * S + dy)] = grin
        for col in range(1, 7):
            for dx in range(S):
                for dy in range(S):
                    out[(col * S + dx, 5 * S + dy)] = grin
        for col in range(2, 6):
            for dx in range(S):
                for dy in range(S):
                    out[(col * S + dx, 6 * S + dy)] = grin_low if dy == 1 else grin
        # Fang notches hanging into the teeth from the top lip.
        out[(6, 5 * S)] = gap
        out[(9, 5 * S)] = gap
        # A seam between upper and lower teeth that stops short of the corners.
        for x in range(5, 11):
            if x not in (6, 9):
                out[(x, 6 * S)] = (150, 150, 146, 255)
    return out


def paint_black(variant, emissive=False):
    rng = random.Random(1103)
    img = Image.new("RGBA", (64 * S, 64 * S), (0, 0, 0, 0))
    face = black_face_cells(variant)

    if emissive:
        # Only the glowing parts, on transparent black: drawn additively.
        px = img.load()
        hx0, hy0 = 8 * S, 8 * S  # head front origin
        for (x, y), c in face.items():
            r, g, b, _ = c
            # The seam and notches do not glow.
            if max(r, g, b) < 60 or (r == g == b and r < 160):
                continue
            px[hx0 + x, hy0 + y] = (r, g, b, 255)
        return img

    body = black_body(rng)
    for part, box in BASE.items():
        def fn(f, fx, fy, fw, fh, part=part):
            c = body(f, fx, fy, fw, fh)
            if part == "head" and f == "front" and (fx, fy) in face:
                return face[(fx, fy)]
            return c
        paint_box(img, box, fn)

    # Ears: two little points on top of the head, as in the reference. They
    # live in the unused 8x8 square at the top-left of the layout.
    for ox in (0, 4):
        for y in range(3 * S):
            for x in range(4 * S):
                v = 14 + rng.randint(-3, 3)
                img.putpixel((ox * S + x, y), rgba(v, v, v + 2))

    # The ragged outer layer: the silhouette is shaggy, never a clean box.
    for part, box in OUTER.items():
        def fn(f, fx, fy, fw, fh, part=part):
            edge = min(fx, fw - 1 - fx)
            bottom = fh - 1 - fy
            if part == "head":
                if f == "front":
                    # Keep the face clear; fur only at the very top edge.
                    if fy < 2 and rng.random() < 0.55:
                        return rgba(9, 9, 11)
                    return None
                if f == "top":
                    return rgba(13, 13, 15) if rng.random() < 0.25 else None
                if fy < 3 or edge < 2:
                    return rgba(10, 10, 12) if rng.random() < 0.5 else None
                return None
            if f in ("top", "bottom"):
                return None
            chance = 0.0
            if edge < 2:
                chance = 0.45
            if bottom < 3:
                chance = max(chance, 0.5)
            # Long tatters hanging from sleeves and the hem of the body.
            if part in ("body", "right_arm", "left_arm") and bottom < 6 and fx % 3 == 1:
                chance = max(chance, 0.7)
            if chance and rng.random() < chance:
                v = 7 + rng.randint(0, 5)
                return rgba(v, v, v + 1)
            return None
        paint_box(img, box, fn)
    return img


# --------------------------------------------------------------------------
# White Smile
# --------------------------------------------------------------------------

def white_face_cells(phase):
    out = {}
    ink = (14, 14, 16, 255)
    if phase == "hostile":
        ink = (10, 8, 9, 255)
    eye_rows = {"spectral": (2, 2), "complete": (2, 2), "turning": (2, 3), "hostile": (2, 2)}
    left_row, right_row = eye_rows[phase]
    for col, row in ((2, left_row), (5, right_row)):
        cell(out, col, row, ink)
        if phase == "hostile":
            cell(out, col, row + 1, ink)  # the eyes have stretched downwards
    if phase == "hostile":
        # The smile is wider than a face should allow.
        for col in (0, 7):
            cell(out, col, 4, ink)
        for col in (1, 6):
            cell(out, col, 5, ink)
        for col in range(1, 7):
            cell(out, col, 6, ink)
        # a single red pinpoint in each eye
        out[(2 * S + 1, left_row * S + 1)] = (150, 12, 12, 255)
        out[(5 * S, right_row * S + 1)] = (150, 12, 12, 255)
    else:
        for col in (1, 6):
            cell(out, col, 5, ink)
        for col in range(2, 6):
            cell(out, col, 6, ink)
        if phase == "turning":
            # One corner of the mouth has started to pull upward.
            cell(out, 6, 4, ink)
    return out


def white_tone(face):
    return {"top": 246, "bottom": 186, "front": 234, "back": 222,
            "right": 212, "left": 212}[face]


def paint_white(phase):
    rng = random.Random(907 + len(phase))
    img = Image.new("RGBA", (64 * S, 64 * S), (0, 0, 0, 0))
    face = white_face_cells(phase)
    cracks = set()
    if phase in ("turning", "hostile"):
        crng = random.Random(42)
        for _ in range(9 if phase == "hostile" else 4):
            x, y = crng.randint(0, 15), crng.randint(0, 23)
            for _ in range(crng.randint(4, 9)):
                cracks.add((x, y))
                x += crng.choice((-1, 0, 1))
                y += 1

    for part, box in BASE.items():
        def fn(f, fx, fy, fw, fh, part=part):
            if part == "head" and f == "front" and (fx, fy) in face:
                return face[(fx, fy)]
            t = white_tone(f) + rng.randint(-2, 2)
            # A very soft grey towards the lower edge of every side, as in the
            # reference, so the shape reads even in flat light.
            if f in ("front", "back", "left", "right"):
                t -= int(6 * fy / max(1, fh))
            r, g, b = t, t + 1, t
            a = 255
            if phase == "spectral":
                r, g, b = t - 6, t, t + 8  # a little colder than skin
                if part != "head":
                    # Fades towards the feet, with uneven wisps.
                    depth = fy / max(1, fh)
                    if part in ("right_leg", "left_leg"):
                        depth = 0.6 + depth * 0.4
                    elif part == "body":
                        depth = depth * 0.55
                    else:
                        depth = 0.15 + depth * 0.5
                    wisp = 26 if (fx + fy // 5) % 5 == 0 else 0
                    a = 168 - depth * 150 + wisp + rng.randint(-8, 8)
                    a = max(18, min(200, a))
            if phase in ("turning", "hostile") and part == "body" and f == "front":
                if (fx, fy) in cracks:
                    r, g, b = (150, 148, 148) if phase == "turning" else (98, 90, 92)
            if phase == "hostile" and part in ("right_arm", "left_arm") and fy > fh - 5:
                r, g, b = r - 40, g - 42, b - 40  # darkened hands
            return rgba(r, g, b, a)
        paint_box(img, box, fn)
    return img


def paint_white_emissive(phase):
    img = Image.new("RGBA", (64 * S, 64 * S), (0, 0, 0, 0))
    if phase != "hostile":
        return img
    px = img.load()
    for (x, y), c in white_face_cells(phase).items():
        if c[0] > 100 and c[1] < 40:
            px[8 * S + x, 8 * S + y] = (200, 20, 16, 255)
    return img


# --------------------------------------------------------------------------
# The vessel: one body, two heads, for the first summoning
# --------------------------------------------------------------------------

def paint_vessel(black, white):
    img = black.copy()
    # Clear the black outer layers: the vessel is drawn without them.
    for box in OUTER.values():
        u, v, w, h, d = box
        for x in range(u * S, (u + 2 * d + 2 * w) * S):
            for y in range(v * S, (v + d + h) * S):
                img.putpixel((x, y), (0, 0, 0, 0))
    # Second head (uses the hat slot) is the white one.
    u, v, w, h, d = BASE["head"]
    for x in range(0, 32 * S):
        for y in range(0, 16 * S):
            img.putpixel((32 * S + x, y), white.getpixel((x, y)))
    # Left arm and leg are white.
    for part in ("left_arm", "left_leg"):
        u, v, w, h, d = BASE[part]
        for x in range(u * S, (u + 2 * d + 2 * w) * S):
            for y in range(v * S, (v + d + h) * S):
                img.putpixel((x, y), white.getpixel((x, y)))
    # The body is split down the middle with a ragged seam.
    rng = random.Random(5)
    u, v, w, h, d = BASE["body"]
    for x in range(u * S, (u + 2 * d + 2 * w) * S):
        for y in range(v * S, (v + d + h) * S):
            local = x - u * S
            # From the middle of the front, around the left side, to the middle
            # of the back: the character's left half is the white one.
            front_mid = (d + w // 2) * S + rng.randint(-1, 1)
            back_mid = (2 * d + w + w // 2) * S + rng.randint(-1, 1)
            if front_mid <= local < back_mid:
                c = white.getpixel((x, y))
                img.putpixel((x, y), c)
    return img


# --------------------------------------------------------------------------
# Particles
# --------------------------------------------------------------------------

def soft_blob(size, radius, colour, alpha):
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    c = (size - 1) / 2.0
    for y in range(size):
        for x in range(size):
            d = ((x - c) ** 2 + (y - c) ** 2) ** 0.5
            if d <= radius:
                a = alpha * (1.0 - (d / (radius + 0.6)) ** 1.6)
                img.putpixel((x, y), rgba(*colour, a))
    return img


def particles():
    os.makedirs(PARTICLE, exist_ok=True)
    for i, r in enumerate((3.6, 2.8, 2.0, 1.2)):
        soft_blob(8, r, (232, 240, 255), 235).save(os.path.join(PARTICLE, f"spectral_wisp_{i}.png"))
    rng = random.Random(3)
    for i in range(3):
        img = Image.new("RGBA", (8, 8), (0, 0, 0, 0))
        for _ in range(5 + i * 2):
            x, y = rng.randint(2, 5), rng.randint(2, 5)
            v = rng.randint(4, 22)
            img.putpixel((x, y), (v, v, v + 2, 230))
            img.putpixel((min(7, x + 1), y), (v, v, v, 150))
        img.save(os.path.join(PARTICLE, f"void_ash_{i}.png"))
    glyphs = [
        ["..#..", ".###.", "#.#.#", "..#..", ".#.#."],
        ["#...#", ".#.#.", "..#..", ".#.#.", "#...#"],
        [".###.", "#...#", "#.#.#", "#...#", ".###."],
        ["#.#.#", "#.#.#", ".###.", "..#..", "..#.."],
    ]
    for i, g in enumerate(glyphs):
        img = Image.new("RGBA", (8, 8), (0, 0, 0, 0))
        for y, row in enumerate(g):
            for x, ch in enumerate(row):
                if ch == "#":
                    img.putpixel((x + 1, y + 1), (255, 236, 230, 255))
        img.save(os.path.join(PARTICLE, f"ritual_glyph_{i}.png"))


def main():
    os.makedirs(ENTITY, exist_ok=True)
    black = {}
    for variant in ("red", "white", "blink", "blank"):
        black[variant] = paint_black(variant)
        black[variant].save(os.path.join(ENTITY, f"black_smile_{variant}.png"))
        paint_black(variant, emissive=True).save(
            os.path.join(ENTITY, f"black_smile_{variant}_glow.png"))
    white = {}
    for phase in ("spectral", "complete", "turning", "hostile"):
        white[phase] = paint_white(phase)
        white[phase].save(os.path.join(ENTITY, f"white_smile_{phase}.png"))
        paint_white_emissive(phase).save(os.path.join(ENTITY, f"white_smile_{phase}_glow.png"))
    paint_vessel(black["red"], white["spectral"]).save(os.path.join(ENTITY, "vessel.png"))
    particles()
    print("skins written to", os.path.abspath(ENTITY))


if __name__ == "__main__":
    main()
