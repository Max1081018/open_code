# Network-condition benchmark report

Generated 2026-11-29T14:05:00.864Z by `node tests/e2e/run.mjs`. Real Chromium (Playwright) playing ffmpeg-generated media; the network is shaped with Chrome DevTools Protocol throttling plus server-side fault injection. Fixture: 120 s, 24 fps test pattern; HLS ladder 240p (0.33 Mb/s) / 480p (1.05 Mb/s) / 720p (2.45 Mb/s); MP4 files at 240p and 480p.

- **engine**: this version. **before**: the previous version (commit 6bf8d86) run through the same harness. **baseline**: stock `hls.js` defaults or a plain `<video src>`.
- **Bytes** are counted by the media server, so they are ground truth. **Bits per played second** = bytes × 8 ÷ seconds of content actually played (it includes read-ahead buffer).
- **Buffer** = average / minimum seconds buffered ahead, sampled each second after the first frame. **CPU** = main-thread busy time ÷ wall time (Chrome Performance.TaskDuration).
- Single runs in a shared container: treat differences of a few hundred ms or a few % as noise.

## Bandwidth: 100–700 KB/s and below

| Scenario | Player | First frame | Stalls | Stalled | Played (s) | Bytes | Bits / played s | Renditions | Buffer avg / min | CPU | Heap MB |
|---|---|---|---|---|---|---|---|---|---|---|---|
| hls-100KBps | engine | 2370 ms | 0 | 0.0 s | 57.8 | 5.3 MB | 729 kb/s | 240 | 33.4 / 2.4 s | 1.5% | 5.1 |
| hls-100KBps | before | 2317 ms | 0 | 0.0 s | 57.8 | 5.3 MB | 728 kb/s | 240 | 33.5 / 2.4 s | 1.4% | 5.3 |
| hls-100KBps | baseline | 2299 ms | 0 | 0.0 s | 57.7 | 5.3 MB | 730 kb/s | 240 | 33.8 / 2.4 s | 1.3% | 5.4 |
| hls-200KBps | engine | 1430 ms | 0 | 0.0 s | 58.9 | 5.3 MB | 715 kb/s | 240 | 50.8 / 3.3 s | 1.4% | 5.6 |
| hls-200KBps | before | 1428 ms | 0 | 0.0 s | 58.9 | 11.4 MB | 1545 kb/s | 240→480 | 17.0 / 3.3 s | 2.1% | 5.5 |
| hls-200KBps | baseline | 1423 ms | 0 | 0.0 s | 58.5 | 11.4 MB | 1555 kb/s | 240→480 | 17.2 / 3.5 s | 2.1% | 5.7 |
| hls-300KBps | engine | 1048 ms | 0 | 0.0 s | 59.2 | 15.4 MB | 2076 kb/s | 240→480 | 35.1 / 2.9 s | 2.6% | 5.3 |
| hls-300KBps | before | 1049 ms | 0 | 0.0 s | 59.2 | 15.4 MB | 2076 kb/s | 240→480 | 35.1 / 2.9 s | 2.5% | 5.2 |
| hls-300KBps | baseline | 1030 ms | 0 | 0.0 s | 58.9 | 15.4 MB | 2087 kb/s | 240→480 | 35.5 / 3.1 s | 2.4% | 4.8 |
| hls-700KBps | engine | 1156 ms | 0 | 0.0 s | 59.1 | 15.8 MB | 2133 kb/s | 480 | 54.0 / 7.0 s | 2.2% | 5.2 |
| hls-700KBps | before | 1133 ms | 0 | 0.0 s | 59.1 | 35.5 MB | 4811 kb/s | 480→720 | 36.6 / 3.0 s | 4.4% | 5.7 |
| hls-700KBps | baseline | 568 ms | 0 | 0.0 s | 59.4 | 35.1 MB | 4733 kb/s | 240→720 | 37.1 / 2.6 s | 4.3% | 4.9 |
| data-saver-300KBps | engine | 1029 ms | 0 | 0.0 s | 59.2 | 4.0 MB | 546 kb/s | 240 | 30.0 / 6.9 s | 1.1% | 5.6 |
| very-slow-profile-100KBps | engine | 2304 ms | 0 | 0.0 s | 57.8 | 5.3 MB | 728 kb/s | 240 | 33.8 / 2.4 s | 1.4% | 5.1 |
| progressive-700kbps | engine | 1696 ms | 0 | 0.0 s | 59.9 | 4.8 MB | 641 kb/s | 240 | 38.0 / 3.7 s | 1.0% | 3.5 |
| progressive-700kbps | before | 1695 ms | 0 | 0.0 s | 59.9 | 4.8 MB | 641 kb/s | 240 | 38.0 / 3.7 s | 1.0% | 3.4 |
| progressive-700kbps | baseline | 2040 ms | 7 | 18.2 s | 39.8 | 8.2 MB | 1645 kb/s | 480 | 2.3 / 1.0 s | 1.0% | 3.2 |
| slow-3g-hls | engine | 4552 ms | 0 | 0.0 s | 55.7 | 2.8 MB | 403 kb/s | 240 | 3.3 / 0.6 s | 1.1% | 5.7 |
| slow-3g-hls | before | 4547 ms | 0 | 0.0 s | 55.7 | 2.8 MB | 403 kb/s | 240 | 3.3 / 0.6 s | 1.1% | 5.6 |
| slow-3g-hls | baseline | 4539 ms | 0 | 0.0 s | 55.4 | 2.8 MB | 405 kb/s | 240 | 3.3 / 0.6 s | 1.0% | 5.5 |

## Unreliable networks

| Scenario | Player | First frame | Stalls | Stalled | Played (s) | Bytes | Bits / played s | Renditions | Buffer avg / min | CPU | Heap MB |
|---|---|---|---|---|---|---|---|---|---|---|---|
| high-latency | engine | 5179 ms | 0 | 0.0 s | 36.0 | 7.9 MB | 1749 kb/s | 480 | 12.0 / 2.2 s | 1.9% | 5.0 |
| high-latency | before | 5181 ms | 0 | 0.0 s | 36.0 | 7.9 MB | 1750 kb/s | 480 | 12.0 / 2.2 s | 1.9% | 4.8 |
| high-latency | baseline | 4158 ms | 0 | 0.0 s | 35.8 | 7.2 MB | 1601 kb/s | 240→480 | 11.6 / 3.2 s | 1.8% | 4.8 |
| packet-loss | engine | 3615 ms | 0 | 0.0 s | 56.7 | 5.3 MB | 742 kb/s | 240 | 36.6 / 2.7 s | 1.3% | 5.8 |
| packet-loss | before | 2653 ms | 0 | 0.0 s | 58.3 | 6.9 MB | 940 kb/s | 240 | 34.4 / 2.7 s | 1.4% | 5.6 |
| packet-loss | baseline | 2675 ms | 0 | 0.0 s | 57.3 | 8.9 MB | 1239 kb/s | 240→480 | 6.3 / 1.7 s | 1.6% | 5.3 |
| unstable-wifi | engine | 1050 ms | 0 | 0.0 s | 69.3 | 7.5 MB | 870 kb/s | 240→480 | 42.0 / 2.9 s | 1.5% | 5.4 |
| unstable-wifi | before | 2304 ms | 0 | 0.0 s | 67.8 | 11.7 MB | 1384 kb/s | 480→240 | 34.9 / 2.4 s | 1.9% | 5.5 |
| unstable-wifi | baseline | 1031 ms | 0 | 0.0 s | 68.9 | 10.7 MB | 1236 kb/s | 240→480 | 34.2 / 3.1 s | 1.7% | 4.9 |
| bandwidth-drop | engine | 399 ms | 0 | 0.0 s | 59.6 | 13.0 MB | 1739 kb/s | 480 | 56.4 / 11.5 s | 1.9% | 5.2 |
| bandwidth-drop | before | 704 ms | 0 | 0.0 s | 59.3 | 26.3 MB | 3546 kb/s | 720 | 50.5 / 3.8 s | 2.7% | 5.6 |
| bandwidth-drop | baseline | 217 ms | 0 | 0.0 s | 59.8 | 35.1 MB | 4705 kb/s | 240→720 | 74.2 / 7.3 s | 3.1% | 4.9 |
| disconnect-reconnect | engine | 1042 ms | 0 | 0.0 s | 69.2 | 9.6 MB | 1112 kb/s | 240→480 | 28.7 / 2.9 s | 1.6% | 5.4 |
| disconnect-reconnect | before | 2322 ms | 0 | 0.0 s | 67.8 | 14.7 MB | 1738 kb/s | 480 | 17.6 / 2.4 s | 2.1% | 5.1 |
| disconnect-reconnect | baseline | 1025 ms | 0 | 0.0 s | 68.9 | 14.3 MB | 1665 kb/s | 240→480 | 19.7 / 3.1 s | 2.0% | 5.5 |

## Source selection and failover

| Scenario | Player | First frame | Stalls | Stalled | Played (s) | Bytes | Bits / played s | Renditions | Buffer avg / min | CPU | Heap MB |
|---|---|---|---|---|---|---|---|---|---|---|---|
| source-selection | engine | 461 ms | 0 | 0.0 s | 14.6 | 10.2 MB | 5572 kb/s | 480 | 54.7 / 11.5 s | 3.5% | 7.2 |
| source-selection | before | 781 ms | 0 | 0.0 s | 14.3 | 23.2 MB | 12950 kb/s | 720 | 42.7 / 3.8 s | 6.8% | 5.7 |
| multi-source-slow | engine | 6227 ms | 0 | 0.0 s | 35.7 | 2.3 MB | 511 kb/s | 240 | 2.9 / 0.3 s | 1.1% | 5.2 |
| multi-source-slow | before | 6222 ms | 0 | 0.0 s | 35.8 | 2.3 MB | 511 kb/s | 240 | 2.9 / 0.3 s | 1.1% | 5.0 |
| multi-source-slow | baseline | 4543 ms | 0 | 0.0 s | 35.4 | 1.9 MB | 436 kb/s | 240 | 2.9 / 0.6 s | 1.1% | 4.9 |
| source-failure | engine | 1808 ms | 0 | 0.0 s | 56.6 | 9.8 MB | 1378 kb/s | 240 | 27.0 / 0.0 s | 1.4% | 5.4 |
| source-failure | before | 1809 ms | 0 | 0.0 s | 57.3 | 10.6 MB | 1478 kb/s | 240→480 | 46.6 / 0.9 s | 1.2% | 4.8 |

## Features

| Scenario | Player | First frame | Stalls | Stalled | Played (s) | Bytes | Bits / played s | Renditions | Buffer avg / min | CPU | Heap MB |
|---|---|---|---|---|---|---|---|---|---|---|---|
| subtitles | engine | 386 ms | 0 | 0.0 s | 4.6 | 8.9 MB | 15381 kb/s | 480 | 40.6 / 11.4 s | 9.5% | 7.4 |
| dash | engine | 2661 ms | 0 | 0.0 s | 37.7 | 3.2 MB | 680 kb/s | 240 | 21.2 / 2.7 s | 2.2% | 6.5 |
| dash | before | 2678 ms | 0 | 0.0 s | 37.7 | 3.2 MB | 680 kb/s | 240 | 21.2 / 2.7 s | 2.2% | 6.2 |

## Low-end device and long sessions

| Scenario | Player | First frame | Stalls | Stalled | Played (s) | Bytes | Bits / played s | Renditions | Buffer avg / min | CPU | Heap MB |
|---|---|---|---|---|---|---|---|---|---|---|---|
| low-end-device | engine | 1569 ms | 0 | 0.0 s | 43.6 | 4.6 MB | 838 kb/s | 240 | 47.0 / 3.6 s | 4.8% | 5.6 |
| low-end-device | before | 1618 ms | 0 | 0.0 s | 43.6 | 8.7 MB | 1603 kb/s | 240→480 | 13.4 / 3.7 s | 6.5% | 5.3 |
| low-end-device | baseline | 1556 ms | 0 | 0.0 s | 43.4 | 8.2 MB | 1516 kb/s | 240→480 | 13.5 / 3.6 s | 6.4% | 5.2 |
| long-session | engine | 1435 ms | 0 | 0.0 s | 56.2 | 15.8 MB | 2246 kb/s | 240 | 42.4 / 0.4 s | 1.0% | 5.8 |

## App-level measurements

### app-startup

```json
{
  "fast": {
    "firstContentfulPaintMs": 76,
    "domContentLoadedMs": 95,
    "appInteractiveMs": 117,
    "transferredKB": 64,
    "heapMB": 3
  },
  "200KBps + 4x CPU": {
    "firstContentfulPaintMs": 444,
    "domContentLoadedMs": 629,
    "appInteractiveMs": 1110,
    "transferredKB": 65,
    "heapMB": 3.1
  },
  "100KBps + 4x CPU": {
    "firstContentfulPaintMs": 516,
    "domContentLoadedMs": 903,
    "appInteractiveMs": 1066,
    "transferredKB": 47,
    "heapMB": 3.3
  }
}
```

### app-disconnect

```json
{
  "ttffMs": 12678,
  "positionWhenOffline": 40.3,
  "offlineUi": "You're offline.Playback will resume from 0:40 when the connection returns.",
  "recoverMs": 2005
}
```

### app-controls

```json
{
  "manualQualityHeight": 240,
  "playbackRate": 1.5,
  "keyboardSeekDelta": 10.5,
  "backClosesMenuNotPlayer": true
}
```

### app-offline-download

```json
{
  "pausedAtBytes": 820000,
  "state": "downloading",
  "finalState": "done",
  "totalBytes": 4803868,
  "resumeMs": 9614,
  "serverBytesTotal": 4803868,
  "playedOfflineFrom": "blob:"
}
```

### search

```json
{
  "onlineSearchToResultsMs": 827,
  "firstResultsRenderedMs": 534,
  "offlineIndex": {
    "indexed": 12,
    "ms": 0.6,
    "top": "Night of the Living Dead"
  }
}
```

## Scenario details

### hls-100KBps

HLS ladder (240p 0.33 / 480p 1.05 / 720p 2.45 Mb/s) on 100 KB/s.

Source ranking after verification:

- `hls`: ok, score 26

<details><summary>Engine log</summary>

```
11:48:14 AM Loading hls: hls via hls.js
11:48:14 AM HLS: 3 renditions, starting at 240p (profile balanced)
11:48:16 AM First frame after 2365 ms
11:48:16 AM Quality → 240p
```
</details>

### hls-200KBps

HLS ladder (240p 0.33 / 480p 1.05 / 720p 2.45 Mb/s) on 200 KB/s.

Source ranking after verification:

- `hls`: ok, score 32

<details><summary>Engine log</summary>

```
1:06:29 PM Loading hls: hls via hls.js
1:06:29 PM HLS: 3 renditions, starting at 240p (profile balanced)
1:06:30 PM Quality → 240p
1:06:30 PM First frame after 1428 ms
1:06:50 PM Bitrate cap → 480p (estimate 1.62 Mb/s, buffer 60s)
```
</details>

### hls-300KBps

HLS ladder (240p 0.33 / 480p 1.05 / 720p 2.45 Mb/s) on 300 KB/s.

Source ranking after verification:

- `hls`: ok, score 42

<details><summary>Engine log</summary>

```
12:44:07 PM Loading hls: hls via hls.js
12:44:07 PM HLS: 3 renditions, starting at 240p (profile balanced)
12:44:08 PM Quality → 240p
12:44:08 PM First frame after 1047 ms
12:44:12 PM Quality → 480p
```
</details>

### hls-700KBps

HLS ladder (240p 0.33 / 480p 1.05 / 720p 2.45 Mb/s) on 700 KB/s.

Source ranking after verification:

- `hls`: ok, score 64

<details><summary>Engine log</summary>

```
12:47:09 PM Loading hls: hls via hls.js
12:47:09 PM HLS: 3 renditions, starting at 480p (profile high)
12:47:10 PM Quality → 480p
12:47:10 PM First frame after 1153 ms
```
</details>

### data-saver-300KBps

Same 300 KB/s link with the Data saver profile: bytes used vs Automatic.

Source ranking after verification:

- `hls`: ok, score 45

<details><summary>Engine log</summary>

```
12:00:21 PM Loading hls: hls via hls.js
12:00:21 PM HLS: 3 renditions, starting at 240p (profile data-saver)
12:00:22 PM Quality → 240p
12:00:22 PM First frame after 1027 ms
```
</details>

### very-slow-profile-100KBps

100 KB/s with the Very slow profile.

Source ranking after verification:

- `hls`: ok, score 24

<details><summary>Engine log</summary>

```
12:01:21 PM Loading hls: hls via hls.js
12:01:21 PM HLS: 3 renditions, starting at 240p (profile very-slow)
12:01:23 PM First frame after 2303 ms
12:01:23 PM Quality → 240p
```
</details>

### progressive-700kbps

MP4-only source (240p/480p files) on 700 kb/s; baseline plays the 480p file directly.

Source ranking after verification:

- `mp4`: ok, score 50

<details><summary>Engine log</summary>

```
12:02:22 PM Progressive ladder: starting at 240p for ~0.46 Mb/s
12:02:22 PM Loading mp4: 240p via native
12:02:23 PM First frame after 1694 ms
```
</details>

### slow-3g-hls

HLS on 400 kb/s with 300 ms latency (the previous report’s headline scenario).

Source ranking after verification:

- `hls`: ok, score 19

<details><summary>Engine log</summary>

```
12:05:26 PM Loading hls: hls via hls.js
12:05:26 PM HLS: 3 renditions, starting at 240p (profile very-slow)
12:05:31 PM First frame after 4551 ms
12:05:31 PM Quality → 240p
```
</details>

### high-latency

HLS on 3 Mb/s with 1200 ms latency.

Source ranking after verification:

- `hls`: ok, score 49

<details><summary>Engine log</summary>

```
12:08:28 PM Loading hls: hls via hls.js
12:08:29 PM HLS: 3 renditions, starting at 480p (profile balanced)
12:08:33 PM First frame after 5177 ms
12:08:33 PM Quality → 480p
```
</details>

### packet-loss

1.5 Mb/s; 20% of segment transfers cut mid-body, up to 1.5 s jitter.

Source ranking after verification:

- `hls`: ok, score 32

<details><summary>Engine log</summary>

```
12:59:29 PM Loading hls: hls via hls.js
12:59:29 PM HLS: 3 renditions, starting at 240p (profile balanced)
12:59:32 PM First frame after 3612 ms
12:59:32 PM Quality → 240p
1:00:01 PM Segment error: fragLoadError
```
</details>

### unstable-wifi

Bandwidth alternates every 8 s between 300 KB/s and 40 KB/s.

Source ranking after verification:

- `hls`: ok, score 41

<details><summary>Engine log</summary>

```
1:09:31 PM Loading hls: hls via hls.js
1:09:31 PM HLS: 3 renditions, starting at 240p (profile balanced)
1:09:32 PM Quality → 240p
1:09:32 PM First frame after 1047 ms
1:09:36 PM Quality → 480p
1:09:47 PM Bitrate cap → 240p (estimate 0.68 Mb/s, buffer 9s)
1:09:56 PM Quality → 240p
1:10:06 PM Bitrate cap → 480p (estimate 1.34 Mb/s, buffer 62s)
1:10:19 PM Bitrate cap → 240p (estimate 0.75 Mb/s, buffer 53s)
```
</details>

### bandwidth-drop

20 Mb/s that collapses to 700 kb/s after 15 s.

Source ranking after verification:

- `hls`: ok, score 65

<details><summary>Engine log</summary>

```
12:17:05 PM Loading hls: hls via hls.js
12:17:05 PM HLS: 3 renditions, starting at 480p (profile high)
12:17:05 PM First frame after 397 ms
12:17:05 PM Quality → 480p
12:17:34 PM Bitrate cap → 240p (estimate 0.94 Mb/s, buffer 55s)
```
</details>

### disconnect-reconnect

300 KB/s; connection lost for 20 s after 20 s of playback, then restored.

Source ranking after verification:

- `hls`: ok, score 43

<details><summary>Engine log</summary>

```
12:20:06 PM Loading hls: hls via hls.js
12:20:06 PM HLS: 3 renditions, starting at 240p (profile balanced)
12:20:07 PM Quality → 240p
12:20:07 PM First frame after 1041 ms
12:20:11 PM Quality → 480p
12:20:26 PM Segment error: fragLoadError
12:20:26 PM Bitrate cap → 240p (estimate 2.41 Mb/s, buffer 29s)
12:20:46 PM Back online: resuming downloads
12:20:55 PM Quality → 240p
12:21:05 PM Bitrate cap → 480p (estimate 2.42 Mb/s, buffer 62s)
```
</details>

### source-selection

Three sources: a fake one serving an HTML error page, a slow one (150 kB/s cap), a good one.

Source ranking after verification:

- `good`: ok, score 79
- `slow-server`: probing
- `fake-html`: failed, score 3 — Not an HLS playlist

<details><summary>Engine log</summary>

```
1:50:48 PM Loading good: good via hls.js
1:50:48 PM HLS: 3 renditions, starting at 480p (profile high)
1:50:49 PM First frame after 372 ms
1:50:49 PM Quality → 480p
```
</details>

### multi-source-slow

Two equivalent HLS sources on 400 kb/s: the cost of verifying both before the first frame.

Source ranking after verification:

- `mirror-2`: ok, score 38
- `mirror-1`: ok, score 38

<details><summary>Engine log</summary>

```
1:51:21 PM Loading mirror-2: mirror-2 via hls.js
1:51:22 PM HLS: 3 renditions, starting at 240p (profile very-slow)
1:51:26 PM First frame after 4548 ms
1:51:26 PM Quality → 240p
```
</details>

### source-failure

The playing source starts returning HTTP 503 after 12 s; playback must continue on the other source at the same position.

Source ranking after verification:

- `source-a`: ok, score 81
- `source-b`: ok, score 76

Failovers:

- source-a → source-b (source keeps failing (fragLoadError HTTP 503)); position 36.2 s → resumed at 36.2 s after 2148 ms

<details><summary>Engine log</summary>

```
1:53:25 PM Loading source-a: source-a via hls.js
1:53:25 PM HLS: 3 renditions, starting at 240p (profile balanced)
1:53:27 PM Quality → 240p
1:53:27 PM First frame after 1323 ms
1:53:38 PM Segment error: fragLoadError HTTP 503
1:53:39 PM Segment error: fragLoadError HTTP 503
1:53:40 PM Segment error: fragLoadError HTTP 503
1:53:42 PM Segment error: fragLoadError HTTP 503
1:53:46 PM Bitrate cap → 480p (estimate 1.51 Mb/s, buffer 28s)
1:53:46 PM Segment error: fragLoadError HTTP 503
1:53:55 PM Segment error: fragLoadError HTTP 503
1:54:03 PM Segment error: fragLoadError HTTP 503
1:54:03 PM Source failed: source keeps failing (fragLoadError HTTP 503)
1:54:03 PM Progressive ladder: starting at 240p for ~1.51 Mb/s
1:54:03 PM Loading source-b: 240p via native
1:54:05 PM First frame after 2144 ms
```
</details>

### subtitles

Subtitle fetch, parse and sync offset on an HLS source.

Source ranking after verification:

- `hls`: ok, score 70

Subtitle cues loaded: 24

<details><summary>Engine log</summary>

```
12:27:35 PM Loading hls: hls via hls.js
12:27:35 PM HLS: 3 renditions, starting at 480p (profile high)
12:27:36 PM First frame after 384 ms
12:27:36 PM Quality → 480p
```
</details>

### dash

DASH (fMP4, 2 video representations) on 1 Mb/s.

Source ranking after verification:

- `dash`: ok, score 22

<details><summary>Engine log</summary>

```
1:55:27 PM Loading dash: dash via dash.js
1:55:29 PM First frame after 2659 ms
```
</details>

### low-end-device

4x CPU throttling, 200 KB/s, 360x740 viewport, deviceMemory 2 GB.

Source ranking after verification:

- `hls`: ok, score 35

<details><summary>Engine log</summary>

```
1:13:03 PM Loading hls: hls via hls.js
1:13:03 PM HLS: 3 renditions, starting at 240p (profile balanced)
1:13:04 PM First frame after 1561 ms
1:13:04 PM Quality → 240p
1:13:25 PM Bitrate cap → 480p (estimate 1.61 Mb/s, buffer 59s)
```
</details>

### long-session

5 minutes at 200 KB/s on a looping 2-minute stream: heap growth and stalls over time.

Source ranking after verification:

- `hls`: ok, score 32

<details><summary>Engine log</summary>

```
12:31:20 PM Loading hls: hls via hls.js
12:31:20 PM HLS: 3 renditions, starting at 240p (profile balanced)
12:31:22 PM Quality → 240p
12:31:22 PM First frame after 1433 ms
```
</details>

## Live services (real servers, not fixtures)

Measured 2026-11-29T14:04:13.703Z by `node tests/e2e/live-sources.mjs` and 2026-11-29T11:47:53.638Z by `node tests/e2e/jellyfin-bitrate.mjs`. Live services vary: in one of three live runs the Jellyfin demo's search did not return the film (it then showed “Not in Stable Demo” and the Internet Archive copy played).

**One title, several providers** (search “night of the living dead 1968” → title page, with the public Jellyfin demo connected):

- provider: DownloadedNot configured
- provider: My linksNot configured
- provider: Internet Archive2 sources · 1.7s
- provider: Wikimedia CommonsWikimedia Commons is rate-limiting or unreachable (HTTP 429) · 0.6s
- provider: NASANot in the NASA library · 0.2s
- provider: Stable Demo2 sources · 0.9s

- source: Stable DemoOriginal file 480p69Verified · 323 ms · 20.6 Mb/s · ~480p
- source: Internet Archive360p MP4 · dn80120869Verified · 845 ms · — · ~360p · 2 subtitle tracks
- source: Internet Archive360p MP4 · archive68Verified · 1171 ms · — · ~360p · 2 subtitle tracks
- source: Stable DemoAdaptive transcode · 480p67Verified · 280 ms · 22.9 Mb/s · ~480p

Watch button: “Watch now” · download offered: True · first frame after pressing Watch: 2560 ms · playing: Stable Demo at 480p

**Two-way resume sync with Jellyfin:** reported 1787 s on “Dracula” → server stored 1787 s; in the server's resume list: True.

**Jellyfin transcode bitrate actually delivered** (segments 2–5, same film):

| Target | Previous version | This version |
|---|---|---|
| Very slow (0.32 Mb/s target) | 1351 kb/s (640x480) | 374 kb/s (480x360) |
| Data saver (0.5 Mb/s target) | 1351 kb/s (640x480) | 509 kb/s (480x360) |
| Balanced (0.8 Mb/s target) | 1351 kb/s (640x480) | 749 kb/s (640x480) |
| Balanced (1.2 Mb/s target) | 1351 kb/s (640x480) | 749 kb/s (640x480) |

Wikimedia Commons answered HTTP 429 to browser traffic from this datacenter IP during these runs; the Sources page and title pages reported it instead of failing.
