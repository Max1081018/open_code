#!/usr/bin/env python3
"""Builds the item and block assets of THE SMILE.

  * 16x16 item textures and two block textures
  * item models (spawn eggs included), blockstates, block models
  * the crafting recipes for the ritual objects

The character skins are painted by tools/build_character_skins.py and every
sound by tools/build_horror_sounds.py; the older skin, sound and lang
functions below are kept for reference but are no longer run, because they
would overwrite the current assets. en_us.json and sounds.json are edited by
hand.

Everything is generated rather than downloaded, exactly like the base mod's
asset builder.

Usage:
    FFMPEG=/path/to/ffmpeg python3 tools/build_expansion_assets.py
"""

import json
import math
import os
import random
import struct
import subprocess
import sys
import wave

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "src", "main", "resources", "assets", "thesmile")
TEXTURES = os.path.join(RES, "textures", "entity")
ITEM_TEX = os.path.join(RES, "textures", "item")
BLOCK_TEX = os.path.join(RES, "textures", "block")
MODELS_ITEM = os.path.join(RES, "models", "item")
MODELS_BLOCK = os.path.join(RES, "models", "block")
BLOCKSTATES = os.path.join(RES, "blockstates")
SOUNDS = os.path.join(RES, "sounds")
RECIPES = os.path.join(ROOT, "src", "main", "resources", "data", "thesmile", "recipe")
FFMPEG = os.environ.get("FFMPEG", "ffmpeg")
RATE = 22050

HEAD_FRONT = (8, 8)


def ensure(path):
    os.makedirs(path, exist_ok=True)


# ------------------------------------------------------------------- textures


def blank(width, height, colour=(0, 0, 0, 0)):
    return Image.new("RGBA", (width, height), colour)


def px(image, x, y, colour):
    if 0 <= x < image.width and 0 <= y < image.height:
        image.putpixel((x, y), tuple(colour[:3]) + ((colour[3] if len(colour) > 3 else 255),))


def white_skin(body_alpha, features, body=(196, 196, 192)):
    """A white Steve skin: solid head, and a body at the given alpha.

    Only the head block of the skin sheet (0..32, 0..16) is the head. The old
    check covered most of the sheet, which painted the whole body fully opaque
    and made the spectral ghost look like a solid white person. The face is the
    negative of the black one: dark eyes and a dark grin on a white head, which
    is how the reference looks.
    """
    image = blank(64, 64, (0, 0, 0, 0))
    rnd = random.Random(features[0] + body_alpha)
    head = (226, 226, 222, 255)
    for y in range(64):
        for x in range(64):
            is_head = x < 32 and y < 16
            noise = rnd.randint(-4, 4)
            colour = (max(0, min(255, body[0] + noise)),
                      max(0, min(255, body[1] + noise)),
                      max(0, min(255, body[2] + noise)),
                      body_alpha)
            if is_head:
                colour = (max(0, min(255, head[0] + noise)),
                          max(0, min(255, head[1] + noise)),
                          max(0, min(255, head[2] + noise)), 255)
            image.putpixel((x, y), colour)

    ox, oy = HEAD_FRONT
    # Eyes, dark, same places as the black face.
    for x in (1, 2, 5, 6):
        for y in (2, 3):
            px(image, ox + x, oy + y, features)
    # The same disconnected grin as the black one, mirrored into the dark.
    for x in (1, 6):
        px(image, ox + x, oy + 4, features)
    for x in (1, 2, 4, 5):
        px(image, ox + x, oy + 5, features)
    for x in (2, 3, 4, 5):
        px(image, ox + x, oy + 6, features)
    # A few real white teeth inside the grin, so it reads as a smile.
    for x in (2, 5):
        px(image, ox + x, oy + 5, (250, 250, 248, 255))
    return image


def build_white_skins():
    ensure(TEXTURES)
    spectral = white_skin(105, (22, 22, 22))
    complete = white_skin(255, (22, 22, 22))
    hostile = white_skin(255, (132, 22, 16))
    for name, image in (("face_white_spectral", spectral),
                        ("face_white_body", complete),
                        ("face_white_hostile", hostile)):
        image.save(os.path.join(TEXTURES, name + ".png"))
        print("texture", os.path.join("textures", "entity", name + ".png"))


def item_base(colour, shade=24):
    image = blank(16, 16, (0, 0, 0, 0))
    rnd = random.Random(colour[0] * 31 + colour[1])
    for y in range(16):
        for x in range(16):
            if x < 2 or x > 13 or y < 2 or y > 13:
                continue
            n = rnd.randint(-shade, shade)
            px(image, x, y, (max(0, min(255, colour[0] + n)),
                             max(0, min(255, colour[1] + n)),
                             max(0, min(255, colour[2] + n))))
    return image


def build_item_textures():
    ensure(ITEM_TEX)

    def save(name, image):
        image.save(os.path.join(ITEM_TEX, name + ".png"))
        print("texture", os.path.join("textures", "item", name + ".png"))

    # The book: a dark cover with a pale sigil.
    book = item_base((60, 45, 34))
    for x, y in ((5, 4), (6, 4), (9, 4), (10, 4), (7, 5), (8, 5), (7, 7), (8, 7),
                 (6, 9), (9, 9), (7, 11), (8, 11)):
        px(book, x, y, (222, 220, 210))
    save("the_forgotten_ritual", book)

    # The map: parchment and a red X.
    paper = item_base((206, 194, 160), 12)
    for x, y in ((3, 4), (4, 5), (5, 6), (10, 4), (9, 5), (8, 6), (6, 9), (7, 10), (8, 11)):
        px(paper, x, y, (150, 30, 24))
    save("the_forgotten_map", paper)

    # A torn page: one ragged edge, a few lines of faded writing, a dark stain.
    page = blank(16, 16, (0, 0, 0, 0))
    rnd = random.Random(77)
    for y in range(2, 14):
        tear = 11 + rnd.randint(0, 2)
        for x in range(4, tear):
            n = rnd.randint(-10, 10)
            px(page, x, y, (214 + n, 204 + n, 172 + n))
    for y in (4, 6, 8, 10):
        for x in range(5, 10 + rnd.randint(-1, 1)):
            if rnd.random() < 0.75:
                px(page, x, y, (92, 80, 70))
    for x, y in ((8, 11), (9, 11), (8, 12), (9, 12), (10, 12)):
        px(page, x, y, (70, 22, 20))
    save("torn_page", page)

    # Every ritual item carries a bright colour of its own, so it still reads
    # when the player is standing in a cave with no light at all.
    ash = item_base((96, 82, 70), 22)
    for x, y in ((5, 3), (7, 4), (9, 5), (6, 7), (8, 8), (10, 9), (5, 10), (7, 11)):
        px(ash, x, y, (255, 138, 42))
    for x, y in ((4, 6), (8, 4), (9, 10), (6, 9)):
        px(ash, x, y, (255, 214, 120))
    save("sealed_ash", ash)

    bone = blank(16, 16, (0, 0, 0, 0))
    for x, y in ((4, 3), (5, 4), (6, 5), (7, 6), (6, 7), (7, 8), (8, 9), (9, 10), (10, 11)):
        px(bone, x, y, (222, 218, 200))
    for x, y in ((3, 2), (8, 11), (11, 12), (4, 4)):
        px(bone, x, y, (240, 242, 216))
    for x, y in ((6, 3), (7, 7), (9, 10)):
        px(bone, x, y, (255, 255, 246))
    save("forgotten_bone", bone)

    pale = blank(16, 16, (0, 0, 0, 0))
    for x, y in ((7, 2), (6, 3), (7, 3), (8, 3), (5, 4), (6, 4), (7, 4), (8, 4), (9, 4),
                 (6, 5), (7, 5), (8, 5), (5, 6), (6, 6), (7, 6), (8, 7), (7, 8),
                 (6, 9), (7, 10)):
        px(pale, x, y, (166, 244, 255))
    for x, y in ((7, 4), (6, 5), (7, 6), (8, 5)):
        px(pale, x, y, (230, 255, 255))
    save("pale_fragment", pale)

    essence = blank(16, 16, (0, 0, 0, 0))
    for y in range(16):
        for x in range(16):
            dx, dy = x - 7.5, y - 7.5
            distance = math.sqrt(dx * dx + dy * dy)
            if distance < 5.0:
                shade = int(60 - distance * 8)
                px(essence, x, y, (30 + shade, 24 + shade, 40 + shade))
    for x, y in ((4, 5), (10, 5), (4, 9), (10, 9)):
        px(essence, x, y, (206, 130, 255))
    for x, y in ((7, 6), (8, 7), (7, 8), (6, 7), (9, 7)):
        px(essence, x, y, (238, 200, 255))
    save("bound_essence", essence)

    thread = item_base((120, 92, 60), 16)
    for y in range(3, 13):
        px(thread, 4, y, (255, 64, 64))
        px(thread, 5, y, (222, 34, 34))
        px(thread, 10, y, (255, 64, 64))
        px(thread, 11, y, (222, 34, 34))
    for x, y in ((4, 3), (11, 5), (4, 9), (10, 11)):
        px(thread, x, y, (255, 186, 180))
    save("ritual_thread", thread)

    relic = blank(16, 16, (0, 0, 0, 0))
    for y in range(16):
        for x in range(16):
            distance = math.sqrt((x - 7.5) ** 2 + (y - 7.5) ** 2)
            if 3.2 < distance < 6.0:
                px(relic, x, y, (44, 36, 52))
    for x, y in ((7, 2), (8, 2), (2, 7), (2, 8), (13, 7), (13, 8), (7, 13), (8, 13)):
        px(relic, x, y, (226, 228, 255))
    for x, y in ((7, 1), (1, 7), (14, 8), (8, 14)):
        px(relic, x, y, (255, 255, 255))
    save("hollow_relic", relic)

    blood = blank(16, 16, (0, 0, 0, 0))
    for y in range(3, 13):
        for x in range(6, 10):
            if y >= 4 or 6 <= x <= 9:
                px(blood, x, y, (196, 16, 24) if x != 7 else (255, 40, 44))
    for x in range(5, 11):
        px(blood, x, 2, (255, 206, 210))
    save("villager_blood", blood)

    heart = blank(16, 16, (0, 0, 0, 0))
    for y in range(3, 13):
        for x in range(3, 13):
            heart_shape = ((x - 8) / 4.6) ** 2 + ((y - 7) / 4.0) ** 2 < 1.0 and not (y > 9 and abs(x - 8) < 2)
            if heart_shape:
                px(heart, x, y, (212, 20, 30))
    for x, y in ((5, 5), (10, 5), (6, 4), (11, 4)):
        px(heart, x, y, (255, 92, 100))
    save("villager_heart", heart)

    # ---- block textures
    ensure(BLOCK_TEX)

    stone = item_base((46, 46, 50), 10)
    # Brick lines and a small pale marking.
    for x in range(16):
        px(stone, x, 3, (28, 28, 32))
        px(stone, x, 7, (28, 28, 32))
        px(stone, x, 11, (28, 28, 32))
    for y in range(16):
        px(stone, 4, y, (30, 30, 34))
        px(stone, 12, y, (30, 30, 34))
    # A bright, cold rune, so the stones keep their colour in a dark room and a
    # ritual you built is somewhere you can still find.
    for x, y in ((5, 5), (6, 5), (7, 5), (6, 6), (10, 9), (9, 9), (10, 8), (8, 9)):
        px(stone, x, y, (130, 240, 255))
    for x, y in ((5, 6), (7, 6), (9, 10), (11, 9)):
        px(stone, x, y, (52, 140, 168))
    stone.save(os.path.join(BLOCK_TEX, "ritual_stone.png"))
    print("texture", "textures/block/ritual_stone.png")

    altar = item_base((38, 34, 42), 8)
    for x in range(16):
        px(altar, x, 0, (20, 18, 24))
        px(altar, x, 15, (20, 18, 24))
    for y in range(16):
        px(altar, 0, y, (20, 18, 24))
        px(altar, 15, y, (20, 18, 24))
    for x, y in ((7, 3), (8, 3), (6, 4), (9, 4), (5, 6), (10, 6),
                 (5, 9), (10, 9), (6, 11), (9, 11), (7, 12), (8, 12)):
        px(altar, x, y, (240, 248, 255))
    for x, y in ((7, 6), (8, 6), (7, 7), (8, 7), (7, 8), (8, 8)):
        px(altar, x, y, (176, 240, 255))
    for x in (3, 4, 11, 12):
        px(altar, x, 8, (232, 38, 44))
    altar.save(os.path.join(BLOCK_TEX, "ritual_altar.png"))
    print("texture", "textures/block/ritual_altar.png")


# -------------------------------------------------------------------- models


def write_json(path, value):
    ensure(os.path.dirname(path))
    with open(path, "w", encoding="utf-8") as handle:
        json.dump(value, handle, indent=2)


def build_models():
    items = ["the_forgotten_ritual", "the_forgotten_map", "sealed_ash", "forgotten_bone",
             "pale_fragment", "bound_essence", "ritual_thread", "hollow_relic",
             "villager_blood", "villager_heart", "torn_page"]
    for name in items:
        write_json(os.path.join(MODELS_ITEM, name + ".json"), {
            "parent": "item/generated",
            "textures": {"layer0": "thesmile:item/" + name}
        })

    for egg in ("smile_spawn_egg", "white_smile_spawn_egg"):
        write_json(os.path.join(MODELS_ITEM, egg + ".json"), {"parent": "item/template_spawn_egg"})

    blocks = ["ritual_stone", "ritual_altar"]
    for name in blocks:
        write_json(os.path.join(MODELS_BLOCK, name + ".json"), {
            "parent": "block/cube_all",
            "textures": {"all": "thesmile:block/" + name}
        })
        write_json(os.path.join(BLOCKSTATES, name + ".json"), {
            "variants": {"": {"model": "thesmile:block/" + name}}
        })
        write_json(os.path.join(MODELS_ITEM, name + ".json"), {
            "parent": "thesmile:block/" + name
        })
    print("models and blockstates written")


def build_recipes():
    ensure(RECIPES)
    write_json(os.path.join(RECIPES, "ritual_thread.json"), {
        "type": "minecraft:crafting_shapeless",
        "ingredients": [{"item": "minecraft:string"}, {"item": "thesmile:pale_fragment"}],
        "result": {"id": "thesmile:ritual_thread", "count": 1}
    })
    # The easy recipes the first ritual uses: cobblestone, coal, raw iron.
    write_json(os.path.join(RECIPES, "ritual_stone.json"), {
        "type": "minecraft:crafting_shapeless",
        "category": "misc",
        "ingredients": [{"tag": "minecraft:stone_crafting_materials"}, {"tag": "minecraft:coals"}],
        "result": {"id": "thesmile:ritual_stone", "count": 2}
    })
    write_json(os.path.join(RECIPES, "ritual_altar.json"), {
        "type": "minecraft:crafting_shaped",
        "category": "misc",
        "pattern": ["CCC", "CIC", "CCC"],
        "key": {
            "C": {"tag": "minecraft:stone_crafting_materials"},
            "I": {"item": "minecraft:raw_iron"}
        },
        "result": {"id": "thesmile:ritual_altar", "count": 1}
    })
    # The original recipes still work, for anyone who has the materials.
    write_json(os.path.join(RECIPES, "ritual_stone_from_ash.json"), {
        "type": "minecraft:crafting_shapeless",
        "ingredients": [{"item": "minecraft:stone"}, {"item": "thesmile:sealed_ash"}],
        "result": {"id": "thesmile:ritual_stone", "count": 4}
    })
    write_json(os.path.join(RECIPES, "ritual_altar_from_relic.json"), {
        "type": "minecraft:crafting_shaped",
        "pattern": ["SSS", "SRS", "SSS"],
        "key": {
            "S": {"item": "thesmile:ritual_stone"},
            "R": {"item": "thesmile:hollow_relic"}
        },
        "result": {"id": "thesmile:ritual_altar", "count": 1}
    })
    print("recipes written")


# --------------------------------------------------------------------- audio


def count(duration):
    return int(RATE * duration)


def sine(duration, frequency, phase=0.0):
    n = count(duration)
    return [math.sin(2.0 * math.pi * frequency * i / RATE + phase) for i in range(n)]


def noise(duration, rnd):
    return [rnd.uniform(-1.0, 1.0) for _ in range(count(duration))]


def lowpass(signal, cutoff):
    a = math.exp(-2.0 * math.pi * cutoff / RATE)
    out = []
    state = 0.0
    for sample in signal:
        state = (1.0 - a) * sample + a * state
        out.append(state)
    return out


def highpass(signal, cutoff):
    low = lowpass(signal, cutoff)
    return [sample - low_sample for sample, low_sample in zip(signal, low)]


def bandpass(signal, low, high):
    return lowpass(highpass(signal, low), high)


def sweep(duration, start, end):
    n = count(duration)
    out = []
    phase = 0.0
    for i in range(n):
        frequency = start + (end - start) * (i / max(1, n - 1))
        phase += 2.0 * math.pi * frequency / RATE
        out.append(math.sin(phase))
    return out


def envelope(duration, attack, decay_curve=2.0):
    n = count(duration)
    out = []
    attack_samples = max(1, int(n * attack))
    for i in range(n):
        if i < attack_samples:
            out.append(i / attack_samples)
        else:
            progress = (i - attack_samples) / max(1, (n - attack_samples))
            out.append(max(0.0, 1.0 - progress) ** decay_curve)
    return out


def mix(*layers):
    length = max(len(layer) for layer in layers)
    out = [0.0] * length
    for layer in layers:
        for i, sample in enumerate(layer):
            out[i] += sample
    return out


def times(signal, gains):
    return [sample * gain for sample, gain in zip(signal, gains)]


def scale(signal, gain):
    return [sample * gain for sample in signal]


def normalise(signal, peak_db):
    peak = max((abs(sample) for sample in signal), default=0.0)
    if peak < 1e-9:
        return signal
    target = 10.0 ** (peak_db / 20.0)
    gain = target / peak
    return [sample * gain for sample in signal]


def tremolo(duration, rate):
    n = count(duration)
    return [0.5 + 0.5 * math.sin(2.0 * math.pi * rate * i / RATE) for i in range(n)]


def write_wav(path, signal):
    with wave.open(path, "wb") as handle:
        handle.setnchannels(1)
        handle.setsampwidth(2)
        handle.setframerate(RATE)
        frames = bytearray()
        for sample in signal:
            frames += struct.pack("<h", int(max(-1.0, min(1.0, sample)) * 32767))
        handle.writeframes(bytes(frames))


def design():
    rnd = random.Random(19)
    out = {}

    whisper = bandpass(noise(2.4, rnd), 900, 3200)
    shapes = tremolo(2.4, 2.1)
    out["white_whisper"] = normalise(
        times(whisper, [0.30 + 0.70 * shape for shape in shapes]), -24.0)

    step = bandpass(noise(0.18, rnd), 120, 520)
    out["white_step"] = normalise(times(step, envelope(0.18, 0.01, 3.2)), -21.0)

    vanish = mix(scale(sweep(1.6, 900.0, 90.0), 0.7),
                 scale(lowpass(noise(1.6, rnd), 800), 0.6))
    out["white_vanish"] = normalise(times(vanish, envelope(1.6, 0.05, 1.9)), -20.0)

    hum = mix(scale(sine(5.0, 47.0), 1.0), scale(sine(5.0, 94.0), 0.5),
              scale(lowpass(noise(5.0, rnd), 130), 0.6))
    out["ritual_hum"] = normalise(times(hum, tremolo(5.0, 0.18)), -24.0)

    warn = mix(scale(bandpass(noise(0.9, rnd), 300, 1800), 0.8),
               scale(sweep(0.9, 220.0, 80.0), 0.4))
    out["black_warn"] = normalise(times(warn, envelope(0.9, 0.02, 2.6)), -18.0)

    bell = mix(scale(sine(4.0, 233.0), 0.9), scale(sine(4.0, 348.0), 0.5),
               scale(sine(4.0, 697.0), 0.25))
    out["bell_tone"] = normalise(times(bell, envelope(4.0, 0.01, 1.1)), -20.0)

    beat = mix(scale(sine(0.6, 62.0), 1.0), scale(sine(0.6, 44.0), 0.6))
    out["heartbeat"] = normalise(times(beat, envelope(0.6, 0.03, 3.4)), -22.0)

    craft = mix(scale(sine(2.6, 55.0), 1.0), scale(sweep(2.6, 130.0, 46.0), 0.5),
                scale(lowpass(noise(2.6, rnd), 320), 0.5))
    out["ritual_start"] = normalise(times(craft, envelope(2.6, 0.08, 1.4)), -20.0)

    summon = mix(scale(sine(3.4, 174.0), 0.7), scale(sine(3.4, 261.0), 0.4),
                 scale(bandpass(noise(3.4, rnd), 600, 2600), 0.35))
    out["white_summon"] = normalise(times(summon, tremolo(3.4, 1.4)), -21.0)

    dawn = mix(scale(sine(5.0, 196.0), 0.6), scale(sine(5.0, 294.0), 0.4),
               scale(sine(5.0, 392.0), 0.25), scale(lowpass(noise(5.0, rnd), 500), 0.3))
    out["dawn"] = normalise(times(dawn, envelope(5.0, 1.2, 1.6)), -22.0)

    night = mix(scale(sine(5.0, 73.0), 1.0), scale(sine(5.0, 110.0), 0.5),
                scale(lowpass(noise(5.0, rnd), 160), 0.6))
    out["nightfall"] = normalise(times(night, envelope(5.0, 1.6, 1.4)), -23.0)

    page = mix(scale(bandpass(noise(0.55, rnd), 1200, 5200), 0.9),
               scale(sweep(0.55, 2600.0, 900.0), 0.4))
    out["book_open"] = normalise(times(page, envelope(0.55, 0.01, 4.0)), -20.0)
    return out


def build_sounds():
    ensure(SOUNDS)
    for name, signal in design().items():
        wav_path = os.path.join(SOUNDS, name + ".wav")
        ogg_path = os.path.join(SOUNDS, name + ".ogg")
        write_wav(wav_path, signal)
        result = subprocess.run([FFMPEG, "-y", "-loglevel", "error", "-i", wav_path,
                                 "-c:a", "libvorbis", "-q:a", "3", ogg_path],
                                capture_output=True)
        if result.returncode != 0:
            print("ffmpeg failed for", name, result.stderr.decode("utf-8", "replace"), file=sys.stderr)
            sys.exit(1)
        os.remove(wav_path)
        with open(ogg_path, "rb") as handle:
            if handle.read(4) != b"OggS":
                print("not an ogg file:", ogg_path, file=sys.stderr)
                sys.exit(1)
        print("sound", name, len(signal) // RATE, "s")


# ------------------------------------------------------------ lang and sounds


def merge_lang():
    path = os.path.join(RES, "lang", "en_us.json")
    with open(path, "r", encoding="utf-8") as handle:
        data = json.load(handle)
    data.update({
        "entity.thesmile.white_smile": "WHITE SMILE",
        "item.thesmile.white_smile_spawn_egg": "WHITE SMILE Spawn Egg",
        "item.thesmile.the_forgotten_ritual": "The Forgotten Ritual",
        "item.thesmile.the_forgotten_map": "The Forgotten Map",
        "item.thesmile.sealed_ash": "Sealed Ash",
        "item.thesmile.forgotten_bone": "Forgotten Bone",
        "item.thesmile.pale_fragment": "Pale Fragment",
        "item.thesmile.bound_essence": "Bound Essence",
        "item.thesmile.ritual_thread": "Ritual Thread",
        "item.thesmile.hollow_relic": "Hollow Relic",
        "item.thesmile.villager_blood": "Villager Blood",
        "item.thesmile.villager_heart": "Villager Heart",
        "block.thesmile.ritual_stone": "Ritual Stone",
        "block.thesmile.ritual_altar": "Ritual Altar",
        "thesmile.subtitle.white_whisper": "a white whisper",
        "thesmile.subtitle.white_step": "a white step",
        "thesmile.subtitle.white_vanish": "it left",
        "thesmile.subtitle.ritual_hum": "the room hums",
        "thesmile.subtitle.black_warn": "it is trying to warn you",
        "thesmile.subtitle.bell_tone": "a bell under the ground",
        "thesmile.subtitle.heartbeat": "your heartbeat",
        "thesmile.subtitle.ritual_start": "the altar wakes up",
        "thesmile.subtitle.white_summon": "something is called",
        "thesmile.subtitle.dawn": "morning",
        "thesmile.subtitle.nightfall": "the light goes",
        "thesmile.subtitle.book_open": "a page turns"
    })
    with open(path, "w", encoding="utf-8") as handle:
        json.dump(data, handle, indent=2)
        handle.write("\n")
    print("lang updated")


def merge_sounds():
    path = os.path.join(RES, "sounds.json")
    with open(path, "r", encoding="utf-8") as handle:
        data = json.load(handle)
    for name in ("white_whisper", "white_step", "white_vanish", "ritual_hum",
                 "black_warn", "bell_tone", "heartbeat", "ritual_start",
                 "white_summon", "dawn", "nightfall", "book_open"):
        data[name] = {
            "subtitle": "thesmile.subtitle." + name,
            "sounds": ["thesmile:" + name]
        }
    with open(path, "w", encoding="utf-8") as handle:
        json.dump(data, handle, indent=2)
        handle.write("\n")
    print("sounds.json updated")


def main():
    build_item_textures()
    build_models()
    build_recipes()


if __name__ == "__main__":
    main()
