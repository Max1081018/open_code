"""Builds every sound in the mod from real recordings released as CC0 on Freesound.

Nothing here is synthesised or AI-made: every file is a cut from a field or
foley recording (footsteps, a person breathing in a parked car, a fox
screaming at night, wind in a stairwell...). The processing is ordinary studio
work: cutting, pitching down, filtering, a little room echo, levelling and
fades.

    python3 tools/fetch_sounds.py            # download (cached) and rebuild everything
    python3 tools/fetch_sounds.py --offline  # rebuild from the cache only

Writes src/main/resources/assets/thesmile/sounds/**, sounds.json and SOUNDS.md
(which credits every recording by author and page). Needs ffmpeg and numpy.
"""
import hashlib
import json
import os
import shutil
import subprocess
import sys
import tempfile

import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import freesound_search as fs  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, "src/main/resources/assets/thesmile")
SOUNDS = os.path.join(ASSETS, "sounds")
CACHE = os.path.join(ROOT, "build/sound_cache")
RATE = 44100

# ----------------------------------------------------------------- sources
# Freesound id -> what it is. Every one is checked to still say CC0 before use.
SOURCES = {
    480636: "footsteps on hard stone",
    616615: "boots up stone stairs, echo",
    369641: "barefoot on wood, slow",
    163383: "a man breathing heavily",
    471080: "deep inhales and exhales",
    271045: "a man breathing slowly",
    554307: "a scared man breathing heavily",
    830466: "clawing at wood",
    397127: "scratches on wood",
    578493: "dragging a body across concrete",
    481862: "dragging a body across a floor",
    267931: "knocking on a door",
    457742: "low knocking",
    125957: "a creaking door opening",
    168650: "door creak",
    325278: "chair scrape",
    218316: "wooden chair pushed and pulled",
    653294: "a huge structure hit, heard from inside",
    743737: "a tree falling, far off",
    149966: "a log drum heard far away",
    457585: "mining with pickaxes",
    420059: "a pickaxe",
    22416: "a heartbeat through a stethoscope",
    249716: "a slow heartbeat",
    159509: "wind howling through a graveyard at night",
    256862: "howling wind",
    50596: "wind in a stairwell",
    234554: "water dripping",
    459977: "soft wind",
    832436: "a fox screaming during the night",
    554308: "a fox screaming in the forest",
    634005: "a fox screaming at night",
    151241: "owls in a forest",
    50750: "radio noise",
    430978: "a low impact",
    430977: "a big impact",
    502511: "a single wood creak",
    184870: "birds chirping",
    129678: "crickets",
    465697: "an owl hoot",
    364663: "spring birdsong at dawn",
}

# ------------------------------------------------------------------ events
# Each event: sounds.json name, folder/file stem, attenuation, stream, and
# variants: (source, method, length s, count, ffmpeg filter, peak dBFS, options).
#   method "hits": the loudest separate onsets (a step, a knock, one breath)
#   method "windows": the steadiest stretches (wind, crickets, a drag)
#   method "whole": the recording from `start`, `length` long
ECHO_ROOM = "aecho=0.8:0.5:60|110:0.28|0.16"
ECHO_FAR = "aecho=0.8:0.6:180|420|700:0.35|0.22|0.12"
DOWN = lambda f: "asetrate=%d,aresample=%d" % (int(RATE * f), RATE)  # noqa: E731

EVENTS = [
    # --- ambience
    ("amb_wind", "amb/wind", 32, False, [
        (159509, "windows", 12.0, 2, "lowpass=f=3500," + DOWN(0.92), -9, {}),
        (256862, "windows", 12.0, 1, "lowpass=f=3000," + DOWN(0.85), -9, {})]),
    ("amb_cave", "amb/cave", 40, True, [
        (50596, "windows", 16.0, 2, DOWN(0.6) + ",lowpass=f=1400," + ECHO_ROOM, -10, {}),
        (234554, "windows", 14.0, 1, "highpass=f=200," + ECHO_FAR + ",lowpass=f=5000", -12, {})]),
    ("amb_drone", "amb/drone", 48, True, [
        (50596, "windows", 18.0, 1, DOWN(0.42) + ",lowpass=f=520," + ECHO_ROOM, -10, {"skip": 2}),
        (459977, "windows", 18.0, 1, DOWN(0.5) + ",lowpass=f=700", -10, {})]),
    ("amb_distant", "amb/distant", 64, False, [
        (832436, "hits", 4.0, 2, "lowpass=f=2400," + ECHO_FAR, -12, {"pre": 0.2}),
        (151241, "hits", 4.0, 1, "lowpass=f=3000," + ECHO_FAR, -12, {"pre": 0.2})]),
    ("amb_distortion", "amb/distortion", 16, False, [
        (50750, "windows", 2.5, 2, "bandpass=f=1800:width_type=q:width=0.7", -16, {})]),
    # --- Black Smile: heavy, slow, too low
    ("black_step", "black/step", 14, False, [
        (616615, "hits", 0.75, 3, DOWN(0.8) + ",lowpass=f=3800", -6, {"gap": 0.35}),
        (480636, "hits", 0.75, 3, DOWN(0.8) + ",lowpass=f=3800," + ECHO_ROOM, -6, {"gap": 0.35})]),
    ("black_breath", "black/breath", 10, False, [
        (271045, "hits", 2.4, 2, DOWN(0.72) + ",lowpass=f=3000," + ECHO_ROOM, -8, {"pre": 0.15, "gap": 2.0, "fade_out": 0.5}),
        (471080, "hits", 2.4, 2, DOWN(0.7) + ",lowpass=f=3000," + ECHO_ROOM, -8, {"pre": 0.15, "gap": 2.0, "fade_out": 0.5}),
        (163383, "hits", 3.0, 1, DOWN(0.7) + ",lowpass=f=3000", -8, {"pre": 0.1, "gap": 1.5})]),
    ("black_warn", "black/warn", 32, False, [
        (430978, "whole", 3.5, 1, DOWN(0.75) + "," + ECHO_FAR, -5, {}),
        (653294, "whole", 4.0, 1, DOWN(0.8) + ",lowpass=f=1200", -5, {})]),
    ("black_appear", "black/appear", 20, False, [
        (459977, "windows", 2.2, 2, DOWN(0.55) + ",lowpass=f=900", -18, {"fade_in": 1.4, "fade_out": 0.5})]),
    ("black_vanish", "black/vanish", 24, False, [
        (459977, "windows", 2.0, 2, DOWN(0.6) + ",lowpass=f=900", -18, {"fade_in": 0.1, "fade_out": 1.6, "skip": 3})]),
    ("black_scratch", "black/scratch", 18, False, [
        (830466, "windows", 2.4, 2, DOWN(0.9) + "," + ECHO_ROOM, -8, {}),
        (397127, "windows", 2.4, 1, DOWN(0.85) + "," + ECHO_ROOM, -8, {})]),
    ("black_drag", "black/drag", 22, False, [
        (578493, "windows", 4.0, 1, DOWN(0.8) + "," + ECHO_ROOM, -7, {}),
        (481862, "windows", 4.0, 1, DOWN(0.8) + "," + ECHO_ROOM, -7, {})]),
    ("black_knock", "black/knock", 24, False, [
        (267931, "hits", 0.55, 3, DOWN(0.85) + "," + ECHO_ROOM, -4, {"gap": 0.2}),
        (457742, "hits", 0.55, 1, DOWN(0.9) + "," + ECHO_ROOM, -4, {"gap": 0.2})]),
    # --- White Smile: bare feet, a person's breath, an animal's scream
    ("white_step", "white/step", 10, False, [
        (369641, "hits", 0.6, 4, "highpass=f=80", -9, {"gap": 0.3})]),
    ("white_breath", "white/breath", 8, False, [
        (471080, "hits", 2.4, 2, DOWN(0.96), -9, {"pre": 0.15, "gap": 2.0, "skip": 2, "fade_out": 0.5}),
        (554307, "hits", 2.4, 1, DOWN(0.97), -9, {"pre": 0.1, "gap": 2.0, "fade_out": 0.5})]),
    ("white_appear", "white/appear", 20, False, [
        (459977, "windows", 2.0, 2, DOWN(0.8) + ",lowpass=f=1500", -20, {"fade_in": 1.2, "fade_out": 0.6, "skip": 5})]),
    ("white_vanish", "white/vanish", 20, False, [
        (459977, "windows", 1.8, 2, DOWN(0.85) + ",lowpass=f=1500", -20, {"fade_in": 0.1, "fade_out": 1.4, "skip": 7})]),
    ("white_shriek", "white/shriek", 32, False, [
        (554308, "hits", 2.4, 1, DOWN(0.88) + "," + ECHO_FAR, -3, {"pre": 0.05}),
        (634005, "hits", 2.4, 2, DOWN(0.9) + "," + ECHO_FAR, -3, {"pre": 0.05, "gap": 2.0})]),
    ("white_close", "white/close", 6, False, [
        (471080, "hits", 1.4, 2, DOWN(0.9), -7, {"pre": 0.05, "gap": 2.0, "skip": 4, "fade_out": 0.4}),
        (502511, "whole", 1.2, 1, DOWN(0.8) + "," + ECHO_ROOM, -7, {})]),
    # --- the world
    ("door_creak", "world/door_creak", 20, False, [
        (125957, "whole", 3.7, 1, DOWN(0.9) + "," + ECHO_ROOM, -6, {}),
        (168650, "windows", 3.5, 1, DOWN(0.9) + "," + ECHO_ROOM, -6, {})]),
    ("object_move", "world/object_move", 16, False, [
        (325278, "windows", 2.2, 1, ECHO_ROOM, -8, {}),
        (218316, "hits", 2.2, 1, ECHO_ROOM, -8, {"pre": 0.1})]),
    ("impact_far", "world/impact_far", 96, False, [
        (653294, "whole", 6.0, 1, "lowpass=f=900," + ECHO_FAR, -6, {}),
        (743737, "hits", 6.0, 1, "lowpass=f=1200," + ECHO_FAR, -6, {"pre": 0.3}),
        (149966, "whole", 5.0, 1, DOWN(0.8) + ",lowpass=f=700", -6, {})]),
    ("dig_far", "world/dig_far", 40, False, [
        (457585, "hits", 0.7, 2, "lowpass=f=900," + ECHO_FAR, -8, {"gap": 0.4}),
        (420059, "hits", 0.7, 1, "lowpass=f=900," + ECHO_FAR, -8, {"gap": 0.4})]),
    # --- shared
    ("sting", "sting", 12, False, [
        (430977, "whole", 4.0, 1, DOWN(0.85) + "," + ECHO_FAR, -2, {}),
        (653294, "whole", 3.0, 1, DOWN(0.7) + ",lowpass=f=1600", -2, {})]),
    ("heartbeat", "heartbeat", 12, False, [
        (22416, "whole", 3.6, 1, DOWN(0.9) + ",lowpass=f=600", -5, {}),
        (249716, "windows", 5.0, 1, "lowpass=f=600", -5, {})]),
    ("presence", "presence", 12, False, [
        (149966, "whole", 5.0, 1, DOWN(0.5) + ",lowpass=f=300", -10, {}),
        (653294, "whole", 6.0, 1, DOWN(0.45) + ",lowpass=f=260", -10, {})]),
    ("dawn", "dawn", 12, False, [
        (184870, "windows", 9.0, 1, "highpass=f=300", -14, {"fade_in": 2.0, "fade_out": 3.0}),
        (364663, "windows", 9.0, 1, "highpass=f=300", -14, {"fade_in": 2.0, "fade_out": 3.0})]),
    ("nightfall", "nightfall", 12, False, [
        (129678, "windows", 9.0, 1, "highpass=f=400", -16, {"fade_in": 2.0, "fade_out": 3.0}),
        (465697, "whole", 4.4, 1, ECHO_FAR, -14, {})]),
]

SUBTITLES = {
    "amb_wind": "Wind", "amb_cave": "The cave breathes", "amb_drone": "A low hum in the air",
    "amb_distant": "Something screams, far off", "amb_distortion": "Static",
    "black_step": "Heavy footsteps", "black_breath": "Slow breathing", "black_warn": "A heavy thud",
    "black_appear": "The air shifts", "black_vanish": "The air settles", "black_scratch": "Scratching",
    "black_drag": "Something dragged", "black_knock": "Knocking",
    "white_step": "Bare feet", "white_breath": "Breathing, close", "white_appear": "The air shifts",
    "white_vanish": "The air settles", "white_shriek": "A scream", "white_close": "Right behind you",
    "door_creak": "A door creaks", "object_move": "Something scrapes", "impact_far": "A distant impact",
    "dig_far": "Digging, somewhere", "sting": "Your heart jumps", "heartbeat": "Heartbeat",
    "presence": "A deep rumble", "dawn": "Birdsong", "nightfall": "Crickets",
}


# ---------------------------------------------------------------- helpers

def run(args, data=None):
    return subprocess.run(args, input=data, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=True).stdout


def decode(path):
    raw = run(["ffmpeg", "-v", "error", "-i", path, "-ac", "1", "-ar", str(RATE), "-f", "s16le", "-"])
    return np.frombuffer(raw, dtype=np.int16).astype(np.float32) / 32768.0


def envelope(x, frame=0.02):
    n = int(RATE * frame)
    frames = len(x) // n
    if frames == 0:
        return np.zeros(1), n
    e = np.sqrt(np.mean(x[: frames * n].reshape(frames, n) ** 2, axis=1) + 1e-12)
    return e, n


def pick_hits(x, length, count, gap, pre, skip):
    """Onsets: frames where the level jumps well above the recent floor, loudest first."""
    e, n = envelope(x)
    floor = np.convolve(e, np.ones(25) / 25, mode="same")
    jump = e / (floor + 1e-4)
    candidates = [i for i in range(1, len(e) - 1) if e[i] >= e[i - 1] and e[i] >= e[i + 1] and jump[i] > 1.3]
    candidates.sort(key=lambda i: -e[i])
    chosen = []
    for i in candidates:
        t = i * n / RATE
        if all(abs(t - c) > max(gap, length * 0.9) for c in chosen) and t + length < len(x) / RATE + 0.5:
            chosen.append(t)
    chosen = chosen[skip: skip + count] if len(chosen) > skip else chosen[:count]
    return [max(0.0, t - pre) for t in sorted(chosen)]


def pick_windows(x, length, count, skip):
    """The steadiest loud stretches that do not overlap."""
    e, n = envelope(x, 0.1)
    w = max(1, int(length / 0.1))
    if len(e) <= w:
        return [0.0]
    scores = []
    for i in range(0, len(e) - w):
        seg = e[i: i + w]
        scores.append((np.median(seg) - 0.5 * np.std(seg), i))
    scores.sort(reverse=True)
    chosen = []
    for _, i in scores:
        if all(abs(i - c) >= w for c in chosen):
            chosen.append(i)
        if len(chosen) >= count + skip:
            break
    chosen = chosen[skip:] if len(chosen) > skip else chosen
    return [c * 0.1 for c in chosen[:count]]


def fade(y, fade_in, fade_out):
    a = int(RATE * fade_in)
    b = int(RATE * fade_out)
    if a > 0:
        y[:a] *= np.linspace(0.0, 1.0, min(a, len(y)))[: len(y[:a])]
    if b > 0 and len(y) > b:
        y[-b:] *= np.linspace(1.0, 0.0, b)
    return y


def process(cut, chain, peak_db, opts):
    with tempfile.TemporaryDirectory() as tmp:
        src = os.path.join(tmp, "in.raw")
        (np.clip(cut, -1, 1) * 32767).astype(np.int16).tofile(src)
        # Pad with silence so echoes and tails are not cut off by the filter.
        args = ["ffmpeg", "-v", "error", "-f", "s16le", "-ar", str(RATE), "-ac", "1", "-i", src,
                "-af", "apad=pad_dur=1.2," + chain if chain else "apad=pad_dur=1.2",
                "-ac", "1", "-ar", str(RATE), "-f", "s16le", "-"]
        y = np.frombuffer(run(args), dtype=np.int16).astype(np.float32) / 32768.0
    # Trim the padding back off where it is silent.
    e, n = envelope(y)
    loud = np.nonzero(e > max(e) * 0.004)[0]
    end = min(len(y), (loud[-1] + 2) * n) if len(loud) else len(y)
    y = y[:end].copy()
    y -= np.mean(y)
    y = fade(y, opts.get("fade_in", 0.01), opts.get("fade_out", min(0.25, len(y) / RATE * 0.25)))
    peak = np.max(np.abs(y)) or 1.0
    return y * (10 ** (peak_db / 20.0) / peak)


def encode(y, path):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    raw = (np.clip(y, -1, 1) * 32767).astype(np.int16).tobytes()
    run(["ffmpeg", "-v", "error", "-y", "-f", "s16le", "-ar", str(RATE), "-ac", "1", "-i", "-",
         "-c:a", "libvorbis", "-q:a", "4", path], raw)


# ------------------------------------------------------------------- main

def fetch(offline):
    os.makedirs(CACHE, exist_ok=True)
    info_path = os.path.join(CACHE, "info.json")
    info = json.load(open(info_path)) if os.path.exists(info_path) else {}
    for sid in SOURCES:
        key = str(sid)
        mp3 = os.path.join(CACHE, "%d.mp3" % sid)
        if key in info and os.path.exists(mp3):
            continue
        if offline:
            raise SystemExit("not cached: %d" % sid)
        meta = fs.sound_info(sid)
        if not meta["cc0"] or meta["ai"]:
            raise SystemExit("%d is not usable (cc0=%s ai=%s)" % (sid, meta["cc0"], meta["ai"]))
        with open(mp3, "wb") as f:
            f.write(fs.get(meta["preview"]))
        info[key] = meta
        json.dump(info, open(info_path, "w"), indent=1)
    return info


def main():
    offline = "--offline" in sys.argv
    info = fetch(offline)
    decoded = {}
    if os.path.isdir(SOUNDS):
        shutil.rmtree(SOUNDS)
    sounds_json = {}
    used = {}
    files = []
    for name, stem, attenuation, stream, variants in EVENTS:
        entries = []
        index = 0
        for sid, method, length, count, chain, peak_db, opts in variants:
            if sid not in decoded:
                decoded[sid] = decode(os.path.join(CACHE, "%d.mp3" % sid))
            x = decoded[sid]
            if method == "hits":
                starts = pick_hits(x, length, count, opts.get("gap", 0.5), opts.get("pre", 0.03), opts.get("skip", 0))
            elif method == "windows":
                starts = pick_windows(x, length, count, opts.get("skip", 0))
            else:
                starts = [opts.get("start", 0.0)]
            for start in starts:
                a = int(start * RATE)
                cut = x[a: a + int(length * RATE)]
                if len(cut) < RATE * 0.1:
                    continue
                y = process(cut, chain, peak_db, opts)
                single = sum(v[3] for v in variants) == 1
                rel = stem if single else "%s_%d" % (stem, index)
                path = os.path.join(SOUNDS, rel + ".ogg")
                encode(y, path)
                entry = {"name": "thesmile:" + rel, "attenuation_distance": attenuation}
                if stream:
                    entry["stream"] = True
                entries.append(entry)
                used.setdefault(sid, []).append(rel)
                files.append((rel, sid, round(start, 2), round(len(y) / RATE, 2), chain or "-",
                              hashlib.sha256(open(path, "rb").read()).hexdigest()[:16]))
                index += 1
        sounds_json[name] = {"subtitle": "subtitles.thesmile." + name, "sounds": entries}
        print("%-16s %d files" % (name, len(entries)))
    with open(os.path.join(ASSETS, "sounds.json"), "w") as f:
        json.dump(sounds_json, f, indent=2)
        f.write("\n")
    write_credits(info, used, files)
    update_lang()


def write_credits(info, used, files):
    lines = ["# Sounds", "",
             "Every sound in THE SMILE is cut from a real recording that its author released into the",
             "public domain (Creative Commons 0) on [Freesound](https://freesound.org). Nothing is",
             "synthesised and nothing is AI-generated. CC0 asks for no credit; they are credited anyway.", "",
             "`tools/fetch_sounds.py` downloads them, checks each page still says CC0, and does the",
             "processing listed below (cutting, pitching down, filtering, echo, levelling, fades).", "",
             "## Recordings", "", "| Freesound | Author | Recording | Used for |", "|---|---|---|---|"]
    for sid in sorted(used):
        meta = info[str(sid)]
        events = sorted({u.split("_")[0] if u.split("/")[-1][-1].isdigit() else u for u in used[sid]})
        lines.append("| [%d](%s) | %s | %s | %s |" % (sid, meta["page"], meta["user"],
                                                     meta["title"].replace("|", "/"), ", ".join(events)))
    lines += ["", "## Files", "", "| File | From | At (s) | Length (s) | Processing (ffmpeg) | sha256 |",
              "|---|---|---|---|---|---|"]
    for rel, sid, start, length, chain, digest in files:
        lines.append("| `%s.ogg` | %d | %s | %s | `%s` | `%s` |" % (rel, sid, start, length, chain, digest))
    with open(os.path.join(ROOT, "SOUNDS.md"), "w") as f:
        f.write("\n".join(lines) + "\n")


def update_lang():
    path = os.path.join(ASSETS, "lang/en_us.json")
    lang = json.load(open(path))
    lang = {k: v for k, v in lang.items() if not k.startswith("subtitles.thesmile.")}
    for name, text in SUBTITLES.items():
        lang["subtitles.thesmile." + name] = text
    with open(path, "w") as f:
        json.dump(lang, f, indent=2, ensure_ascii=False)
        f.write("\n")


if __name__ == "__main__":
    main()
