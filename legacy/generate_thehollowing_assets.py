#!/usr/bin/env python3
"""
Generates every texture and sound effect used by The Hollowing, from scratch.

Nothing here is downloaded or sampled from anyone else's work: textures are drawn
procedurally with Pillow, sounds are synthesised sample-by-sample in pure Python and
encoded to Ogg Vorbis with ffmpeg (which Minecraft requires).

    python3 tools/generate_assets.py

Textures  -> src/main/resources/assets/thehollowing/textures/
Sounds    -> src/main/resources/assets/thehollowing/sounds/
"""
import math
import os
import random
import shutil
import subprocess
import tempfile
import wave

SR = 44100
ROOT = os.path.join("src", "main", "resources", "assets", "thehollowing")
TEX = os.path.join(ROOT, "textures")
SFX = os.path.join(ROOT, "sounds")
FFMPEG = os.environ.get("FFMPEG", "ffmpeg")


# ----------------------------------------------------------------- filters
class Filter:
    """Cheap one-pole low pass, then high pass, in that order."""

    def __init__(self, low=None, high=None):
        self.al = math.exp(-2 * math.pi * low / SR) if low else None
        self.ah = math.exp(-2 * math.pi * high / SR) if high else None
        self.lz = 0.0
        self.hz = 0.0

    def __call__(self, x):
        if self.al is not None:
            self.lz = (1 - self.al) * x + self.al * self.lz
            x = self.lz
        if self.ah is not None:
            self.hz = (1 - self.ah) * x + self.ah * self.hz
            x = x - self.hz
        return x


def env_burst(i, start, length, amp, sharp=1.5, n=None):
    if i < start or (n is not None and i >= n):
        return 0.0
    u = (i - start) / float(length)
    if u <= 0.0 or u >= 1.0:
        return 0.0
    return amp * (math.sin(math.pi * u) ** sharp)


def normalise(sig, peak=0.92):
    top = max(1e-9, max(abs(v) for v in sig))
    return [v / top * peak for v in sig]


def fade(sig, fade_in=0.01, fade_out=0.05):
    n = len(sig)
    fi = max(1, int(fade_in * SR))
    fo = max(1, int(fade_out * SR))
    for i in range(min(fi, n)):
        sig[i] *= i / fi
    for i in range(min(fo, n)):
        sig[n - 1 - i] *= i / fo
    return sig


# ------------------------------------------------------------------ sounds
def whisper(seed, duration=2.4, syllables=5):
    rng = random.Random(seed)
    n = int(SR * duration)
    breath = Filter(low=3600, high=650)
    sig = [0.0] * n
    starts = sorted(rng.uniform(0.0, duration * 0.82) for _ in range(syllables))
    for start in starts:
        length = rng.uniform(0.07, 0.2)
        amp = rng.uniform(0.35, 1.0)
        tone = rng.uniform(180, 420)
        s = int(start * SR)
        e = min(n, int((start + length) * SR))
        phase = 0.0
        for i in range(s, e):
            u = (i - s) / float(max(1, e - s))
            e_ = (math.sin(math.pi * u) ** 1.6) * amp
            phase += 2 * math.pi * tone / SR
            voiced = 0.18 * math.sin(phase) + 0.1 * math.sin(phase * 2.01)
            sig[i] += (breath(rng.uniform(-1, 1)) * 0.9 + voiced) * e_
    return fade(normalise(sig, 0.55), 0.02, 0.25)


def heartbeat():
    duration = 1.15
    n = int(SR * duration)
    sig = [0.0] * n
    click = Filter(low=2200, high=180)

    def thump(t0, amp, f0, f1, length):
        s = int(t0 * SR)
        e = min(n, int((t0 + length) * SR))
        phase = 0.0
        for i in range(s, e):
            u = (i - s) / float(max(1, e - s))
            phase += 2 * math.pi * (f0 + (f1 - f0) * u) / SR
            body = math.sin(phase) * math.exp(-5.5 * u)
            transient = click(random.uniform(-1, 1)) * math.exp(-38 * u) * 0.5
            sig[i] += amp * (body + transient)

    thump(0.0, 1.0, 78, 36, 0.3)
    thump(0.27, 0.62, 66, 30, 0.26)
    return fade(normalise(sig), 0.005, 0.15)


def sting():
    duration = 3.0
    n = int(SR * duration)
    sig = [0.0] * n
    air = Filter(low=9000, high=1200)

    for freq, amp in ((935.0, 0.55), (1246.0, 0.42), (1661.0, 0.3), (2482.0, 0.2)):
        phase = 0.0
        for i in range(n):
            t = i / SR
            u = t / duration
            vib = 1.0 + 0.004 * math.sin(2 * math.pi * 6.7 * t)
            phase += 2 * math.pi * freq * vib / SR
            sig[i] += amp * math.sin(phase) * math.exp(-2.6 * u) * (1.0 - math.exp(-260.0 * t))

    for i in range(n):
        t = i / SR
        u = t / duration
        sig[i] += air(random.uniform(-1, 1)) * math.exp(-16 * u) * 0.7

    # sub boom under the whole hit
    phase = 0.0
    for i in range(n):
        u = i / float(n)
        phase += 2 * math.pi * (58 - 22 * u) / SR
        sig[i] += math.sin(phase) * math.exp(-3.5 * u) * 0.9

    # simple feedback delay as a cheap reverb tail
    for delay_ms in (97, 131, 173):
        d = int(SR * delay_ms / 1000.0)
        for i in range(d, n):
            sig[i] += sig[i - d] * 0.32

    return fade(normalise(sig), 0.002, 0.6)


def ambience(duration=14.0):
    n = int(SR * duration)
    sig = [0.0] * n
    wind = Filter(low=900, high=120)
    phases = [0.0] * 6
    freqs = [43.65, 44.32, 65.4, 87.3, 130.8, 174.6]
    amps = [1.0, 0.85, 0.5, 0.35, 0.22, 0.12]

    for i in range(n):
        t = i / SR
        u = t / duration
        swell = 0.55 + 0.45 * math.sin(2 * math.pi * 0.06 * t)
        value = 0.0
        for k in range(len(freqs)):
            phases[k] += 2 * math.pi * freqs[k] / SR
            value += amps[k] * math.sin(phases[k] + 0.4 * math.sin(2 * math.pi * 0.03 * t + k))
        value *= 0.22 * swell
        value += wind(random.uniform(-1, 1)) * 0.16 * (0.6 + 0.4 * math.sin(2 * math.pi * 0.09 * t))
        # distant high shimmer, rare
        if random.random() < 0.00035:
            value += 0.12
        sig[i] = value

    return fade(normalise(sig, 0.6), 1.5, 2.0)


def presence(duration=2.8):
    n = int(SR * duration)
    sig = [0.0] * n
    breath = Filter(low=1500, high=150)
    for i in range(n):
        t = i / SR
        u = t / duration
        attack = (u / 0.45) if u < 0.45 else math.exp(-(u - 0.45) * 3.4)
        sig[i] = breath(random.uniform(-1, 1)) * attack * 0.9
        sig[i] += math.sin(2 * math.pi * 52 * t) * attack * 0.25
    return fade(normalise(sig, 0.7), 0.05, 0.4)


def creak(duration=1.6):
    n = int(SR * duration)
    sig = [0.0] * n
    phase = 0.0
    grit = Filter(low=2600, high=300)
    for i in range(n):
        t = i / SR
        u = t / duration
        freq = 110 + 210 * u + 18 * math.sin(2 * math.pi * 9 * t)
        phase += 2 * math.pi * freq / SR
        wobble = 0.5 + 0.5 * math.sin(2 * math.pi * 3.1 * t)
        sig[i] = math.sin(phase) * wobble * math.exp(-1.6 * u) * 0.8
        sig[i] += grit(random.uniform(-1, 1)) * math.exp(-9 * u) * 0.35
    return fade(normalise(sig, 0.65), 0.01, 0.3)


def step(duration=0.32):
    n = int(SR * duration)
    sig = [0.0] * n
    thud = Filter(low=420, high=40)
    phase = 0.0
    for i in range(n):
        u = i / float(n)
        phase += 2 * math.pi * (95 - 55 * u) / SR
        sig[i] = math.sin(phase) * math.exp(-9 * u) * 0.8
        sig[i] += thud(random.uniform(-1, 1)) * math.exp(-26 * u) * 0.6
    return fade(normalise(sig, 0.8), 0.002, 0.1)


def snuff(duration=0.7):
    n = int(SR * duration)
    sig = [0.0] * n
    puff = Filter(low=5200, high=420)
    for i in range(n):
        u = i / float(n)
        sig[i] = puff(random.uniform(-1, 1)) * math.exp(-5.5 * u)
    return fade(normalise(sig, 0.7), 0.003, 0.2)


def write_ogg(name, samples, quality=5):
    os.makedirs(SFX, exist_ok=True)
    tmp = os.path.join(tempfile.gettempdir(), name + ".wav")
    with wave.open(tmp, "wb") as fh:
        fh.setnchannels(1)
        fh.setsampwidth(2)
        fh.setframerate(SR)
        frames = bytearray()
        for value in samples:
            v = int(max(-1.0, min(1.0, value)) * 32000)
            frames += int(v).to_bytes(2, "little", signed=True)
        fh.writeframes(bytes(frames))

    out = os.path.join(SFX, name + ".ogg")
    subprocess.run([FFMPEG, "-y", "-loglevel", "error", "-i", tmp,
                    "-c:a", "libvorbis", "-q:a", str(quality), out], check=True)
    os.remove(tmp)
    print("  sound  ", out, "(%.1f KB)" % (os.path.getsize(out) / 1024.0))


# ---------------------------------------------------------------- textures
def textures():
    from PIL import Image, ImageDraw, ImageFilter

    rng = random.Random(20261201)
    os.makedirs(os.path.join(TEX, "entity"), exist_ok=True)
    os.makedirs(os.path.join(TEX, "item"), exist_ok=True)
    os.makedirs(os.path.join(TEX, "block"), exist_ok=True)

    # --- the Hollowed's skin: void black with vertical grave-light streaks ---
    skin = Image.new("RGBA", (64, 64), (7, 7, 10, 255))
    px = skin.load()
    for y in range(64):
        for x in range(64):
            n = rng.randint(-3, 3)
            px[x, y] = (max(0, 7 + n), max(0, 7 + n), max(0, 11 + n), 255)

    draw = ImageDraw.Draw(skin)
    for _ in range(90):
        x = rng.randint(0, 63)
        y = rng.randint(0, 63)
        length = rng.randint(2, 7)
        shade = rng.randint(18, 42)
        draw.line([(x, y), (x, min(63, y + length))], fill=(shade, shade, shade + 6, 255))

    # pale ribs, and a face region that is only slightly less dark
    for y in range(20, 34, 3):
        draw.line([(22, y), (41, y)], fill=(30, 30, 34, 255))
    draw.rectangle([24, 2, 39, 9], fill=(12, 12, 15, 255))
    draw.line([(27, 6), (30, 8)], fill=(120, 116, 104, 255))
    draw.line([(33, 8), (36, 6)], fill=(120, 116, 104, 255))
    skin.save(os.path.join(TEX, "entity", "hollowed.png"))
    print("  texture textures/entity/hollowed.png")

    # --- candle block texture (unlit / lit) ---
    def candle_texture(lit):
        img = Image.new("RGBA", (16, 16), (11, 10, 12, 255))
        d = ImageDraw.Draw(img)
        d.rectangle([6, 3, 9, 15], fill=(26, 22, 26, 255))
        d.rectangle([6, 3, 9, 4], fill=(38, 33, 38, 255))
        for _ in range(24):
            x = rng.randint(6, 9)
            y = rng.randint(5, 15)
            c = rng.randint(18, 34)
            d.point((x, y), fill=(c, c - 2, c + 2, 255))
        d.point((7, 2), fill=(20, 18, 20, 255))
        d.point((8, 1), fill=(28, 25, 28, 255))
        if lit:
            d.point((7, 1), fill=(210, 170, 120, 255))
            d.point((8, 1), fill=(245, 210, 150, 255))
            d.point((8, 0), fill=(255, 236, 190, 255))
        return img

    candle_texture(False).save(os.path.join(TEX, "block", "warding_candle.png"))
    candle_texture(True).save(os.path.join(TEX, "block", "warding_candle_lit.png"))
    print("  texture textures/block/warding_candle*.png")

    # --- flame texture for the lit candle element ---
    flame = Image.new("RGBA", (8, 8), (0, 0, 0, 0))
    fd = ImageDraw.Draw(flame)
    fd.ellipse([2, 1, 5, 6], fill=(255, 214, 150, 255))
    fd.ellipse([3, 2, 4, 4], fill=(255, 250, 235, 255))
    fd.point((3, 6), fill=(190, 150, 120, 220))
    flame.save(os.path.join(TEX, "block", "warding_candle_flame.png"))
    print("  texture textures/block/warding_candle_flame.png")

    # --- candle item sprite ---
    item = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(item)
    d.rectangle([7, 8, 8, 14], fill=(30, 26, 30, 255))
    d.rectangle([7, 8, 8, 9], fill=(44, 38, 44, 255))
    d.point((7, 6), fill=(58, 52, 58, 255))
    d.point((8, 5), fill=(255, 214, 150, 255))
    d.point((7, 4), fill=(255, 238, 195, 255))
    d.point((8, 7), fill=(255, 180, 120, 255))
    item.save(os.path.join(TEX, "item", "warding_candle.png"))
    print("  texture textures/item/warding_candle.png")

    # --- hollow lantern item sprite ---
    lantern = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(lantern)
    d.rectangle([4, 5, 11, 13], fill=(24, 22, 27, 255))
    d.rectangle([5, 6, 10, 12], fill=(9, 9, 12, 255))
    d.rectangle([6, 8, 9, 11], fill=(86, 96, 116, 255))
    d.rectangle([7, 8, 8, 10], fill=(160, 176, 200, 255))
    d.rectangle([5, 2, 10, 3], fill=(38, 35, 42, 255))
    d.line([(7, 3), (7, 5)], fill=(38, 35, 42, 255))
    d.line([(8, 3), (8, 5)], fill=(38, 35, 42, 255))
    d.rectangle([4, 14, 11, 14], fill=(30, 28, 34, 255))
    lantern.save(os.path.join(TEX, "item", "hollow_lantern.png"))
    print("  texture textures/item/hollow_lantern.png")

    # --- mod icon ---
    icon = Image.new("RGBA", (128, 128), (6, 6, 9, 255))
    idraw = ImageDraw.Draw(icon)
    for _ in range(5000):
        x = rng.randint(0, 127)
        y = rng.randint(0, 127)
        c = rng.randint(6, 26)
        idraw.point((x, y), fill=(c, c, c + 4, 255))
    # tall thin silhouette
    idraw.polygon([(58, 20), (70, 20), (72, 44), (78, 118), (66, 118), (64, 60),
                   (58, 118), (46, 118), (52, 44)], fill=(2, 2, 4, 255))
    idraw.ellipse([56, 8, 72, 26], fill=(2, 2, 4, 255))
    idraw.line([(61, 17), (64, 19)], fill=(150, 146, 132, 255))
    idraw.line([(67, 19), (70, 17)], fill=(150, 146, 132, 255))
    icon = icon.filter(ImageFilter.GaussianBlur(0.4))
    icon.save(os.path.join(ROOT, "icon.png"))
    print("  texture icon.png")


def main():
    print("textures")
    textures()
    print("sounds (ffmpeg:", shutil.which(FFMPEG) or "NOT FOUND", ")")
    write_ogg("whisper1", whisper(11, 2.4, 5))
    write_ogg("whisper2", whisper(22, 2.8, 6))
    write_ogg("whisper3", whisper(33, 2.0, 4))
    write_ogg("heartbeat", heartbeat())
    write_ogg("sting", sting())
    write_ogg("ambience", ambience(), quality=4)
    write_ogg("presence", presence())
    write_ogg("freeze", creak())
    write_ogg("step", step())
    write_ogg("candle_snuff", snuff())
    print("done")


if __name__ == "__main__":
    main()
