# Network-condition test report

Generated 2026-11-29T08:41:47.574Z by `node tests/e2e/run.mjs` (Chromium via Playwright, network shaped with Chrome DevTools Protocol throttling plus server-side fault injection). Fixture: 120 s, 24 fps test pattern; HLS ladder 240p (330 kb/s) / 480p (1.05 Mb/s) / 720p (2.45 Mb/s); MP4 files at 240p and 480p.

"Baseline" is a straightforward player: stock `hls.js` with default settings, or a plain `<video src>` pointed at the 480p MP4. Numbers are single runs on a shared container — treat small differences as noise.

| Scenario | Player | Time to first frame | Stalls | Stalled time | Played (s) | Renditions seen | Heap MB |
|---|---|---|---|---|---|---|---|
| multi-source-slow | engine | 6239 ms | 0 | 0.0 s | 35.7 | 240 | 5.1 |
| multi-source-slow | baseline | 4542 ms | 0 | 0.0 s | 35.4 | 240 | 4.8 |

## Scenario details

### multi-source-slow

Two equivalent HLS sources on the 400 kb/s link: measures what verifying both costs before the first frame.

Source ranking after verification:

- `mirror-2`: ok, score 38
- `mirror-1`: ok, score 38

Chosen: `mirror-2`

Dropped frames (engine): 0 of 0

<details><summary>Engine log</summary>

```
8:40:26 AM Loading mirror-2: mirror-2 via hls.js
8:40:27 AM HLS: 3 renditions, starting at 240p
8:40:31 AM First frame after 4559 ms
8:40:31 AM Quality → 240p
```
</details>
