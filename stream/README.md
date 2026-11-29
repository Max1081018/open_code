# OpenStream

A mobile-first streaming PWA built to start fast and keep playing on slow, unstable connections and low-end Android phones.

It doesn't host video. It plays from **legitimate sources only**:

| Provider | What it plays | Status |
|---|---|---|
| **Jellyfin** | Your own media server, with server-side transcoding to adaptive HLS | Verified against the public demo server (Jellyfin 12.4) |
| **Internet Archive** | Public-domain and Creative Commons films and classic TV | Verified live (search, metadata, playback, subtitles) |
| **Direct link** | Any HLS (`.m3u8`), DASH (`.mpd`), MP4, WebM or Ogg URL you paste | Verified with fixtures |

Metadata (search, posters, seasons, episodes, cast) comes from **TMDB** with your own free API key. Without a key the app still works: it browses and searches the Internet Archive and your Jellyfin library.

**Not supported, by design:** VidSrc, Videasy, VidPro, StreamX and similar embed/scraper sites. They aggregate copyrighted films and TV without a licence, so integrating them would break the "legally accessible" requirement. The provider interface makes it easy to add licensed sources, such as a service with a real API you have rights to, or another media server like Plex or Emby.

## Run it

```bash
cd stream
npm install
npm run dev          # http://localhost:5173
npm run build        # production build in dist/ (static files; host anywhere)
npm test             # unit tests
npm run fixtures     # generate test media with ffmpeg (once)
npm run test:e2e     # network-condition suite -> tests/e2e/REPORT.md
```

Open **Settings** to add a TMDB key, connect a Jellyfin server (or try `https://demo.jellyfin.org/stable`, user `demo`, empty password), and toggle providers.

## Why a web app (PWA), not native Android

The repository's existing apps are native Kotlin, but this container has no Android SDK, so a native player couldn't be compiled, run or measured here. A PWA could be tested end to end: real Chromium, real network throttling and real servers. It installs to an Android home screen, and on a low-end phone it costs:

- **~25 KB gzipped** of startup JavaScript (Preact, router, home screen). Every other screen is code-split.
- **hls.js (~187 KB gz)** and **dash.js (~239 KB gz)** download only when a source needs them. hls.js starts downloading in parallel with source verification, not after it.
- System fonts only, no `backdrop-filter`, `content-visibility` on rows, and smaller images on slow links or with data saver on.

The engine (`src/core`) has no UI dependencies. A native Media3/ExoPlayer front-end could reuse its provider logic, scoring and policies as a spec. That would be the next step if a native app is wanted.

## Architecture

```
src/core/
  net/        http (timeouts, cancellation, retry + jittered backoff), monitor (throughput/RTT/stability), scheduler (priority + adaptive concurrency)
  providers/  jellyfin, internetArchive, direct: one ProviderAdapter interface
  sources/    probe (real-byte verification), scoring, stats (learned reliability), engine (multi-source session)
  playback/   controller (one <video>, any engine), engines (hls.js / dash.js / native), policy (buffer + bitrate), subtitles
  metadata/   tmdb, catalog (one façade over TMDB / IA / Jellyfin), search (unified fuzzy pipeline)
  store/      persisted settings, progress, watchlist, history; IndexedDB TTL cache
src/ui/       Preact views and the player
tests/        unit (vitest), fixtures (ffmpeg + fault-injecting server), e2e (Playwright + CDP throttling)
```

### Source intelligence

1. Every enabled provider is queried **concurrently**, each with its own timeout. A dead provider never blocks the others.
2. Each candidate is **verified by downloading real bytes**: the first ~96–256 KB of a file (smaller on slow links), or the HLS master, the cheapest variant playlist and its first segment. The container is sniffed (MP4/WebM/Ogg/TS), so a fast HTTP 200 that's really an HTML error page is rejected. Codecs are checked with `MediaSource.isTypeSupported`. Hosts without CORS on `GET` (some Internet Archive data nodes) are verified by decoding the first frame in a detached `<video>`.
3. Probe concurrency is capped by measured network quality, so verification doesn't split a slow link.
4. **Scoring** weighs sustainability above responsiveness: can this link carry the bitrate (the lowest rung for adaptive streams)? It also counts estimated startup, the quality reachable, **learned reliability** (start success rate, stalls per minute, stall time from your own playback history per provider and host), subtitles, and adaptivity. The weights shift toward "never stall" as the link gets worse.
5. Playback starts as soon as one source is clearly good, or a short grace period after the first verified one. The rest stay ranked.
6. **Failover:** a fatal error, a long stall, repeated stalls with no lower rendition, or a source that keeps failing segments while the buffer drains triggers a switch to the next verified source **at the same position**. Manual switching is in the player's Source menu.

### Playback on bad networks

- **Adaptive bitrate (HLS/DASH):** start on the rung that fits about 65% of measured bandwidth (lowest when unknown). Down-switch eagerly and up-switch conservatively (`abrBandWidthUpFactor` 0.5–0.7). Renditions are capped to the player size and dropped if the device drops frames.
- **Progressive files:** whole-file renditions (e.g. Internet Archive's 240p / 480p derivatives) form a ladder. The player down-switches on stalls and up-switches only with a large buffer and headroom, always seeking to the same position.
- **Buffer policy:** 30 s forward normally, 40–45 s on slow or unstable links, 20 s with data saver. A byte cap comes from `navigator.deviceMemory` (12 MB on 1 GB phones), with a short back-buffer on low-end devices.
- **Network monitor:** dual-EWMA throughput (2 s / 5 s half-lives, conservative minimum), median RTT, stability (coefficient of variation plus failures), sudden-drop detection, and online/offline events.
- **Resilience:** segment retries with exponential backoff and jitter, TTFB and load timeouts scaled to latency, decoder recovery (`recoverMediaError`, codec swap), resume at the same position after going offline, and offline-aware stall handling.
- **Startup:** sources verified on the details page are reused when you press Watch. If autoplay with sound is blocked, playback starts muted with a "Tap to unmute" button. The next episode's sources are verified while the current one finishes.

None of this raises your actual bandwidth. It decides how much to ask for and when.

### Player

Auto and manual quality, speed, subtitles (SRT/VTT, fetched with auth headers) with live ±0.5 s sync, audio tracks, picture-in-picture, fullscreen with landscape lock, skip intro/recap/outro (when Jellyfin media segments or chapter names exist), double-tap ±10 s, vertical swipe for brightness (left; a video filter, since the web can't set system brightness) and volume (right), keyboard shortcuts (`space/k j l ← → ↑ ↓ f m c n p i < >`), next/previous episode with an autoplay countdown, resume position, and a diagnostics overlay (engine, rendition, buffer, bandwidth, stability, startup time, stalls, dropped frames, event log).

### Search

Queries are parsed for years, `s01e03`, "season 2" and "episode 5". The pipeline fans out to TMDB titles, TMDB people (actor/director names return their filmography), the Internet Archive and Jellyfin. If results are weak it retries with a typo-tolerant prefix query. Results are normalised (accents, punctuation, articles, roman numerals), merged across sources by TMDB/IMDb id or title+year, and ranked with fuzzy matching (Damerau–Levenshtein + trigrams + word prefixes) against titles, original titles and alternative/translated titles. Results stream in as each source answers. Input is debounced, the previous query is cancelled, local suggestions appear before the network answers, search history is kept, and responses are cached in IndexedDB.

## Testing

- `npm test`: unit tests for matching, manifest parsing, container sniffing, scoring, reliability, network monitor, scheduler, retry, buffer and bitrate policy, subtitles, Internet Archive file analysis, Jellyfin matching, and search merge and rank.
- `npm run test:e2e`: real Chromium playing ffmpeg-generated media under CDP network throttling and server-side fault injection (cut connections, jitter, dead sources, fake HTML sources). It compares against a baseline player and writes **[tests/e2e/REPORT.md](tests/e2e/REPORT.md)** with the measured results.

## Measured results (summary of tests/e2e/REPORT.md)

Single runs in a shared container, Chromium with CDP throttling:

- **Progressive-only source at 700 kb/s:** the engine started on the 240p file and played 60 s with **0 stalls**. A plain `<video>` on the 480p file stalled **7 times (18 s)** and got through only 40 s.
- **Single-source HLS:** startup matches stock hls.js (4.5 s on 400 kb/s / 300 ms; about 1.5 s on the low-end profile). Neither stalled. On 1200 ms latency the engine is about 1 s slower, because it starts at 480p, not 240p.
- **Source verification has a cost:** with two candidate sources on a 400 kb/s link, first frame came at 6.6 s against 4.5 s for a player that blindly trusts one URL. That's the price of proving the second source works. On fast links it's under 1 s, and a fake source serving an HTML error page was rejected.
- **Failover:** when the playing source started returning HTTP 503, the engine switched before the buffer ran out and resumed at exactly the same position (16.3 s). The switch itself is a 2.3 s rebuffer while the new source loads.
- **Disconnection:** after 25 s offline the UI says so, keeps the position, and playback resumed 5 s after the connection returned.
- **Lossy link** (20 % of segment transfers cut, up to 1.5 s jitter): both players played through without stalls. An earlier engine version failed to start here, which is why probes now retry transient failures.
- **Memory:** about 5–6 MB of JS heap during playback.

## Known limits

- **TMDB:** written to TMDB's v3 API but not exercised live here (no key was available). Internet Archive and Jellyfin were tested against the real services.
- **Startup with several sources on very slow links:** about 2 s slower than trusting a single URL blindly (see above).
- **iOS Safari:** HLS uses native playback. Custom auth headers can't be sent there, so Jellyfin HLS on iOS needs a server that accepts `ApiKey` in the URL.
- **Brightness gesture:** dims or brightens the video, not the screen.
- **Skip intro:** needs Jellyfin intro detection (media segments) or chapter names. Other sources carry no such metadata.
- **Internet Archive episode detection:** best-effort, based on file names and the `classic_tv` collection.
