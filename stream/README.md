# OpenStream

A mobile-first streaming app for films, series, music and radio, built to start fast and keep playing on slow, unstable connections and low-end Android phones. It installs as an app (PWA, or the Android APK), saves everything locally, and syncs your library across devices when you sign in with Google.

It doesn't host media. It plays from **legitimate sources only**, all searched at once and ranked by how well they actually play on your connection:

| Source | What it plays | Setup | How it was verified |
|---|---|---|---|
| **Internet Archive** | Public-domain / CC films, classic TV, Live Music Archive concerts, netlabels, 78 rpm records | none | Live |
| **Wikimedia Commons** | Public-domain / CC films, documentaries and recordings, pre-encoded VP9 down to ~175 kb/s, plus DASH | none | Live (Wikimedia rate-limits browser traffic from datacenter IPs, see limits) |
| **NASA Image and Video Library** | Public-domain space and science video | none | Live |
| **Radio Browser** | Public radio stations' own HTTPS streams | none | Live (with mirror failover) |
| **Jellyfin** (any number of servers) | Your films, series and music, re-encoded by the server to your connection | sign in once | Live against demo.jellyfin.org (playback, downloads, two-way resume sync) |
| **Emby** | Same as Jellyfin (shared API) | sign in once | Written to Emby's API; no live Emby server was available |
| **Plex** | Your Plex libraries via Plex's PIN sign-in | sign in on plex.tv | Written to Plex's public API; no live Plex server was available |
| **Jamendo** | 600k+ Creative Commons tracks | free client ID | Written to Jamendo API v3 (needs your key) |
| **Direct links** | HLS, DASH, MP4, WebM, Ogg, MP3, AAC, FLAC, Opus | paste | Fixture tests |
| **My links** | Your own URL attached to a specific title/episode (e.g. a NAS copy) | per title | Fixture tests |
| **Downloads** | Copies saved on this device | — | Fixture tests incl. offline playback |

Metadata comes from **TMDB** (films and series; your own free key) and **MusicBrainz + Cover Art Archive** (music; no key). A title can have several playback providers at once — the title page lists every verified version (e.g. your Jellyfin copy, an Internet Archive copy, a Commons encode, your own link) and plays the best. Metadata never implies playability: the Watch button only enables after a real source has been verified, and "no playable source" is shown separately from "title not found".

**Not supported, by design:** VidSrc, Videasy, VidPro, StreamX and similar embed/scraper sites, DRM-protected streams, and free ad-supported services without a public third-party playback API (Pluto TV, Tubi). A licensed source with a real API plugs into the provider registry (`src/core/providers/registry.ts`).

---|---|---|
| **Jellyfin** | Your own server's films, series and music, re-encoded by the server to the bitrate your connection sustains | Live against the public demo server (Jellyfin 12.4) |
| **Internet Archive** | Public-domain / Creative Commons films and classic TV; Live Music Archive concerts, netlabel releases, 78 rpm records | Live (search, metadata, video and audio playback, subtitles) |
| **Radio Browser** | Public radio stations' own HTTPS streams | Live |
| **Direct links** | Any HLS (`.m3u8`), DASH (`.mpd`), MP4, WebM, Ogg or audio URL you paste | Fixture tests |
| **Downloads** | Copies you saved on the device (where the source allows saving) | Fixture tests, including offline playback |

Metadata comes from **TMDB** (films and series; needs your own free key) and **MusicBrainz + Cover Art Archive** (music; no key). Metadata never implies a playable copy: the Watch button only enables after a real source has been verified.

**Not supported, by design:** VidSrc, Videasy, VidPro, StreamX and similar embed/scraper sites, and DRM-protected services. They're unlicensed or not technically legitimate to integrate. The provider interface (`src/core/providers/types.ts`) is where a licensed source with a real API would plug in.

---

## Install and use

### On Android: install the app

**Option A, the PWA (recommended):** open the app's URL in Chrome and tap **Install app** (or ⋮ → *Add to Home screen*). You get a standalone app with an icon, splash screen, dark system bars, an offline shell, lock-screen music controls (Media Session) and background audio.

**Option B, the APK:** install `OpenStream-debug.apk` (from this delivery, from the CI artifact **OpenStream-apk**, or built with `npm run android:apk`). You'll need to allow *Install unknown apps* for your file manager or browser. It's a debug build signed with a development key, not a Play Store release.

### First run

Everything works without an account or any keys: Internet Archive films and music, radio, and links.

- **Profile → Metadata (TMDB):** paste a free key from themoviedb.org → Settings → API to search and browse every film and series.
- **Profile → Jellyfin server:** server URL, username and password. To try it, use `https://demo.jellyfin.org/stable`, user `demo`, empty password.
- **Profile → Playback → Quality & data profile:** *Automatic* (default), *Data saver*, *Very slow connection*, *Balanced*, *High quality* or *Maximum*.
- **Profile → Continue with Google:** appears once accounts are configured (see below).

---

## Sources, links and downloads

**Sources page (Profile → Sources).** Every provider with its status (live health pings with backoff for failing ones, plus every real resolution), last successful check, response time, playback success rate and average startup, supported formats and content types, and an on/off switch. Free libraries are on by default; personal servers appear when connected. Connect Jellyfin/Emby (URL + login, or "Use the public demo"), Plex (Sign in with Plex — PIN flow on plex.tv, all your servers are added), and optional keys (Jamendo).

**Personal libraries.** Library → Servers browses each server's movies, shows and music. While you watch a server's stream, OpenStream reports the position to the server (Jellyfin/Emby Sessions API, Plex timeline), so the server's own apps resume at the same point; resume points from the server (e.g. watched on a TV) are imported into Continue watching. Servers don't keep resume points under ~5 % of the runtime (server rule).

**Paste a link, play.** Paste any media URL anywhere in the app (outside a text box), in Search, or share it to OpenStream from another Android app (share target). The link inspector reads the real bytes and reports type, format, quality levels, audio tracks, subtitles, live/on-demand, size, seekability, DRM and whether it needs a login — then opens the video or music player. Clear errors for web pages, DRM, dead links, http-in-https, and servers that block other apps (no CORS). Credentials in URLs are moved into a header; per-host login headers are kept on the device only; tokens are redacted on screen; pasted links and their progress are never synced. There is no OpenStream backend, so there's no server that could be used for SSRF — requests go from your device to the link's host.

**Downloads (Library → Downloads).** Offered only where a licence or permission allows it (public domain / CC licences from the source's own metadata, your server when its user policy allows downloads, Jamendo's download flag, direct files). Quality picker with sizes. Range-chunked (chunk ≈ 8 s of measured throughput) with per-chunk retries and backoff; waits for the network and continues by itself; bytes are written in place and flushed per chunk (OPFS sync access handles in a worker), so nothing received is downloaded twice — measured 0 % re-downloaded bytes on a link that cut 30 % of transfers. One download at a time on slow links. Dedupe by URL, storage check before starting, Active/Paused/Completed/Failed sections, speed and time left, cancel, delete, history, and "save a copy to device". Downloaded copies are a playback source, so they play offline automatically.

**Data usage.** The player shows how much data the current stream has used; Profile shows this month's total.

## Graphify (code knowledge graph)

The architecture is tracked with [Graphify](https://github.com/Graphify-Labs/graphify): `graphify update src` rebuilds the AST graph (no LLM, ~4 s); `src/graphify-out/GRAPH_REPORT.md` lists core abstractions, communities and import cycles (none). Before changing a component, check what it affects, e.g. `graphify affected "openSession()" --graph src/graphify-out/graph.json`. In Claude Code the `/graphify` skill is installed with `graphify install --platform claude`.

## Accounts and sync (Google sign-in)

Accounts use **Supabase** (Auth + Postgres, free tier is plenty). It was chosen over Firebase because the app's data model maps naturally to one row-level-secured table, it needs no SDK at startup (supabase-js is lazy-loaded), and it's self-hostable.

**One-time setup (about 10 minutes):**

1. Create a project at [supabase.com](https://supabase.com).
2. **SQL editor:** run [`supabase/migrations/0001_user_data.sql`](supabase/migrations/0001_user_data.sql). It creates one table with row-level security (each user sees only their own rows) and a `sync_push` function that merges with last-writer-wins.
3. **Google Cloud Console** → APIs & Services → Credentials → *Create OAuth client ID* (Web application). Add the authorized redirect URI `https://<your-project>.supabase.co/auth/v1/callback`.
4. **Supabase** → Authentication → Providers → **Google**: enable it and paste the client ID and secret.
5. **Supabase** → Authentication → URL Configuration: add your app URL (e.g. `https://you.github.io/open_code/`) and `app.openstream://auth-callback` (for the APK) to *Redirect URLs*.
6. Give the app the project URL and **anon** key, in one of two ways:
   - **At build time:** copy `.env.example` to `.env.local` and fill it in, or set GitHub repository *variables* `VITE_SUPABASE_URL` / `VITE_SUPABASE_ANON_KEY` for CI builds.
   - **At run time:** Profile → *Set up accounts* (stored on that device only).

The anon key is designed to be public, and access control is enforced by RLS on the server. **Never** put the `service_role` key in the app.

**What syncs:** watchlist, continue watching / playback positions, completed episodes, history, favourite films, shows, songs and stations, playlists, recently played music, search history, and every setting. That includes quality profile, subtitle and audio preferences, playback speed, TMDB key and connected Jellyfin server.

> The Jellyfin session token is stored in your own RLS-protected row. Sign out on the server side if you need to revoke it.

**How it syncs (local-first):**

1. Every change is saved locally first and queued in an outbox.
2. When signed in and online, the outbox is pushed: on change (debounced), on reconnect, on returning to the app, and every 60 s.
3. Remote changes are pulled with a server cursor.
4. Conflicts are resolved by last write wins, enforced on the server, so a device that was offline for a week can't overwrite newer progress from another device.
5. Deletions sync as tombstones.
6. On first sign-in, the device's existing library is merged into the account.

Without an account, everything still persists locally.

---

## Deploy

The production build is static files (`npm run build` → `dist/`), so any static host works.

- **GitHub Pages:** `.github/workflows/stream-pages.yml` builds and deploys on push to `main`. Enable it under Settings → Pages → Source: *GitHub Actions*.
- **Netlify / Vercel / Cloudflare Pages:** build command `npm run build`, publish directory `stream/dist`, base directory `stream`.
- **Any server:** serve `dist/` over HTTPS. HTTPS is required for install, the service worker and Google sign-in.

`.github/workflows/stream.yml` runs the unit tests and the database migration test on PostgreSQL, builds the web app, and builds the Android APK (artifact **OpenStream-apk**).

## Develop

```bash
cd stream
npm install
npm run dev            # http://localhost:5173
npm test               # unit tests (vitest)
npm run test:db        # migration + RLS + LWW tests on a throwaway PostgreSQL
npm run fixtures       # generate test media with ffmpeg (once)
npm run test:e2e       # network-condition benchmarks -> tests/e2e/REPORT.md
node tests/e2e/jellyfin-bitrate.mjs   # real-server transcode bitrate check
npm run android:apk    # debug APK (needs JDK 21 + Android SDK; ANDROID_HOME)
npm run icons          # regenerate PWA + Android icons from public/icon.svg
```

---

## How it's built

**Stack.** Preact + TypeScript + Vite, a PWA with a precaching service worker, and Capacitor 7 for the Android shell. hls.js and dash.js are lazy-loaded only when a source needs them, and supabase-js only when accounts are configured.

**Startup bundle.** About 32 KB gzipped JS plus 6 KB CSS. A cold start transferred **45 KB** and painted in about **0.5 s** at 100 KB/s with 4× CPU throttling (see the report).

```
src/core/
  net/        http (timeouts, cancellation, retry with jittered backoff), monitor (throughput/RTT/stability), scheduler
  providers/  jellyfin, internetArchive, direct, offline (downloads): one ProviderAdapter interface
  sources/    probe (real-byte verification), scoring, stats (learned reliability), engine (multi-source session)
  playback/   controller, engines (hls.js / dash.js / native), profiles (quality profiles + bitrate governor),
              capabilities (codec/hardware decode detection), policy (buffers), subtitles
  music/      providers (IA audio, Jellyfin music, Radio Browser, direct), musicbrainz, player (queue, Media Session)
  metadata/   tmdb, catalog, search (unified fuzzy pipeline)
  store/      synced collections (local-first records, outbox), kv (localStorage + IndexedDB TTL cache)
  sync/       engine (push/pull/LWW), supabase (auth + transport), account (session + triggers)
  offline/    downloads (OPFS, Range resume), titleIndex (offline search)
src/ui/       screens: Home, Movies, TV, Music, Search, Library, Profile, title page, player, Now Playing
android/      Capacitor project (icons, splash, deep links)
supabase/     database migration
tests/        unit, db, fixtures, e2e
```

### Bandwidth engine

- **Quality profiles** set one budget for every layer: rendition ceiling, bitrate cap, ABR safety margin, up-switch hold time, forward buffer, server transcode targets (video and audio bitrate, segment length) and artwork size. *Automatic* follows the measured connection, the browser's Save-Data hint and the screen size (a phone never fetches pixels it can't show).
- **Sustainable-bitrate governor** (on top of hls.js ABR): caps the usable rungs from a conservative throughput estimate × the profile's safety margin. It drops immediately, and before the buffer runs dry. It rises one rung at a time, only after the estimate has held above the next rung for the profile's hold time with a healthy buffer. This avoids oscillation. hls.js also judges rungs by the real measured segment bitrate (`abrMaxWithRealBitrate`).
- **Codec capability:** `MediaCapabilities.decodingInfo` (`smooth`, `powerEfficient`) at the actual resolution and bitrate prunes renditions the device can't decode smoothly. Software-decoded HEVC/AV1/VP9 is dropped on low-end devices when H.264 exists. Codecs that fail in real playback are remembered and avoided.
- **Server-side transcodes (Jellyfin):** asks for an explicit video bitrate, audio bitrate, size and segment length, re-encoding instead of stream-copying when the budget is below twice the source's bitrate. It asks for HEVC with fMP4 segments only when the device decodes HEVC in hardware. The player re-targets the transcode down quickly, or up slowly, at the same position when the link changes.
- **Progressive files:** whole-file renditions (e.g. Internet Archive 240p/480p derivatives) form a ladder with the same stall-driven down / headroom-driven up logic.
- **Audio:** the lowest rendition that meets the profile's audio target. Internet Archive Ogg Vorbis runs at about 97 kb/s against about 186 kb/s for MP3, and Jellyfin transcodes to 64/128/192 kb/s.
- **Buffers:** deeper on unstable links (rides out dips), short with Data saver (bytes buffered past where you stop are wasted), and capped by `deviceMemory` on low-end phones.
- **Accounting:** the player diagnostics show bytes downloaded and average bitrate.

### Source intelligence

- **Concurrent resolution:** all providers are queried in parallel, each with its own timeout (enforced even if an adapter ignores its abort signal).
- **Real-byte verification:** every candidate is checked by downloading real bytes and sniffing the container. Probes are small (16–48 KB on slow or unmeasured links). A single source skips verification, since there's nothing to choose between.
- **Scoring:** sustainability counts above responsiveness, alongside learned reliability per provider and host, subtitles and adaptivity.
- **Early start, early failover:** playback starts as soon as one source is clearly good. If a source keeps failing segments while the buffer drains, the player switches before the stall, at the same position.

### Players

- **Video:** auto/manual quality, speed, subtitles (SRT/VTT, auth headers) with live sync, audio tracks, PiP, fullscreen with landscape lock, skip intro/outro (Jellyfin media segments or chapters), double-tap seek, swipe brightness/volume, keyboard shortcuts, next/previous episode with autoplay, resume, and a diagnostics overlay. The Android back button closes menus before leaving the player.
- **Music:** separate and lightweight, using one `<audio>` element. Queue (reorder, remove, play next), repeat off/all/one, shuffle, speed, seeking, resume of long recordings, favourites, playlists, recently played, a persistent mini player, and Now Playing. Media Session provides lock-screen and notification controls, plus headset buttons. Network errors retry at the same position.

### Offline and poor internet

- **App shell:** precached, so the app opens and navigates with no connection.
- **Data:** metadata is cached in IndexedDB, artwork in a bounded cache, and watchlist, history and playlists are stored locally.
- **Offline search:** searches a local index of every title the app has shown.
- **Recovery:** reconnection triggers sync, downloads and playback recovery.
- **Downloads:** use OPFS, resume with Range, and check quota. They're offered only for whole files from sources that allow cross-origin reads, which covers your Jellyfin server and many direct links. Some Internet Archive data nodes refuse, and the app says so instead of pretending. Online-only streams are never presented as available offline.

---

## Testing

- **Unit (`npm test`):** matching, manifests, sniffing, scoring, reliability, network monitor, scheduler, retry, buffer policy, quality profiles and governor, codecs, transcode targets, subtitles, Internet Archive file analysis, Jellyfin matching, search ranking, source sessions, and two-device sync (offline edits, conflicts, tombstones, in-flight edits).
- **Database (`npm run test:db`):** applies the migration to a real PostgreSQL with Supabase-equivalent `auth.uid()` and roles. Checks per-user isolation, spoofing rejection, anonymous denial, last-writer-wins and tombstones.
- **E2E (`npm run test:e2e`):** real Chromium under CDP throttling and server-side fault injection, comparing this version, the previous version and stock players. Results are in **[tests/e2e/REPORT.md](tests/e2e/REPORT.md)**, with the real-server Jellyfin check in `tests/e2e/jellyfin-results.json`.

## Measured results (v2 vs previous version)

All numbers come from `tests/e2e/REPORT.md` and `tests/e2e/jellyfin-results.json`: single runs, real Chromium, network shaped by CDP, bytes counted by the server.

| What | Previous version | This version |
|---|---|---|
| Jellyfin transcode on the real demo server, "very slow" target (0.32 Mb/s) | 1351 kb/s (the cap was ignored) | **374 kb/s** (480×360) |
| Jellyfin, 0.5 / 0.8 Mb/s targets | 1351 kb/s | **509 / 749 kb/s** |
| 300 KB/s link, Data saver vs Automatic | — | **4.0 MB vs 15.4 MB** per minute, 0 stalls |
| Unstable Wi-Fi (300 ↔ 40 KB/s every 8 s) | 11.7 MB, first frame 2.3 s | **7.5 MB, first frame 1.05 s**, 0 stalls |
| Packet loss (20 % of transfers cut + jitter) | 6.9 MB | **5.3 MB**, 0 stalls (first frame 3.6 s vs 2.7 s, slower) |
| Low-end profile (4× CPU, 2 GB, 200 KB/s) | 8.7 MB, 6.5 % CPU | **4.6 MB, 4.8 % CPU**, 0 stalls |
| Source fails mid-play (HTTP 503) | switched after errors | switches **before** the buffer runs out, same position, 0 stalls |
| Startup at 100 KB/s, 4× CPU | — | 45 KB transferred, first paint 0.48 s, interactive 1.06 s |

**Read these honestly:**

- **The large byte savings come mostly from choosing lower renditions,** not from free compression.
- **At 700 KB/s the test cap is screen-driven.** The emulated screen is 412 px at 1× density, so the engine capped at 480p. A real 1080×2400 phone gets up to 1080p.
- **At 200 KB/s (1.6 Mb/s) this version stayed at 240p for the one-minute test, while the previous version and stock hls.js reached 480p.** The engine fills a deep buffer at the safe rung first. It used half the data. Nobody stalled, but quality was lower. Choose *High quality* if you prefer resolution over data.
- **Unchanged:** single-source HLS startup matches stock hls.js. Verifying two sources on a 400 kb/s link still costs about 1.7 s of startup against a player that blindly trusts one URL.

## Known limits

- **TMDB:** not exercised live here (no key was available). It's written to TMDB's documented v3 API.
- **Emby, Plex and Jamendo:** implemented to their documented APIs but not exercised live (no Emby/Plex server or Jamendo key was available here). Jellyfin was tested live.
- **Wikimedia Commons:** rate-limits browser user agents from datacenter IP addresses (HTTP 429, which the browser reports as a CORS failure). The app sends Wikimedia's `Api-User-Agent` header, caches responses, reports the limit in Sources, and falls back to search data for title pages. Phones on home or mobile networks are normally not affected, but this couldn't be verified from here.
- **NASA media and some Internet Archive data nodes:** don't allow cross-origin reads, so they play but can't be downloaded in-app (the app says so).
- **Downloads:** continue while the app is open and resume when it's reopened. True background downloading after the app is closed isn't implemented.
- **Google sign-in:** verified up to the redirect to Supabase's Google authorize endpoint (PKCE). The full round trip needs your own Supabase project and Google OAuth client.
- **APK:** built and structurally verified (package, SDK level, bundled web app), but not run on a device or emulator. This container has no KVM. Background audio in the APK depends on the system WebView. The installed PWA in Chrome is the better-tested path for lock-screen/background audio.
- **iOS Safari:** HLS plays natively, so custom auth headers can't be sent. Jellyfin HLS needs a server that accepts `ApiKey` in the URL.
- **Brightness gesture:** dims or brightens the video, not the screen.
- **Commercial music:** usually isn't available from the legitimate free sources. Music search shows MusicBrainz information plus whatever is genuinely playable.
- **MusicBrainz:** allows about 1 request per second and is sometimes busy. Music information then degrades gracefully, while playable results are unaffected.
