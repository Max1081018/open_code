#!/usr/bin/env python3
"""
Paints every character texture for THE SMILE from the two reference images.

All skins use the vanilla 64x64 player layout, painted at 4x (256x256) so the
face can carry the reference details (thin fang lines, the red halo around
Black Smile's eyes) while the model's UVs stay exactly the vanilla player UVs.
Minecraft normalises UVs by the declared 64x64 size, so a 256x256 image simply
renders at four times the detail.

Run from the repository root:  python3 tools/build_character_skins.py
"""
import os
import random
from PIL import Image

ROOT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources",
                    "assets", "thesmile", "textures")
ENTITY = os.path.join(ROOT, "entity")
PARTICLE = os.path.join(ROOT, "particle")
S = 4  # pixels per skin pixel (256x256 skins: 32x32 on the face)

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


# Black Smile's grin, sampled from the reference picture onto the 32x32 face:
# a block raised at each corner, a hard step down (no smooth curve, it is
# blocky like the picture), the side teeth sitting higher than the middle ones,
# two dark fang gaps where they meet, and a solid lower band. Like the picture
# it is not quite symmetrical: the left step is a pixel wider.
GRIN_32 = {
    22: [(4, 5), (26, 27)],
    23: [(4, 5), (26, 27)],
    24: [(4, 5), (26, 27)],
    25: [(6, 9), (23, 25)],
    26: [(6, 9), (23, 25)],
    27: [(6, 11), (13, 18), (20, 25)],
    28: [(6, 11), (13, 18), (20, 25)],
    29: [(8, 23)],
    30: [(8, 23)],
    31: [(8, 23)],
}
# Eyes: 4x4 red squares at these columns, rows 13-16, with a dark-red halo
# that bleeds sideways, as in the picture.
EYES_32 = (8, 20)
EYE_W = 4
EYE_ROWS = (13, 16)


def black_face_cells(variant):
    """Returns {(x, y) hi-res: colour} for the front of the head."""
    out = {}
    k = S * 8 // 32  # hi-res pixels per 32-grid pixel
    eye_core = (200, 14, 12, 255)
    eye_hot = (255, 70, 52, 255)
    halo1 = (96, 4, 5, 255)
    halo2 = (40, 1, 2, 255)
    grin = (242, 242, 236, 255)
    grin_edge = (206, 204, 198, 255)

    def put(x, y, c):
        for dx in range(k):
            for dy in range(k):
                out[(x * k + dx, y * k + dy)] = c

    if variant in ("red", "white"):
        core = eye_core if variant == "red" else (238, 234, 230, 255)
        hot = eye_hot if variant == "red" else (255, 255, 255, 255)
        top, bottom = EYE_ROWS
        for ex in EYES_32:
            right = ex + EYE_W - 1
            # The glow bleeds sideways more than up and down, as in the picture.
            for x in range(ex - 2, right + 3):
                for y in range(top - 1, bottom + 2):
                    dx = 0 if ex <= x <= right else min(abs(x - ex), abs(x - right))
                    dy = 0 if top <= y <= bottom else 1
                    if dx == 1 and dy == 0 or dx == 0 and dy == 1:
                        put(x, y, halo1)
                    elif dx == 2 and dy == 0 or dx == 1 and dy == 1:
                        put(x, y, halo2)
            for x in range(ex, right + 1):
                for y in range(top, bottom + 1):
                    put(x, y, core)
            put(ex, top, hot)
    elif variant == "blink":
        for ex in EYES_32:
            for x in range(ex - 1, ex + EYE_W + 1):
                put(x, 15, halo1 if x in (ex - 1, ex + EYE_W) else eye_core)

    if variant != "blank":
        for y, spans in GRIN_32.items():
            for x0, x1 in spans:
                for x in range(x0, x1 + 1):
                    put(x, y, grin_edge if y == 31 else grin)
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
                    if fy < S and rng.random() < 0.55:
                        return rgba(9, 9, 11)
                    return None
                if f == "top":
                    return rgba(13, 13, 15) if rng.random() < 0.25 else None
                if fy < 3 * S // 2 or edge < S:
                    return rgba(10, 10, 12) if rng.random() < 0.5 else None
                return None
            if f in ("top", "bottom"):
                return None
            chance = 0.0
            if edge < S:
                chance = 0.45
            if bottom < 3 * S // 2:
                chance = max(chance, 0.5)
            # Long tatters hanging from sleeves and the hem of the body.
            if part in ("body", "right_arm", "left_arm") and bottom < 3 * S and (fx // (S // 2)) % 3 == 1:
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
            x, y = crng.randint(0, 8 * S - 1), crng.randint(0, 12 * S - 1)
            for _ in range(crng.randint(2 * S, 5 * S)):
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
    particles()
    print("skins written to", os.path.abspath(ENTITY))


if __name__ == "__main__":
    main()
