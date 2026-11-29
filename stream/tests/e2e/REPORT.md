# Network-condition test report

Generated 2026-11-29T08:02:47.688Z by `node tests/e2e/run.mjs` (Chromium via Playwright, network shaped with Chrome DevTools Protocol throttling plus server-side fault injection). Fixture: 120 s, 24 fps test pattern; HLS ladder 240p (330 kb/s) / 480p (1.05 Mb/s) / 720p (2.45 Mb/s); MP4 files at 240p and 480p.

"Baseline" is a straightforward player: stock `hls.js` with default settings, or a plain `<video src>` pointed at the 480p MP4. Numbers are single runs on a shared container — treat small differences as noise.

| Scenario | Player | Time to first frame | Stalls | Stalled time | Played (s) | Renditions seen | Heap MB |
|---|---|---|---|---|---|---|---|
| failover | engine | 3214 ms | 0 | 0.0 s | 36.6 | 240→480 | 4.7 |

## Scenario details

### failover

Best source dies after 12 s (HTTP 503); engine must continue on the next source at the same position.

Source ranking after verification:

- `source-a`: ok, score 80
- `source-b`: ok, score 76

Chosen: `source-a`

Failovers:

- source-a → source-b (source keeps failing (fragLoadError HTTP 503)); position 16.2 s → resumed at 16.2 s after 2332 ms

Dropped frames (engine): 0 of 0

<details><summary>Engine log</summary>

```
8:02:07 AM Loading source-a: source-a via hls.js
8:02:07 AM HLS: 3 renditions, starting at 240p
8:02:08 AM Quality → 240p
8:02:08 AM First frame after 1328 ms
8:02:20 AM Segment error: fragLoadError HTTP 503
8:02:21 AM Segment error: fragLoadError HTTP 503
8:02:22 AM Segment error: fragLoadError HTTP 503
8:02:24 AM Quality → 480p
8:02:24 AM Segment error: fragLoadError HTTP 503
8:02:24 AM Source failed: source keeps failing (fragLoadError HTTP 503)
8:02:24 AM Progressive ladder: starting at 240p for ~1.46 Mb/s
8:02:24 AM Loading source-b: 240p via native
8:02:27 AM First frame after 2327 ms
```
</details>
