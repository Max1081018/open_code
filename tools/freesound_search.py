"""Searches Freesound for Creative Commons 0 recordings, without an API key.

Used by fetch_sounds.py. Only the public search page is read: every result on
it carries the sound's id, author, title, duration, download count and its
preview URLs. The license filter is part of the query, and each sound's page is
read again before download to confirm "Creative Commons 0" is still on it.
"""
import html
import re
import sys
import time
import urllib.parse
import urllib.request

UA = "Mozilla/5.0 (X11; Linux x86_64) sound-fetcher"
# Freesound allows AI-made uploads; they are not wanted here.
AI_WORDS = re.compile(r"\b(ai|a\.i\.|generated|elevenlabs|suno|udio|text.to|tts|synthesized voice|riffusion)\b", re.I)


def get(url, tries=4):
    for attempt in range(tries):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": UA})
            with urllib.request.urlopen(req, timeout=40) as r:
                return r.read()
        except Exception as e:  # network hiccup: back off and retry
            if attempt == tries - 1:
                raise
            time.sleep(2 + attempt * 3)


def search(query, sort="Downloads (most first)", page=1):
    q = urllib.parse.urlencode({"q": query, "f": 'license:"Creative Commons 0"', "s": sort, "page": page})
    text = get("https://freesound.org/search/?" + q).decode("utf-8", "replace")
    out = []
    for block in text.split('class="bw-player"')[1:]:
        def attr(name):
            m = re.search(r'data-%s="([^"]*)"' % name, block)
            return html.unescape(m.group(1)) if m else ""
        sid = attr("sound-id")
        if not sid:
            continue
        out.append({
            "id": int(sid),
            "user": attr("username"),
            "title": attr("title"),
            "duration": float(attr("duration") or 0),
            "downloads": int(attr("num-downloads") or 0),
            "preview": attr("mp3").replace("-lq.mp3", "-hq.mp3"),
            "page": "https://freesound.org/people/%s/sounds/%s/" % (attr("username"), sid),
        })
    return [c for c in out if not AI_WORDS.search(c["title"])]


def confirm_cc0(page_url):
    text = get(page_url).decode("utf-8", "replace")
    tags = re.findall(r'href="/browse/tags/([^/"]+)/', text)
    desc = re.search(r'<div id="soundDescriptionSection"[^>]*>(.*?)</div>', text, re.S)
    description = re.sub(r"<[^>]+>", " ", desc.group(1)) if desc else ""
    is_cc0 = "Creative Commons 0" in text or "creativecommons.org/publicdomain/zero" in text
    ai = bool(AI_WORDS.search(description)) or any(t.lower() in ("ai", "ai-generated", "generated", "elevenlabs") for t in tags)
    return is_cc0, ai, tags, description.strip()


if __name__ == "__main__":
    for c in search(" ".join(sys.argv[1:]))[:15]:
        print("%7d %6.1fs %6d dl  %-22s %s" % (c["id"], c["duration"], c["downloads"], c["user"][:22], c["title"]))


def sound_info(sound_id):
    """Everything needed to fetch and credit one sound, read from its public page."""
    req = urllib.request.Request("https://freesound.org/s/%d/" % sound_id, headers={"User-Agent": UA})
    with urllib.request.urlopen(req, timeout=40) as r:
        page_url = r.geturl()
        text = r.read().decode("utf-8", "replace")

    def attr(name):
        m = re.search(r'data-%s="([^"]*)"' % name, text)
        return html.unescape(m.group(1)) if m else ""
    title = re.search(r"<title>(.*?)</title>", text, re.S)
    desc = re.search(r'<div id="soundDescriptionSection"[^>]*>(.*?)</div>', text, re.S)
    description = re.sub(r"\s+", " ", re.sub(r"<[^>]+>", " ", desc.group(1))).strip() if desc else ""
    tags = re.findall(r'href="/browse/tags/([^/"?]+)/?"', text)
    return {
        "id": sound_id,
        "page": page_url,
        "user": attr("username") or urllib.parse.unquote(page_url.split("/people/")[1].split("/")[0]) if "/people/" in page_url else attr("username"),
        "title": attr("title") or (html.unescape(title.group(1)).strip() if title else ""),
        "duration": float(attr("duration") or 0),
        "preview": attr("mp3").replace("-lq.mp3", "-hq.mp3"),
        "cc0": "Creative Commons 0" in text or "publicdomain/zero" in text,
        "ai": bool(AI_WORDS.search(description)) or any(t.lower() in ("ai", "ai-generated", "generated") for t in tags),
        "description": description[:300],
    }
