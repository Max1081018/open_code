# Network-condition test report

Generated 2026-11-29T08:57:29.806Z by `node tests/e2e/run.mjs` (Chromium via Playwright, network shaped with Chrome DevTools Protocol throttling plus server-side fault injection). Fixture: 120 s, 24 fps test pattern; HLS ladder 240p (330 kb/s) / 480p (1.05 Mb/s) / 720p (2.45 Mb/s); MP4 files at 240p and 480p.

"Baseline" is a straightforward player: stock `hls.js` with default settings, or a plain `<video src>` pointed at the 480p MP4. Numbers are single runs on a shared container — treat small differences as noise.

| Scenario | Player | Time to first frame | Stalls | Stalled time | Played (s) | Renditions seen | Heap MB |
|---|---|---|---|---|---|---|---|
| slow-3g-hls | engine | 4539 ms | 0 | 0.0 s | 55.8 | 240 | 5.6 |
| slow-3g-hls | baseline | 4565 ms | 0 | 0.0 s | 55.4 | 240 | 5.4 |
| bandwidth-drop | engine | 698 ms | 0 | 0.0 s | 59.3 | 720 | 5.6 |
| bandwidth-drop | baseline | 212 ms | 0 | 0.0 s | 59.7 | 240→720 | 4.9 |
| lossy-jittery | engine | 4283 ms | 0 | 0.0 s | 56.9 | 240 | 5.6 |
| lossy-jittery | baseline | 4051 ms | 0 | 0.0 s | 55.9 | 240→480 | 4.8 |
| high-latency | engine | 5171 ms | 0 | 0.0 s | 36.0 | 480 | 4.9 |
| high-latency | baseline | 4159 ms | 0 | 0.0 s | 35.8 | 240→480 | 4.7 |
| progressive-700k | engine | 1692 ms | 0 | 0.0 s | 59.9 | 240 | 3.4 |
| progressive-700k | baseline | 2043 ms | 7 | 18.1 s | 39.8 | 480 | 3.2 |
| source-selection | engine | 778 ms | 0 | 0.0 s | 14.3 | 720 | 6.4 |
| multi-source-slow | engine | 6645 ms | 0 | 0.0 s | 35.8 | 240 | 5.0 |
| multi-source-slow | baseline | 4553 ms | 0 | 0.0 s | 35.4 | 240 | 4.8 |
| failover | engine | 1810 ms | 0 | 0.0 s | 36.6 | 240→480 | 4.7 |
| subtitles | engine | 697 ms | 0 | 0.0 s | 4.3 | 720 | 6.5 |
| dash | engine | 1911 ms | 0 | 0.0 s | 38.4 | 240 | 6.1 |
| low-end-device | engine | 1559 ms | 0 | 0.0 s | 43.6 | 240 | 5.4 |
| low-end-device | baseline | 1472 ms | 0 | 0.0 s | 43.5 | 240 | 5.2 |

## Scenario details

### slow-3g-hls

HLS ladder on a 400 kb/s, 300 ms link.

Source ranking after verification:

- `hls`: ok, score 19

Chosen: `hls`

Dropped frames (engine): 0 of 0

<details><summary>Engine log</summary>

```
8:42:25 AM Loading hls: hls via hls.js
8:42:25 AM HLS: 3 renditions, starting at 240p
8:42:29 AM First frame after 4537 ms
8:42:29 AM Quality → 240p
```
</details>

### bandwidth-drop

HLS at 20 Mb/s that collapses to 700 kb/s after 15 s.

Source ranking after verification:

- `hls`: ok, score 65

Chosen: `hls`

Dropped frames (engine): 0 of 0

<details><summary>Engine log</summary>

```
8:44:26 AM Loading hls: hls via hls.js
8:44:26 AM HLS: 3 renditions, starting at 720p
8:44:27 AM First frame after 696 ms
8:44:27 AM Quality → 720p
```
</details>

### lossy-jittery

HLS at 1.5 Mb/s; 20% of segment downloads cut mid-transfer, up to 1.5 s jitter.

Source ranking after verification:

- `hls`: ok, score 32

Chosen: `hls`

Dropped frames (engine): 0 of 0

<details><summary>Engine log</summary>

```
8:46:27 AM Loading hls: hls via hls.js
8:46:28 AM HLS: 3 renditions, starting at 240p
8:46:31 AM First frame after 4280 ms
8:46:31 AM Quality → 240p
8:47:07 AM Segment error: fragLoadError
```
</details>

### high-latency

HLS on a 3 Mb/s link with 1200 ms latency.

Source ranking after verification:

- `hls`: ok, score 50

Chosen: `hls`

Dropped frames (engine): 0 of 0

<details><summary>Engine log</summary>

```
8:48:29 AM Loading hls: hls via hls.js
8:48:30 AM HLS: 3 renditions, starting at 480p
8:48:34 AM First frame after 5169 ms
8:48:34 AM Quality → 480p
```
</details>

### progressive-700k

MP4-only source (240p/480p files) on 700 kb/s; baseline plays the 480p file directly.

Source ranking after verification:

- `mp4`: ok, score 48

Chosen: `mp4`

Dropped frames (engine): 0 of 0

<details><summary>Engine log</summary>

```
8:49:50 AM Progressive ladder: starting at 240p for ~0.42 Mb/s
8:49:50 AM Loading mp4: 240p via native
8:49:52 AM First frame after 1691 ms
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
8:51:53 AM Loading good: good via hls.js
8:51:53 AM HLS: 3 renditions, starting at 720p
8:51:54 AM First frame after 687 ms
8:51:54 AM Quality → 720p
```
</details>

### multi-source-slow

Two equivalent HLS sources on the 400 kb/s link: measures what verifying both costs before the first frame.

Source ranking after verification:

- `mirror-1`: ok, score 38
- `mirror-2`: ok, score 38

Chosen: `mirror-1`

Dropped frames (engine): 0 of 0

<details><summary>Engine log</summary>

```
8:52:10 AM Loading mirror-1: mirror-1 via hls.js
8:52:11 AM HLS: 3 renditions, starting at 240p
8:52:15 AM First frame after 4965 ms
8:52:15 AM Quality → 240p
```
</details>

### failover

Best source dies after 12 s (HTTP 503); engine must continue on the next source at the same position.

Source ranking after verification:

- `source-a`: ok, score 81
- `source-b`: ok, score 76

Chosen: `source-a`

Failovers:

- source-a → source-b (source keeps failing (fragLoadError HTTP 503)); position 16.3 s → resumed at 16.3 s after 2324 ms

Dropped frames (engine): 0 of 0

<details><summary>Engine log</summary>

```
8:53:32 AM Loading source-a: source-a via hls.js
8:53:32 AM HLS: 3 renditions, starting at 240p
8:53:33 AM Quality → 240p
8:53:33 AM First frame after 1324 ms
8:53:45 AM Segment error: fragLoadError HTTP 503
8:53:46 AM Segment error: fragLoadError HTTP 503
8:53:47 AM Segment error: fragLoadError HTTP 503
8:53:49 AM Quality → 480p
8:53:49 AM Segment error: fragLoadError HTTP 503
8:53:49 AM Source failed: source keeps failing (fragLoadError HTTP 503)
8:53:49 AM Progressive ladder: starting at 240p for ~1.50 Mb/s
8:53:49 AM Loading source-b: 240p via native
8:53:52 AM First frame after 2320 ms
```
</details>

### subtitles

Subtitle fetch, parse and sync offset on an HLS source.

Source ranking after verification:

- `hls`: ok, score 70

Chosen: `hls`

Subtitle cues loaded: 24

Dropped frames (engine): 0 of 0

<details><summary>Engine log</summary>

```
8:54:12 AM Loading hls: hls via hls.js
8:54:12 AM HLS: 3 renditions, starting at 720p
8:54:13 AM First frame after 695 ms
8:54:13 AM Quality → 720p
```
</details>

### dash

DASH (fMP4, 2 video representations) on 1 Mb/s.

Source ranking after verification:

- `dash`: ok, score 29

Chosen: `dash`

Dropped frames (engine): 0 of 0

<details><summary>Engine log</summary>

```
8:54:18 AM Loading dash: dash via dash.js
8:54:20 AM First frame after 1910 ms
```
</details>

### low-end-device

4x CPU throttling, 1.5 Mb/s, 360x740 viewport, HLS for 45 s.

Source ranking after verification:

- `hls`: ok, score 31

Chosen: `hls`

Dropped frames (engine): 0 of 0

<details><summary>Engine log</summary>

```
8:54:59 AM Loading hls: hls via hls.js
8:54:59 AM HLS: 3 renditions, starting at 240p
8:55:00 AM First frame after 1551 ms
8:55:00 AM Quality → 240p
```
</details>

### app-disconnect



```json
{
  "ttffMs": 11424,
  "positionBeforeOffline": 15.266199,
  "positionWhenOffline": 35.919027,
  "offlineUi": "You're offline.Playback will resume from 0:35 when the connection returns.",
  "recoverMs": 5056,
  "positionAfter": 37.932615,
  "jsHeapMB": 5.7,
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
