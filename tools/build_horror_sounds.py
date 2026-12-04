#!/usr/bin/env python3
"""
Synthesises every sound in THE SMILE from nothing: no samples, no recordings,
no third-party audio. Everything is built from noise, oscillators, filters,
envelopes and a synthetic convolution reverb, then encoded to mono Ogg Vorbis
(mono is required for Minecraft's positional 3D audio).

    python3 tools/build_horror_sounds.py        (needs numpy, scipy, ffmpeg)

The output is deterministic: the same seed always produces the same files.
"""
import os
import subprocess
import tempfile
import wave

import numpy as np
from scipy.signal import butter, sosfilt, sosfilt_zi, fftconvolve

SR = 44100
OUT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources",
                   "assets", "thesmile", "sounds")
FFMPEG = os.environ.get("FFMPEG", "ffmpeg")
rng = np.random.default_rng(20261204)


# ------------------------------------------------------------------ helpers

def n(seconds):
    return max(1, int(seconds * SR))


def tt(seconds):
    return np.arange(n(seconds)) / SR


def white(seconds):
    return rng.standard_normal(n(seconds))


def pink(seconds):
    x = white(seconds)
    f = np.fft.rfft(x)
    freqs = np.fft.rfftfreq(len(x), 1 / SR)
    freqs[0] = 1
    f /= np.sqrt(freqs)
    y = np.fft.irfft(f, len(x))
    return y / (np.max(np.abs(y)) + 1e-9)


def brown(seconds):
    y = np.cumsum(white(seconds))
    y = hp(y, 20)
    return y / (np.max(np.abs(y)) + 1e-9)


def _sos(kind, f, order=2):
    nyq = SR / 2
    if kind == "band":
        lo, hi = f
        lo = max(10, min(lo, nyq * 0.95))
        hi = max(lo * 1.05, min(hi, nyq * 0.98))
        return butter(order, [lo, hi], "band", fs=SR, output="sos")
    return butter(order, max(10, min(f, nyq * 0.98)), kind, fs=SR, output="sos")


def bp(x, lo, hi, order=2):
    return sosfilt(_sos("band", (lo, hi), order), x)


def lp(x, f, order=2):
    return sosfilt(_sos("low", f, order), x)


def hp(x, f, order=2):
    return sosfilt(_sos("high", f, order), x)


def sweep_bp(x, centre_fn, q=4.0, block=512):
    """A band-pass whose centre frequency follows centre_fn(t in 0..1)."""
    out = np.zeros_like(x)
    zi = None
    total = len(x)
    for start in range(0, total, block):
        seg = x[start:start + block]
        c = centre_fn(start / total)
        bw = c / q
        sos = _sos("band", (c - bw / 2, c + bw / 2), 2)
        if zi is None:
            zi = sosfilt_zi(sos) * 0
        y, zi = sosfilt(sos, seg, zi=zi)
        out[start:start + block] = y
    return out


def env(length, attack, release, sustain=1.0, curve=2.0):
    e = np.ones(length) * sustain
    a = min(length, n(attack))
    r = min(length - a, n(release))
    if a > 0:
        e[:a] = np.linspace(0, 1, a) ** curve * sustain
    if r > 0:
        e[length - r:] = np.linspace(1, 0, r) ** curve * sustain
    return e


def decay(length, tau):
    return np.exp(-np.arange(length) / (tau * SR))


def reverb(x, seconds=2.0, wet=0.35, damp=3000.0, predelay=0.012):
    ir_len = n(seconds)
    ir = rng.standard_normal(ir_len) * np.exp(-np.arange(ir_len) / (seconds / 6.9 * SR))
    ir = lp(ir, damp)
    ir = np.concatenate([np.zeros(n(predelay)), ir])
    ir /= np.sqrt(np.sum(ir ** 2)) + 1e-9
    tail = fftconvolve(x, ir)[: len(x) + ir_len]
    dry = np.concatenate([x, np.zeros(len(tail) - len(x))])
    return dry * (1 - wet) + tail * wet


def place(track, sound, at):
    i = n(at) if at > 0 else 0
    end = min(len(track), i + len(sound))
    if end > i:
        track[i:end] += sound[: end - i]
    return track


def mix(*parts):
    """Sum arrays of different lengths, padding the shorter ones with silence."""
    length = max(len(p) for p in parts)
    out = np.zeros(length)
    for p in parts:
        out[: len(p)] += p
    return out


def fade(x, fin=0.005, fout=0.02):
    x = x.copy()
    a, b = min(len(x), n(fin)), min(len(x), n(fout))
    if a:
        x[:a] *= np.linspace(0, 1, a)
    if b:
        x[-b:] *= np.linspace(1, 0, b)
    return x


def norm(x, peak=0.9):
    m = np.max(np.abs(x)) + 1e-9
    return x / m * peak


def sine(freq, seconds, phase=0.0):
    t = tt(seconds)
    if callable(freq):
        f = freq(t / max(t[-1], 1e-9))
        return np.sin(2 * np.pi * np.cumsum(f) / SR + phase)
    return np.sin(2 * np.pi * freq * t + phase)


def saw(freq, seconds):
    t = tt(seconds)
    f = freq(t / max(t[-1], 1e-9)) if callable(freq) else np.full(len(t), freq)
    ph = np.cumsum(f) / SR
    return 2 * (ph - np.floor(ph + 0.5))


def save(name, x, peak=0.85, rev=None):
    if rev:
        x = reverb(x, **rev)
    x = fade(norm(x, peak), 0.003, 0.03)
    os.makedirs(OUT, exist_ok=True)
    pcm = (np.clip(x, -1, 1) * 32767).astype(np.int16)
    with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as tmp:
        path = tmp.name
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(pcm.tobytes())
    target = os.path.join(OUT, name + ".ogg")
    os.makedirs(os.path.dirname(target), exist_ok=True)
    subprocess.run([FFMPEG, "-y", "-loglevel", "error", "-i", path, "-ac", "1",
                    "-c:a", "libvorbis", "-q:a", "3", target], check=True)
    os.remove(path)
    print(f"  {name:28s} {len(x) / SR:5.2f}s")


# ------------------------------------------------------------ voice pieces

VOWELS = {
    "a": (750, 1150, 2500), "e": (450, 1900, 2600), "i": (300, 2250, 3000),
    "o": (480, 850, 2400), "u": (330, 800, 2300), "eh": (580, 1600, 2500),
}


def whisper(seconds, rate=4.0, bright=1.0, breathy=1.0):
    """Unintelligible whispered speech: formant-filtered noise syllables."""
    track = np.zeros(n(seconds))
    t = 0.05
    while t < seconds - 0.15:
        syl = rng.uniform(0.09, 0.26) * (4.0 / rate)
        v = VOWELS[rng.choice(list(VOWELS))]
        src = white(syl)
        body = sum(bp(src, f * 0.82, f * 1.18, 2) * w for f, w in zip(v, (1.0, 0.75, 0.4)))
        e = env(len(src), syl * 0.3, syl * 0.5, 1.0, 1.5)
        s = body * e
        # A consonant: a short hiss or a stop at the front of most syllables.
        if rng.random() < 0.75:
            cons = hp(white(0.05), rng.choice([2500, 3500, 5000])) * env(n(0.05), 0.005, 0.04)
            s[: len(cons)] += cons * 0.14 * bright
        track = place(track, s * rng.uniform(0.5, 1.0), t)
        t += syl + (rng.uniform(0.02, 0.09) if rng.random() < 0.8 else rng.uniform(0.25, 0.5))
    track += bp(white(seconds), 1500, 6000) * 0.006 * breathy
    return track


def heartbeat(beats, bpm, strength=1.0):
    gap = 60.0 / bpm
    track = np.zeros(n(beats * gap + 0.6))
    for b in range(beats):
        for off, amp in ((0.0, 1.0), (0.17, 0.7)):
            th = sine(lambda u: 58 - 18 * u, 0.16) * decay(n(0.16), 0.045)
            track = place(track, th * amp * strength, b * gap + off)
    return lp(track, 180)


def step(weight, bright, crunch):
    th = sine(lambda u: (90 if weight > 0.5 else 140) - 40 * u, 0.12) * decay(n(0.12), 0.03) * weight
    gr = bp(white(0.14), 400 * bright, 2500 * bright) * decay(n(0.14), 0.035) * crunch
    grains = np.zeros(n(0.14))
    for _ in range(rng.integers(3, 8)):
        g = bp(white(0.012), 1500, 5000) * decay(n(0.012), 0.003)
        grains = place(grains, g * rng.uniform(0.2, 0.6) * crunch, rng.uniform(0, 0.1))
    return mix(th, gr, grains)


# ------------------------------------------------------------ the sounds

def ambience():
    print("ambience")
    for i in range(3):
        w = whisper(5.0, rate=3.2, bright=0.6) * env(n(5.0), 1.5, 2.0, 1, 1.2)
        save(f"amb/whisper_far_{i}", lp(w, 2600), 0.5, dict(seconds=3.5, wet=0.75, damp=1800))
    for i in range(3):
        d = 7.0
        src = pink(d)
        bands = [(150, 500), (300, 900), (600, 1600)]
        out = np.zeros(n(d))
        for k, (lo, hi) in enumerate(bands):
            lfo = 0.5 + 0.5 * np.sin(2 * np.pi * rng.uniform(0.05, 0.2) * tt(d) + rng.uniform(0, 6))
            out += bp(src, lo, hi) * lfo ** 2
        save(f"amb/wind_{i}", out * env(n(d), 2.0, 2.5, 1, 1.0), 0.55)
    for i in range(3):
        d = 8.0
        rumble = lp(brown(d), 120) * 0.8
        out = rumble * env(n(d), 2.5, 3.0, 1, 1)
        for _ in range(rng.integers(2, 5)):
            drip = sine(rng.uniform(900, 1700), 0.08) * decay(n(0.08), 0.015)
            out = place(out, drip * 0.25, rng.uniform(0.5, d - 1))
        knock = sine(lambda u: 110 - 50 * u, 0.25) * decay(n(0.25), 0.05)
        out = place(out, knock * 0.5, rng.uniform(2, d - 2))
        save(f"amb/cave_{i}", out, 0.6, dict(seconds=4.0, wet=0.6, damp=1500))
    for i in range(2):
        d = 10.0
        f0 = (41.2, 46.25)[i]
        out = np.zeros(n(d))
        for mult, amp in ((1, 1), (1.004, 0.8), (1.498, 0.45), (2.01, 0.3), (2.997, 0.12)):
            lfo = 0.6 + 0.4 * np.sin(2 * np.pi * rng.uniform(0.03, 0.12) * tt(d) + rng.uniform(0, 6))
            out += sine(f0 * mult, d) * amp * lfo
        out += lp(brown(d), 200) * 0.3
        save(f"amb/drone_{i}", out * env(n(d), 3.0, 3.5, 1, 1), 0.6)
    # Distant noises that could be anything.
    d = 4.0
    boom = mix(sine(lambda u: 55 - 25 * u, 1.5) * decay(n(1.5), 0.4), lp(white(1.5), 300) * decay(n(1.5), 0.2))
    save("amb/distant_0", lp(np.concatenate([boom, np.zeros(n(2.5))]), 700), 0.6,
         dict(seconds=4.0, wet=0.7, damp=900))
    groan = saw(lambda u: 70 + 25 * np.sin(u * 7) - 20 * u, 3.0)
    groan = bp(groan, 150, 900) * env(n(3.0), 0.8, 1.6, 1, 1)
    save("amb/distant_1", lp(groan, 1200), 0.5, dict(seconds=4.5, wet=0.75, damp=1000))
    moan = sweep_bp(white(3.5), lambda u: 500 + 250 * np.sin(u * 3.1), 6) * env(n(3.5), 1.0, 1.8, 1, 1)
    moan += sine(lambda u: 196 - 30 * u, 3.5) * 0.08 * env(n(3.5), 1.0, 1.8)
    save("amb/distant_2", lp(moan, 1500), 0.45, dict(seconds=5.0, wet=0.8, damp=900))
    # Rare distortions: a tape-stop and a crushed swell.
    stop = saw(lambda u: 220 * (1 - u) ** 2 + 30, 1.6)
    stop = lp(stop, 1800) * env(n(1.6), 0.02, 0.4)
    save("amb/distortion_0", stop, 0.45)
    sw = white(2.0)[::-1] * np.linspace(0, 1, n(2.0)) ** 3
    crushed = np.round(lp(sw, 3000) * 6) / 6
    save("amb/distortion_1", crushed, 0.35, dict(seconds=1.2, wet=0.4))


def black():
    print("black smile")
    for i in range(4):
        save(f"black/step_{i}", step(0.9, 0.7, 0.55), 0.7)
    for i in range(3):
        d = 3.6
        out = np.zeros(n(d))
        inh = bp(white(1.3), 350, 1500) * env(n(1.3), 0.9, 0.3, 1, 1.5)
        exh = bp(white(1.7), 180, 1100) * env(n(1.7), 0.15, 1.3, 1, 1.2)
        fry = lp(saw(rng.uniform(48, 62), 1.7), 300) * env(n(1.7), 0.2, 1.2) * 0.25
        out = place(out, inh * 0.6, 0.1)
        out = place(out, exh + fry, 1.5 + rng.uniform(0, 0.2))
        save(f"black/breath_{i}", out, 0.55, dict(seconds=0.8, wet=0.25))
    for i in range(3):
        # Vocal fry through an "o" shape: a low, wet clicking hum.
        d = 1.8
        clicks = np.zeros(n(d))
        t = 0.0
        while t < d - 0.05:
            clicks = place(clicks, np.array([1.0, -0.6, 0.3]), t)
            t += 1.0 / rng.uniform(9, 16)
        v = VOWELS["o"]
        voice = sum(bp(clicks, f * 0.85, f * 1.15) * w for f, w in zip(v, (1, 0.6, 0.2)))
        save(f"black/vocal_{i}", voice * env(n(d), 0.2, 0.7), 0.6, dict(seconds=2.0, wet=0.45, damp=1600))
    for i in range(3):
        d = 2.2
        stab = sum(sine(f, d) * a for f, a in ((55, 1), (58.3, 0.8), (110.5, 0.4)))
        stab *= decay(n(d), 0.5) * env(n(d), 0.01, 0.6)
        burst = whisper(0.7, rate=6, bright=1.3)
        out = place(stab, burst * 0.7, 0.05)
        save(f"black/warn_{i}", out, 0.75, dict(seconds=1.8, wet=0.4))
    for i in range(2):
        d = 1.3
        ash = sweep_bp(white(d), lambda u: 3500 * (1 - u) + 250, 3) * env(n(d), 0.02, 0.9, 1, 1.3)
        low = sine(lambda u: 70 - 30 * u, d) * decay(n(d), 0.3) * 0.5
        save(f"black/vanish_{i}", mix(ash, low), 0.6, dict(seconds=1.5, wet=0.35))
        save(f"black/appear_{i}", mix(ash, low)[::-1], 0.5, dict(seconds=1.2, wet=0.3))
    for i in range(3):
        d = 2.5
        out = np.zeros(n(d))
        t = 0.1
        while t < d - 0.4:
            sl = rng.uniform(0.18, 0.35)
            am = np.abs(lp(white(sl), rng.uniform(30, 60)))
            stroke = bp(white(sl), 1800, 6500) * am * env(n(sl), 0.03, 0.08)
            out = place(out, stroke * 6, t)
            t += sl + rng.uniform(0.05, 0.3)
        save(f"black/scratch_{i}", out, 0.55, dict(seconds=0.7, wet=0.2))
    for i in range(2):
        d = 2.8
        body = lp(brown(d), 450) * (0.6 + 0.4 * np.sin(2 * np.pi * 1.3 * tt(d)))
        crackle = np.zeros(n(d))
        for _ in range(60):
            crackle = place(crackle, bp(white(0.01), 800, 3000) * decay(n(0.01), 0.003), rng.uniform(0, d))
        save(f"black/drag_{i}", (body + crackle * 0.4) * env(n(d), 0.4, 0.6), 0.55, dict(seconds=0.9, wet=0.3))
    for i in range(2):
        out = np.zeros(n(1.6))
        for k in range(3):
            th = (sine(lambda u: 140 - 40 * u, 0.12) + 0.4 * sine(340, 0.12)) * decay(n(0.12), 0.025)
            th = mix(th, bp(white(0.02), 1000, 4000) * decay(n(0.02), 0.004) * 0.6)
            out = place(out, th * (1.0 if k < 2 else 0.8), 0.1 + k * rng.uniform(0.22, 0.3))
        save(f"black/knock_{i}", out, 0.8, dict(seconds=0.6, wet=0.25, damp=2500))


def white_smile():
    print("white smile")
    for i in range(4):
        s = mix(step(0.25, 1.5, 0.35), hp(white(0.14), 4000) * decay(n(0.14), 0.05) * 0.2)
        save(f"white/step_{i}", s, 0.5)
    for i in range(4):
        save(f"white/whisper_{i}", whisper(2.4, rate=4.5, bright=1.2) * env(n(2.4), 0.15, 0.4), 0.6,
             dict(seconds=0.9, wet=0.25, damp=5000))
    for i in range(2):
        d = 3.4
        out = np.zeros(n(d))
        out = place(out, bp(white(1.2), 900, 4000) * env(n(1.2), 0.7, 0.4, 1, 1.4) * 0.5, 0.1)
        out = place(out, bp(white(1.5), 700, 3500) * env(n(1.5), 0.2, 1.1, 1, 1.2) * 0.6, 1.6)
        save(f"white/breath_{i}", out, 0.45, dict(seconds=0.6, wet=0.2))
    notes = [(329.6, 0.55), (392.0, 0.45), (440.0, 0.7), (392.0, 0.45), (329.6, 0.6), (293.7, 0.9)]
    for i in range(2):
        mel = notes if i == 0 else notes[::-1]
        out = np.zeros(n(sum(d for _, d in mel) + 1.0))
        t = 0.1
        for f, d in mel:
            vib = lambda u, f=f: f * (1 + 0.006 * np.sin(2 * np.pi * 5.2 * u * d))
            tone = sine(vib, d) + 0.25 * sine(lambda u, f=f: 2 * vib(u), d) + 0.08 * sine(lambda u: 3 * vib(u), d)
            tone *= env(n(d), 0.08, 0.2, 1, 1.2)
            out = place(out, tone + bp(white(d), 1500, 4000) * 0.05, t)
            t += d * 0.92
        save(f"white/hum_{i}", lp(out, 2500), 0.45, dict(seconds=1.8, wet=0.4, damp=3500))
    for i in range(2):
        d = 1.4
        shimmer = sum(sine(f, d) * (0.5 + 0.5 * np.sin(2 * np.pi * rng.uniform(9, 17) * tt(d)))
                      for f in rng.uniform(2500, 6200, 5)) / 5
        swell = hp(white(d), 2000) * 0.25
        x = (shimmer + swell) * np.linspace(0, 1, n(d)) ** 2
        save(f"white/appear_{i}", x, 0.45, dict(seconds=1.6, wet=0.5, damp=6000))
        save(f"white/vanish_{i}", mix(x[::-1], bp(white(d), 600, 2500) * decay(n(d), 0.25) * 0.4), 0.5,
             dict(seconds=1.6, wet=0.5, damp=6000))
    for i in range(2):
        d = 1.8
        out = np.zeros(n(d))
        t = 0.05
        for k in range(rng.integers(4, 7)):
            ln = rng.uniform(0.08, 0.14)
            v = VOWELS["a"]
            src = white(ln) + 0.3 * saw(220 - k * 12, ln)
            h = sum(bp(src, f * 0.9, f * 1.1) * w for f, w in zip(v, (1, 0.7, 0.3)))
            out = place(out, h * env(n(ln), 0.01, 0.07) * (1 - k * 0.1), t)
            t += ln + rng.uniform(0.05, 0.1)
        save(f"white/laugh_{i}", out, 0.55, dict(seconds=1.0, wet=0.3))
    d = 1.1
    shriek = saw(lambda u: 1400 * (1 - u) ** 1.5 + 160, d)
    shriek = np.tanh(3 * bp(shriek, 300, 4000)) + bp(white(d), 1000, 6000) * 0.4
    save("white/shriek", shriek * env(n(d), 0.01, 0.5), 0.8, dict(seconds=1.4, wet=0.35))
    for i in range(2):
        w = whisper(1.6, rate=5, bright=1.5) * env(n(1.6), 0.05, 0.3)
        thump = sine(lambda u: 60 - 20 * u, 0.3) * decay(n(0.3), 0.07) * 0.6
        save(f"white/close_{i}", place(w, thump, 0.02), 0.75, dict(seconds=0.25, wet=0.1, damp=7000))


def world():
    print("world")
    for i in range(2):
        d = 1.8
        pulses = np.zeros(n(d))
        t = 0.0
        while t < d - 0.02:
            rate = 30 + 60 * abs(np.sin(t * 2.2 + i))
            pulses = place(pulses, np.array([1.0, -0.5]), t)
            t += 1.0 / rate
        creak = sum(bp(pulses, f * 0.92, f * 1.08) * w for f, w in ((420, 1), (950, 0.7), (1750, 0.3)))
        save(f"world/door_creak_{i}", creak * env(n(d), 0.1, 0.4), 0.6, dict(seconds=0.8, wet=0.3))
    for i in range(2):
        d = 0.9
        scrape = bp(brown(d) + white(d) * 0.2, 200, 1400) * env(n(d), 0.05, 0.3)
        thud = sine(lambda u: 90 - 30 * u, 0.2) * decay(n(0.2), 0.05)
        save(f"world/object_move_{i}", place(scrape, thud, d - 0.25), 0.6, dict(seconds=0.6, wet=0.3))
    tap = mix(sine(lambda u: 300 - 80 * u, 0.1) * decay(n(0.1), 0.02), bp(white(0.03), 1200, 4000) * decay(n(0.03), 0.006))
    out = place(np.zeros(n(1.4)), tap, 0.05)
    out = place(out, tap * 0.7, 0.22)
    out = place(out, whisper(0.9, rate=5) * 0.25, 0.4)
    save("world/sign_appear", out, 0.55, dict(seconds=0.9, wet=0.35))
    for i in range(2):
        d = 3.0
        boom = sine(lambda u: 48 - 20 * u, d) * decay(n(d), 0.6) + lp(white(d), 250) * decay(n(d), 0.25)
        save(f"world/impact_far_{i}", lp(boom, 600), 0.7, dict(seconds=4.0, wet=0.6, damp=800))
    for i in range(3):
        out = np.zeros(n(2.2))
        t = 0.1
        for _ in range(3):
            hit = mix(bp(white(0.05), 1500, 6000) * decay(n(0.05), 0.01), sine(rng.uniform(1800, 2600), 0.15) * decay(n(0.15), 0.03) * 0.4)
            out = place(out, hit, t)
            t += rng.uniform(0.45, 0.65)
        save(f"world/dig_far_{i}", lp(out, 2200), 0.55, dict(seconds=1.5, wet=0.55, damp=1500))


def ritual():
    print("ritual")
    d = 12.0
    t = tt(d)
    u = t / d
    f0 = 40 + 18 * u ** 2
    drone = sum(sine(lambda uu, m=m: (40 + 18 * uu ** 2) * m, d) * a
                for m, a in ((1, 1), (1.005, 0.7), (1.5, 0.4 * u.mean() + 0.2), (2.0, 0.3)))
    drone *= (0.3 + 0.7 * u)
    chorus = sum(whisper(d, rate=rng.uniform(3, 5), bright=0.8) for _ in range(3)) * u ** 1.5 * 0.5
    swell = sweep_bp(white(d), lambda uu: 200 + 3800 * uu ** 2, 3) * u ** 3 * 0.6
    out = (drone + lp(chorus, 3500) + swell) * env(n(d), 0.5, 0.8, 1, 1)
    save("ritual/build", out, 0.8, dict(seconds=3.0, wet=0.45, damp=2500))
    for i in range(2):
        dd = 2.0
        bell = sum(sine(f, dd) * a * decay(n(dd), tau)
                   for f, a, tau in ((660, 1, 0.6), (1584, 0.5, 0.4), (2310, 0.3, 0.25), (3450, 0.15, 0.15)))
        bell *= (1.0 if i == 0 else 0.8)
        thump = sine(lambda uu: 80 - 30 * uu, 0.3) * decay(n(0.3), 0.08)
        save(f"ritual/offer_{i}", mix(bell * 0.6, thump), 0.6, dict(seconds=2.0, wet=0.45))
    for i in range(2):
        dd = 6.0
        ch = sum(whisper(dd, rate=rng.uniform(2.5, 5)) * rng.uniform(0.5, 1) for _ in range(4))
        save(f"ritual/whispers_{i}", lp(ch, 3000) * env(n(dd), 1.5, 1.8), 0.55, dict(seconds=3.0, wet=0.6, damp=2000))
    for i in range(2):
        dd = 5.0
        crackle = np.zeros(n(dd))
        for _ in range(140):
            crackle = place(crackle, bp(white(0.006), 2000, 9000) * decay(n(0.006), 0.0015) * rng.uniform(0.2, 1), rng.uniform(0, dd))
        hum = sine(110, dd) * 0.3 + sine(110.7, dd) * 0.3 + sine(220.3, dd) * 0.1
        hum *= 0.7 + 0.3 * np.sin(2 * np.pi * 3 * tt(dd))
        save(f"ritual/energy_{i}", (crackle + hum) * env(n(dd), 0.8, 1.2), 0.55, dict(seconds=1.5, wet=0.35))
    dd = 3.5
    surge = sine(lambda uu: 60 * (1 - uu) + 28, dd) * decay(n(dd), 0.9)
    surge = mix(surge, np.tanh(4 * bp(white(dd), 80, 2000) * decay(n(dd), 0.4)))
    save("ritual/surge", surge, 0.9, dict(seconds=4.0, wet=0.5, damp=1500))
    # Two things coming apart: two tones diverging inside a tearing noise.
    dd = 4.0
    up = sine(lambda uu: 110 * (1 + 1.2 * uu ** 2), dd)
    down = sine(lambda uu: 110 * (1 - 0.55 * uu ** 2), dd)
    tear_am = np.abs(lp(white(dd), 40)) * 4
    tear = sweep_bp(white(dd), lambda uu: 300 + 2500 * uu, 2) * tear_am
    split = (up + down) * 0.5 * env(n(dd), 0.4, 0.8) + tear * env(n(dd), 1.0, 0.4) * 0.8
    save("ritual/split", split, 0.85, dict(seconds=2.5, wet=0.4))
    # The transformation: an accelerating heart, cracks, a rising shimmer.
    dd = 10.0
    out = np.zeros(n(dd + 2))
    t = 0.2
    bpm = 50
    while t < dd - 1.0:
        out = place(out, heartbeat(1, bpm, 0.9), t)
        t += 60.0 / bpm
        bpm = min(150, bpm * 1.09)
    for _ in range(40):
        at = rng.uniform(2.0, dd - 0.5)
        crack = bp(white(0.02), 1000, 3500) * decay(n(0.02), 0.004) * (at / dd)
        out = place(out, crack * 1.2, at)
    shimmer = sum(sine(lambda uu, f=f: f * (1 + uu), dd) for f in (523, 659, 784, 1046)) / 4
    out = place(out, shimmer * np.linspace(0, 1, n(dd)) ** 3 * 0.5, 0)
    out = place(out, surge * 0.8, dd - 0.6)
    save("ritual/transform", out, 0.9, dict(seconds=3.0, wet=0.4))
    dd = 6.0
    seal = sine(lambda uu: 200 * (1 - uu) ** 2 + 45, dd) * env(n(dd), 0.3, 2.5)
    seal += sum(sine(f, dd) * decay(n(dd), 1.2) for f in (392, 588, 784)) * 0.3
    seal = place(seal, -surge[: n(dd)] * 0.5, 0.0)
    save("ritual/seal", seal, 0.85, dict(seconds=4.0, wet=0.5))
    dd = 4.0
    bell = sum(sine(f, dd) * a * decay(n(dd), tau)
               for f, a, tau in ((220, 1, 1.4), (528, 0.6, 1.0), (770, 0.3, 0.7), (1150, 0.2, 0.5)))
    save("ritual/bell_under", lp(bell, 1500), 0.6, dict(seconds=3.5, wet=0.6, damp=1200))


def legacy():
    print("shared stingers")
    d = 1.6
    sting = sum(sine(f, d) for f in (311, 330, 466, 494)) * env(n(d), 0.02, 1.0, 1, 1.5)
    sting += np.tanh(3 * bp(white(d), 500, 4000)) * decay(n(d), 0.2) * 0.4
    save("sting", sting, 0.8, dict(seconds=1.5, wet=0.4))
    save("heartbeat", heartbeat(4, 78), 0.8)
    d = 3.0
    pres = sine(32, d) * 0.6 + lp(brown(d), 90) * 0.6
    save("presence", pres * env(n(d), 1.2, 1.4, 1, 1), 0.7)
    obs = sine(lambda u: 46 + 6 * u, 3.0) * env(n(3.0), 1.4, 1.4) + lp(pink(3.0), 400) * 0.2 * env(n(3.0), 1.4, 1.4)
    save("observe_start", obs, 0.55, dict(seconds=2.0, wet=0.4))


def main():
    ambience()
    black()
    white_smile()
    world()
    ritual()
    legacy()


if __name__ == "__main__":
    main()
