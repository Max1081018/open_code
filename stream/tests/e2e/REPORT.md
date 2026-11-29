# Network-condition test report

Generated 2026-11-29T11:13:36.494Z by `node tests/e2e/run.mjs` (Chromium via Playwright, network shaped with Chrome DevTools Protocol throttling plus server-side fault injection). Fixture: 120 s, 24 fps test pattern; HLS ladder 240p (330 kb/s) / 480p (1.05 Mb/s) / 720p (2.45 Mb/s); MP4 files at 240p and 480p.

"Baseline" is a straightforward player: stock `hls.js` with default settings, or a plain `<video src>` pointed at the 480p MP4. Numbers are single runs on a shared container — treat small differences as noise.

| Scenario | Player | Time to first frame | Stalls | Stalled time | Played (s) | Renditions seen | Heap MB |
|---|---|---|---|---|---|---|---|
| slow-3g-hls | engine | 4625 ms | 0 | 0.0 s | 55.7 | 240 | 5.2 |
| slow-3g-hls | baseline | 4555 ms | 0 | 0.0 s | 55.4 | 240 | 5.4 |
| progressive-700k | engine | 1711 ms | 0 | 0.0 s | 59.9 | 240 | 3.5 |
| progressive-700k | baseline | 2112 ms | 7 | 18.1 s | 39.8 | 480 | 3.2 |
| source-selection | engine | 557 ms | 0 | 0.0 s | 14.5 | 480 | 7.1 |

## Scenario details

### slow-3g-hls

HLS ladder on a 400 kb/s, 300 ms link.

Source ranking after verification:

- `hls`: ok, score 19

Chosen: `hls`

Dropped frames (engine): 0 of 0

<details><summary>Engine log</summary>

```
11:09:17 AM Loading hls: hls via hls.js
11:09:18 AM HLS: 3 renditions, starting at 240p (profile very-slow)
11:09:22 AM First frame after 4620 ms
11:09:22 AM Quality → 240p
```
</details>

### progressive-700k

MP4-only source (240p/480p files) on 700 kb/s; baseline plays the 480p file directly.

Source ranking after verification:

- `mp4`: ok, score 50

Chosen: `mp4`

Dropped frames (engine): 0 of 0

<details><summary>Engine log</summary>

```
11:11:18 AM Progressive ladder: starting at 240p for ~0.46 Mb/s
11:11:18 AM Loading mp4: 240p via native
11:11:20 AM First frame after 1709 ms
```
</details>

### source-selection

Three sources: a fake one serving an HTML error page, a slow one (150 kB/s cap), a good one.

Source ranking after verification:

- `good`: ok, score 79
- `slow-server`: probing
- `fake-html`: failed, score 3 — Not an HLS playlist

Chosen: `good`

Dropped frames (engine): 0 of 0

<details><summary>Engine log</summary>

```
11:13:21 AM Loading good: good via hls.js
11:13:21 AM HLS: 3 renditions, starting at 480p (profile high)
11:13:21 AM First frame after 469 ms
11:13:21 AM Quality → 480p
```
</details>
