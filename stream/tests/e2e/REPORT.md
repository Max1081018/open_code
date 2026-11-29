# Network-condition test report

Generated 2026-11-29T08:16:59.980Z by `node tests/e2e/run.mjs` (Chromium via Playwright, network shaped with Chrome DevTools Protocol throttling plus server-side fault injection). Fixture: 120 s, 24 fps test pattern; HLS ladder 240p (330 kb/s) / 480p (1.05 Mb/s) / 720p (2.45 Mb/s); MP4 files at 240p and 480p.

"Baseline" is a straightforward player: stock `hls.js` with default settings, or a plain `<video src>` pointed at the 480p MP4. Numbers are single runs on a shared container — treat small differences as noise.

| Scenario | Player | Time to first frame | Stalls | Stalled time | Played (s) | Renditions seen | Heap MB |
|---|---|---|---|---|---|---|---|
| slow-3g-hls | engine | 7512 ms | 0 | 0.0 s | 55.8 | 240 | 5.1 |
| slow-3g-hls | baseline | 4540 ms | 0 | 0.0 s | 55.4 | 240 | 5.4 |
| bandwidth-drop | engine | 827 ms | 0 | 0.0 s | 59.3 | 720 | 5.7 |
| bandwidth-drop | baseline | 211 ms | 0 | 0.0 s | 59.6 | 240→720 | 4.9 |
| lossy-jittery | engine | never | 0 | 0.0 s | 0.0 | — | 4.1 |
| lossy-jittery | baseline | 2725 ms | 0 | 0.0 s | 57.2 | 240 | 5.3 |
| high-latency | engine | 9267 ms | 0 | 0.0 s | 36.0 | 480 | 5.4 |
| high-latency | baseline | 4152 ms | 0 | 0.0 s | 35.8 | 240→480 | 4.7 |
| progressive-700k | engine | 3730 ms | 0 | 0.0 s | 59.9 | 240 | 3.5 |
| progressive-700k | baseline | 2043 ms | 7 | 18.2 s | 39.8 | 480 | 3.2 |
| source-selection | engine | 911 ms | 0 | 0.0 s | 14.4 | 720 | 6.4 |
| failover | engine | 3221 ms | 0 | 0.0 s | 36.6 | 240→480 | 4.7 |
| subtitles | engine | 851 ms | 0 | 0.0 s | 4.3 | 720 | 6.7 |
| dash | engine | 2068 ms | 0 | 0.0 s | 38.4 | 240 | 6.1 |
| low-end-device | engine | 2752 ms | 0 | 0.0 s | 43.7 | 240 | 4.9 |
| low-end-device | baseline | 1539 ms | 0 | 0.0 s | 43.5 | 240 | 4.9 |

## Scenario details

### slow-3g-hls

HLS ladder on a 400 kb/s, 300 ms link.

Source ranking after verification:

- `hls`: ok, score 49

Chosen: `hls`

Dropped frames (engine): 0 of 0

<details><summary>Engine log</summary>

```
8:04:06 AM Loading hls: hls via hls.js
8:04:07 AM HLS: 3 renditions, starting at 240p
8:04:11 AM First frame after 4542 ms
8:04:11 AM Quality → 240p
```
</details>

### bandwidth-drop

HLS at 20 Mb/s that collapses to 700 kb/s after 15 s.

Source ranking after verification:

- `hls`: ok, score 82

Chosen: `hls`

Dropped frames (engine): 0 of 0

<details><summary>Engine log</summary>

```
8:06:08 AM Loading hls: hls via hls.js
8:06:08 AM HLS: 3 renditions, starting at 720p
8:06:08 AM First frame after 678 ms
8:06:08 AM Quality → 720p
```
</details>

### lossy-jittery

HLS at 1.5 Mb/s; 20% of segment downloads cut mid-transfer, up to 1.5 s jitter.

Source ranking after verification:

- `hls`: failed, score 1 — Failed to fetch

Dropped frames (engine): 0 of 0

### high-latency

HLS on a 3 Mb/s link with 1200 ms latency.

Source ranking after verification:

- `hls`: ok, score 72

Chosen: `hls`

Dropped frames (engine): 0 of 0

<details><summary>Engine log</summary>

```
8:09:16 AM Loading hls: hls via hls.js
8:09:17 AM HLS: 3 renditions, starting at 480p
8:09:21 AM First frame after 5173 ms
8:09:21 AM Quality → 480p
```
</details>

### progressive-700k

MP4-only source (240p/480p files) on 700 kb/s; baseline plays the 480p file directly.

Source ranking after verification:

- `mp4`: ok, score 69

Chosen: `mp4`

Dropped frames (engine): 0 of 0

<details><summary>Engine log</summary>

```
8:10:40 AM Progressive ladder: starting at 240p for ~0.71 Mb/s
8:10:40 AM Loading mp4: 240p via native
8:10:42 AM First frame after 1690 ms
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
8:12:42 AM Loading good: good via hls.js
8:12:42 AM HLS: 3 renditions, starting at 720p
8:12:43 AM Quality → 720p
8:12:43 AM First frame after 753 ms
```
</details>

### failover

Best source dies after 12 s (HTTP 503); engine must continue on the next source at the same position.

Source ranking after verification:

- `source-a`: ok, score 80
- `source-b`: ok, score 76

Chosen: `source-a`

Failovers:

- source-a → source-b (source keeps failing (fragLoadError HTTP 503)); position 16.3 s → resumed at 16.3 s after 2325 ms

Dropped frames (engine): 0 of 0

<details><summary>Engine log</summary>

```
8:13:00 AM Loading source-a: source-a via hls.js
8:13:00 AM HLS: 3 renditions, starting at 240p
8:13:01 AM Quality → 240p
8:13:01 AM First frame after 1332 ms
8:13:13 AM Segment error: fragLoadError HTTP 503
8:13:14 AM Segment error: fragLoadError HTTP 503
8:13:15 AM Segment error: fragLoadError HTTP 503
8:13:17 AM Quality → 480p
8:13:17 AM Segment error: fragLoadError HTTP 503
8:13:17 AM Source failed: source keeps failing (fragLoadError HTTP 503)
8:13:17 AM Progressive ladder: starting at 240p for ~1.46 Mb/s
8:13:17 AM Loading source-b: 240p via native
8:13:19 AM First frame after 2320 ms
```
</details>

### subtitles

Subtitle fetch, parse and sync offset on an HLS source.

Source ranking after verification:

- `hls`: ok, score 86

Chosen: `hls`

Subtitle cues loaded: 24

Dropped frames (engine): 0 of 0

<details><summary>Engine log</summary>

```
8:13:40 AM Loading hls: hls via hls.js
8:13:40 AM HLS: 3 renditions, starting at 720p
8:13:41 AM First frame after 700 ms
8:13:41 AM Quality → 720p
```
</details>

### dash

DASH (fMP4, 2 video representations) on 1 Mb/s.

Source ranking after verification:

- `dash`: ok, score 69

Chosen: `dash`

Dropped frames (engine): 0 of 0

<details><summary>Engine log</summary>

```
8:13:46 AM Loading dash: dash via dash.js
8:13:48 AM First frame after 1922 ms
```
</details>

### low-end-device

4x CPU throttling, 1.5 Mb/s, 360x740 viewport, HLS for 45 s.

Source ranking after verification:

- `hls`: ok, score 70

Chosen: `hls`

Dropped frames (engine): 0 of 0

<details><summary>Engine log</summary>

```
8:14:28 AM Loading hls: hls via hls.js
8:14:28 AM HLS: 3 renditions, starting at 240p
8:14:29 AM First frame after 1499 ms
8:14:29 AM Quality → 240p
```
</details>

### app-disconnect



```json
{
  "ttffMs": 12276,
  "positionBeforeOffline": 15.305688,
  "positionWhenOffline": 35.919059,
  "offlineUi": "You're offline.Playback will resume from 0:35 when the connection returns.",
  "recoverMs": 5054,
  "positionAfter": 37.931729,
  "jsHeapMB": 5.8,
  "nodes": 275
}
```

### app-controls



```json
{
  "manualQualityHeight": 240,
  "playbackRate": 1.5,
  "keyboardSeekDelta": 10.5
}
```
