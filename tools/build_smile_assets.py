#!/usr/bin/env python3
"""
Builds every asset THE SMILE ships with.

  * four 64x64 skins on the standard Steve layout, which is what the mod renders
  * eleven synthesised sounds, encoded to Ogg Vorbis with ffmpeg
  * the icon
  * model/the_smile.bbmodel, the same vanilla biped geometry the mod renders,
    with the skins embedded so it opens in Blockbench with no missing pieces

Everything here is generated rather than downloaded: there is no third-party art,
no sampled audio, and no licence to worry about.

Usage:
    FFMPEG=/path/to/ffmpeg python3 tools/build_smile_assets.py
"""

import base64
import io
import json
import math
import os
import random
import struct
import subprocess
import sys
import uuid
import wave

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "src", "main", "resources", "assets", "thesmile")
TEXTURES = os.path.join(RES, "textures", "entity")
SOUNDS = os.path.join(RES, "sounds")
MODEL_DIR = os.path.join(ROOT, "model")
FFMPEG = os.environ.get("FFMPEG", "ffmpeg")

RATE = 22050

# Standard Steve skin layout -------------------------------------------------
# head: uv(0,0) 8x8x8 | body: uv(16,16) 8x12x4 | right leg: uv(0,16)
# right arm: uv(40,16) | left leg: uv(16,48) | left arm: uv(32,48)
HEAD_FRONT = (8, 8)          # top left of the head's front face
HAT_AREA = (32, 0, 64, 16)   # unused second head layer: kept transparent

BLACK = (7, 7, 9)
RED_EYES = (198, 32, 24)
WHITE_EYES = (238, 238, 234)
DIM_RED = (122, 17, 13)
GRIN = (236, 236, 232)


def new_skin(seed):
    """A near-black skin with a little noise, so it is not a hole in the screen."""
    image = Image.new("RGBA", (64, 64), BLACK + (255,))
    pixels = image.load()
    rnd = random.Random(seed)
    for y in range(64):
        for x in range(64):
            n = rnd.randint(0, 4)
            pixels[x, y] = (BLACK[0] + n, BLACK[1] + n, BLACK[2] + n + 1, 255)

    # The hat layer is not rendered, and must never cover the face if it were.
    for y in range(HAT_AREA[1], HAT_AREA[3]):
        for x in range(HAT_AREA[0], HAT_AREA[2]):
            pixels[x, y] = (0, 0, 0, 0)
    return image


def draw_face(image, eyes=None, blink=False, grin=True):
    pixels = image.load()
    ox, oy = HEAD_FRONT

    def put(lx, ly, colour):
        pixels[ox + lx, oy + ly] = colour + (255,)

    if blink:
        # Two thin lines instead of eyes. The grin does not move.
        for x in (1, 2, 5, 6):
            put(x, 3, DIM_RED)
    elif eyes is not None:
        for x in (1, 2, 5, 6):
            for y in (2, 3):
                put(x, y, eyes)

    if grin:
        # A wide, slightly curved grin: corners turned up, notches between the
        # teeth, and a solid band underneath. Four disconnected white strokes
        # rather than one drawn-on cartoon mouth.
        put(1, 4, GRIN)
        put(6, 4, GRIN)
        for x in (1, 2, 4, 5):
            put(x, 5, GRIN)
        for x in (2, 3, 4, 5):
            put(x, 6, GRIN)
    return image


def build_skins():
    os.makedirs(TEXTURES, exist_ok=True)
    skins = {}

    red = draw_face(new_skin(11), eyes=RED_EYES)
    white = draw_face(new_skin(12), eyes=WHITE_EYES)
    blink = draw_face(new_skin(13), blink=True)
    blank = new_skin(14)

    for name, image in (("face_red", red), ("face_white", white),
                        ("face_blink", blink), ("face_blank", blank)):
        path = os.path.join(TEXTURES, name + ".png")
        image.save(path)
        skins[name] = image
        print("texture", os.path.relpath(path, ROOT))

    # 128x128 icon: the figure, straight on, exactly as it is drawn in game.
    icon = Image.new("RGBA", (128, 128), (4, 4, 6, 255))
    pixels = icon.load()
    rnd = random.Random(21)
    for y in range(128):
        for x in range(128):
            n = rnd.randint(0, 3)
            pixels[x, y] = (4 + n, 4 + n, 6 + n, 255)

    def box(x0, y0, x1, y1, colour):
        for y in range(y0, y1):
            for x in range(x0, x1):
                if 0 <= x < 128 and 0 <= y < 128:
                    pixels[x, y] = colour + (255,)

    body = (9, 9, 11)
    box(40, 60, 88, 128, body)      # torso
    box(28, 64, 40, 110, body)      # arms
    box(88, 64, 100, 110, body)
    box(44, 16, 84, 60, body)       # head
    scale = 4
    for x in range(8):
        for y in range(8):
            if red.getpixel((HEAD_FRONT[0] + x, HEAD_FRONT[1] + y))[3] == 0:
                continue
            colour = red.getpixel((HEAD_FRONT[0] + x, HEAD_FRONT[1] + y))
            if colour[:3] == BLACK[:3] or (
                    abs(colour[0] - BLACK[0]) <= 4 and abs(colour[1] - BLACK[1]) <= 4):
                continue
            box(44 + x * scale, 16 + y * scale, 44 + (x + 1) * scale, 16 + (y + 1) * scale, colour[:3])

    icon_path = os.path.join(RES, "icon.png")
    icon.save(icon_path)
    print("texture", os.path.relpath(icon_path, ROOT))
    return skins


# --------------------------------------------------------------------- audio


def seconds(n):
    return n / RATE


def count(duration):
    return int(RATE * duration)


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


def sine(duration, frequency, phase=0.0):
    n = count(duration)
    return [math.sin(2.0 * math.pi * frequency * i / RATE + phase) for i in range(n)]


def sweep(duration, start, end):
    n = count(duration)
    out = []
    phase = 0.0
    for i in range(n):
        frequency = start + (end - start) * (i / max(1, n - 1))
        phase += 2.0 * math.pi * frequency / RATE
        out.append(math.sin(phase))
    return out


def rms_tremolo(duration, rate):
    n = count(duration)
    return [0.5 + 0.5 * math.sin(2.0 * math.pi * rate * i / RATE) for i in range(n)]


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


def pad(signal, duration):
    n = count(duration)
    return signal[:n] + [0.0] * max(0, n - len(signal))


def write_wav(path, signal):
    with wave.open(path, "wb") as handle:
        handle.setnchannels(1)
        handle.setsampwidth(2)
        handle.setframerate(RATE)
        frames = bytearray()
        for sample in signal:
            value = int(max(-1.0, min(1.0, sample)) * 32767)
            frames += struct.pack("<h", value)
        handle.writeframes(bytes(frames))


def design_sounds():
    rnd = random.Random(7)
    designs = {}

    # A footstep you can only just hear, and cannot place.
    thud = bandpass(noise(0.16, rnd), 60, 320)
    body = times(thud, envelope(0.16, 0.01, 3.0))
    designs["step"] = normalise(mix(body, scale(sine(0.16, 62.0), 0.25)), -20.0)

    # Slow, too regular breathing.
    breath = bandpass(noise(1.35, rnd), 380, 1500)
    gust = mix(times(breath, rms_tremolo(1.35, 1.6)), scale(lowpass(noise(1.35, rnd), 220), 0.4))
    designs["breath"] = normalise(times(gust, envelope(1.35, 0.35, 1.4)), -22.0)

    # Something far away, underground, that could be anything.
    rumble = mix(sine(4.2, 41.0), scale(sine(4.2, 57.5), 0.6),
                 scale(lowpass(noise(4.2, rnd), 180), 0.8))
    designs["distant"] = normalise(times(rumble, rms_tremolo(4.2, 0.35)), -24.0)

    # Whispering where nobody is standing.
    whisper = bandpass(noise(2.2, rnd), 700, 2600)
    shapes = rms_tremolo(2.2, 3.1)
    designs["whisper"] = normalise(
        times(whisper, [0.35 + 0.65 * shape for shape in shapes]), -25.0)

    # The rare sting, when it is right there.
    sting = mix(scale(sine(1.5, 233.0), 0.7), scale(sine(1.5, 246.9), 0.7),
                scale(sine(1.5, 116.0), 0.5), scale(bandpass(noise(1.5, rnd), 200, 4000), 0.8))
    designs["sting"] = normalise(times(sting, envelope(1.5, 0.02, 2.2)), -11.0)

    # It starts watching: a low swell you feel more than hear.
    swell = mix(scale(sine(2.0, 38.0), 1.0), scale(sine(2.0, 76.0), 0.35),
                scale(lowpass(noise(2.0, rnd), 160), 0.5))
    designs["observe_start"] = normalise(times(swell, envelope(2.0, 0.55, 1.6)), -21.0)

    # It stops watching.
    click = mix(scale(bandpass(noise(0.30, rnd), 900, 3400), 0.7),
                scale(sweep(0.30, 620.0, 180.0), 0.3))
    designs["observe_end"] = normalise(times(click, envelope(0.30, 0.02, 3.4)), -22.0)

    # The pressure of being hunted.
    rising = mix(scale(sweep(1.7, 74.0, 232.0), 1.0),
                 scale(lowpass(noise(1.7, rnd), 900), 0.5))
    designs["hunt"] = normalise(times(rising, envelope(1.7, 0.25, 1.2)), -14.0)

    # It leaves.
    fall = mix(scale(sweep(1.3, 420.0, 52.0), 0.8),
               scale(lowpass(noise(1.3, rnd), 700), 0.5))
    designs["vanish"] = normalise(times(fall, envelope(1.3, 0.05, 1.8)), -18.0)

    # Barely-there air.
    air = bandpass(noise(1.8, rnd), 250, 1200)
    designs["presence"] = normalise(times(air, envelope(1.8, 0.4, 1.2)), -27.0)

    # Almost nothing at all: a single very quiet high tone.
    designs["silence"] = normalise(times(sine(0.70, 2100.0), envelope(0.70, 0.06, 4.0)), -30.0)

    return designs


def build_sounds():
    os.makedirs(SOUNDS, exist_ok=True)
    designs = design_sounds()
    for name, signal in designs.items():
        wav_path = os.path.join(SOUNDS, name + ".wav")
        ogg_path = os.path.join(SOUNDS, name + ".ogg")
        write_wav(wav_path, signal)
        command = [FFMPEG, "-y", "-loglevel", "error", "-i", wav_path,
                   "-c:a", "libvorbis", "-q:a", "3", ogg_path]
        result = subprocess.run(command, capture_output=True)
        if result.returncode != 0:
            print("ffmpeg failed for", name, result.stderr.decode("utf-8", "replace"), file=sys.stderr)
            sys.exit(1)
        os.remove(wav_path)
        with open(ogg_path, "rb") as handle:
            header = handle.read(4)
        if header != b"OggS":
            print("not an ogg file:", ogg_path, file=sys.stderr)
            sys.exit(1)
        print("sound", os.path.relpath(ogg_path, ROOT), len(signal) // RATE, "s")


# ----------------------------------------------------------------- Blockbench

# The exact vanilla biped geometry the mod renders, in Blockbench's y-up space.
# from/to in model pixels, origin is the pivot, uv is the skin's top-left corner.
BONES = [
    {
        "name": "head", "uuid": "h", "from": [-4, 24, -4], "to": [4, 32, 4],
        "origin": [0, 24, 0], "uv": [0, 0], "parent": None,
    },
    {
        "name": "body", "uuid": "b", "from": [-4, 12, -2], "to": [4, 24, 2],
        "origin": [0, 24, 0], "uv": [16, 16], "parent": None,
    },
    {
        "name": "right_arm", "uuid": "ra", "from": [-8, 12, -2], "to": [-4, 24, 2],
        "origin": [-5, 22, 0], "uv": [40, 16], "parent": "body",
    },
    {
        "name": "left_arm", "uuid": "la", "from": [4, 12, -2], "to": [8, 24, 2],
        "origin": [5, 22, 0], "uv": [32, 48], "parent": "body",
    },
    {
        "name": "right_leg", "uuid": "rl", "from": [-4, 0, -2], "to": [0, 12, 2],
        "origin": [-1.9, 12, 0], "uv": [0, 16], "parent": None,
    },
    {
        "name": "left_leg", "uuid": "ll", "from": [0, 0, -2], "to": [4, 12, 2],
        "origin": [1.9, 12, 0], "uv": [16, 48], "parent": None,
    },
]


def face_uvs(u0, v0, width, height, depth):
    # Minecraft's cube unwrap, converted for a y-up Blockbench project.
    return {
        "east": [u0, v0 + depth],
        "north": [u0 + depth, v0 + depth],
        "west": [u0 + depth + width, v0 + depth],
        "south": [u0 + depth + width + depth, v0 + depth],
        "up": [u0 + depth, v0],
        "down": [u0 + depth + width, v0],
    }


def build_bbmodel(skins):
    os.makedirs(MODEL_DIR, exist_ok=True)

    elements = []
    outliner = []
    groups = {}

    for bone in BONES:
        width = bone["to"][0] - bone["from"][0]
        height = bone["to"][1] - bone["from"][1]
        depth = bone["to"][2] - bone["from"][2]
        uvs = face_uvs(bone["uv"][0], bone["uv"][1], width, height, depth)
        element = {
            "name": bone["name"],
            "box_uv": False,
            "rescale": False,
            "locked": False,
            "light_emission": 0,
            "render_order": "default",
            "allow_mirror_modeling": True,
            "from": bone["from"],
            "to": bone["to"],
            "origin": bone["origin"],
            "faces": {
                face: {"uv": uvs[face], "texture": 0} for face in
                ("east", "north", "west", "south", "up", "down")
            },
            "type": "cube",
            "uuid": str(uuid.UUID(int=abs(hash(bone["name"])) % (1 << 128))),
        }
        elements.append(element)
        group = {
            "name": bone["name"],
            "origin": bone["origin"],
            "color": 0,
            "uuid": str(uuid.UUID(int=(abs(hash("group" + bone["name"])) % (1 << 128)))),
            "export": True,
            "mirror_uv": False,
            "isOpen": True,
            "locked": False,
            "visibility": True,
            "autouv": 0,
            "children": [element["uuid"]],
        }
        groups[bone["name"]] = group

    root_children = []
    for bone in BONES:
        if bone["parent"] is None:
            root_children.append(groups[bone["name"]])
        else:
            groups[bone["parent"]]["children"].append(groups[bone["name"]])

    textures = []
    for index, (name, image) in enumerate(sorted(skins.items())):
        buffer = io.BytesIO()
        image.save(buffer, format="PNG")
        encoded = base64.b64encode(buffer.getvalue()).decode("ascii")
        textures.append({
            "path": "",
            "name": name + ".png",
            "folder": "entity",
            "namespace": "thesmile",
            "id": str(index),
            "width": 64,
            "height": 64,
            "uv_width": 64,
            "uv_height": 64,
            "particle": False,
            "use_as_default": index == 0,
            "layers_enabled": False,
            "sync_to_project": "",
            "render_mode": "default",
            "render_sides": "auto",
            "frame_time": 1,
            "frame_order_type": "loop",
            "frame_order": "",
            "frame_interpolate": False,
            "visible": True,
            "internal": True,
            "saved": True,
            "uuid": str(uuid.UUID(int=(9000 + index))),
            "relative_path": "entity/" + name + ".png",
            "source": "data:image/png;base64," + encoded,
        })

    project = {
        "meta": {
            "format_version": "4.10",
            "model_format": "modded_entity",
            "box_uv": False,
        },
        "name": "the_smile",
        "model_identifier": "thesmile:smile",
        "visible_box": [1, 1, 0],
        "variable_placeholders": "",
        "variable_placeholder_buttons": [],
        "timeline_setups": [],
        "unhandled_root_fields": {},
        "resolution": {"width": 64, "height": 64},
        "elements": elements,
        "outliner": root_children,
        "textures": textures,
    }

    path = os.path.join(MODEL_DIR, "the_smile.bbmodel")
    with open(path, "w", encoding="utf-8") as handle:
        json.dump(project, handle, indent=2)
    print("model", os.path.relpath(path, ROOT), len(elements), "cubes,", len(textures), "skins")


def main():
    skins = build_skins()
    build_sounds()
    build_bbmodel(skins)


if __name__ == "__main__":
    main()
