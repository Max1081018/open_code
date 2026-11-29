# Graph Report - src  (2026-11-29)

## Corpus Check
- 74 files · ~58,652 words
- Verdict: corpus is large enough that graph structure adds value.

## Summary
- 947 nodes · 2874 edges · 35 communities (30 shown, 5 thin omitted)
- Extraction: 98% EXTRACTED · 2% INFERRED · 0% AMBIGUOUS · INFERRED: 52 edges (avg confidence: 0.85)
- Token cost: 0 input · 0 output

## Graph Freshness
- Built from commit: `54999f29`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- Music.tsx
- Profile.tsx
- Details.tsx
- providers.ts
- PlaybackController
- kv.ts
- SourceSession
- probe.ts
- Player
- tmdb.ts
- search.ts
- internetArchive.ts
- registry.ts
- HlsEngine
- jellyfin.ts
- NetworkMonitor
- providers.ts
- plex.ts
- catalog.ts
- controller.ts
- readJson
- NativeEngine
- capabilities.ts
- DashEngine
- SyncedDoc
- libraries.ts
- SyncEngine
- downloads.ts
- getJson
- SyncedMap
- servers.ts
- Settings.tsx
- native.ts
- mbLogin

## God Nodes (most connected - your core abstractions)
1. `usePersisted()` - 42 edges
2. `Icon()` - 41 edges
3. `PlaybackController` - 40 edges
4. `Player()` - 30 edges
5. `AudioPlayer` - 29 edges
6. `StreamCandidate` - 27 edges
7. `App()` - 25 edges
8. `href()` - 25 edges
9. `useAsync()` - 23 edges
10. `Title` - 22 edges

## Surprising Connections (you probably didn't know these)
- `SearchHit` --inherits--> `Title`  [EXTRACTED]
  src/core/metadata/search.ts → src/core/types.ts
- `save()` --calls--> `getJson()`  [EXTRACTED]
  src/ui/views/Settings.tsx → src/core/net/http.ts
- `goEp()` --calls--> `go()`  [EXTRACTED]
  src/ui/views/Watch.tsx → src/ui/router.ts
- `Browse()` --calls--> `genres()`  [EXTRACTED]
  src/ui/views/Browse.tsx → src/core/metadata/tmdb.ts
- `load()` --indirect_call--> `docToTitle()`  [INFERRED]
  src/ui/views/Browse.tsx → src/core/providers/internetArchive.ts

## Import Cycles
- None detected.

## Communities (35 total, 5 thin omitted)

### Community 0 - "Music.tsx"
Cohesion: 0.05
Nodes (116): redactUrl(), localSuggestions(), rankHits(), unifiedSearch(), emit(), run(), hasTmdb(), directTrack() (+108 more)

### Community 1 - "Profile.tsx"
Cohesion: 0.15
Nodes (26): outbox, syncedCollections, accountError(), currentUser(), L, listeners, onUser(), setUser() (+18 more)

### Community 2 - "Details.tsx"
Cohesion: 0.05
Nodes (73): contentRef(), PlayerPhase, PlayerStats, addMyLink(), linkKey(), MyLink, myLinks, removeMyLink() (+65 more)

### Community 3 - "providers.ts"
Cohesion: 0.10
Nodes (10): AudioPlayer, audioPlayer, L, PlayerState, Repeat, pickRendition(), radioClick(), radioGet() (+2 more)

### Community 4 - "PlaybackController"
Cohesion: 0.07
Nodes (13): authFor(), hostAuth, PlaybackController, Engine, combinedReliability(), empty(), getStats(), recordOutcome() (+5 more)

### Community 5 - "kv.ts"
Cohesion: 0.25
Nodes (12): indexedTitles(), indexTitles(), load(), cacheGet(), cacheSet(), Entry, inflight, Listener (+4 more)

### Community 6 - "SourceSession"
Cohesion: 0.14
Nodes (5): RequestScheduler, isTransient(), rank(), SourceSession, PlayerProps

### Community 7 - "probe.ts"
Cohesion: 0.08
Nodes (39): inspectLink(), isLocalHost(), LinkReport, LinkTrack, mediaElementCheck(), SafeUrl, sanitizeUrl(), anySignal() (+31 more)

### Community 8 - "Player"
Cohesion: 0.11
Nodes (19): Cue, loadSubtitles(), parseSubtitles(), SubtitleRenderer, ts(), SubtitleTrack, fmt(), fmtBps() (+11 more)

### Community 9 - "tmdb.ts"
Cohesion: 0.09
Nodes (26): anime(), details(), discover(), GENRE_ANIMATION, GENRE_DOCUMENTARY, genres(), img(), list() (+18 more)

### Community 10 - "search.ts"
Cohesion: 0.18
Nodes (17): mergeTitles(), keyOf(), SearchHit, SearchOpts, SearchUpdate, internetArchiveProvider, normalizedIaTitle(), bestSimilarity() (+9 more)

### Community 11 - "internetArchive.ts"
Cohesion: 0.14
Nodes (20): baseName(), candidatesFromMetadata(), canPlay(), episodeFromName(), findItem(), first(), groupVideos(), IaDoc (+12 more)

### Community 12 - "registry.ts"
Cohesion: 0.14
Nodes (28): directProvider, myLinksProvider, offlineProvider, checkProvider(), enabledProviders(), Health, health, isEnabled() (+20 more)

### Community 13 - "HlsEngine"
Cohesion: 0.10
Nodes (7): HlsEngine, policy(), retry(), levelLabel(), startLevelIndex(), capIndex(), Governor

### Community 14 - "jellyfin.ts"
Cohesion: 0.13
Nodes (24): jellyfinAlbum(), mbTrack(), uni(), chapterSegments(), itemPath(), itemsPath(), itemToTitle(), jellyfinBrowse() (+16 more)

### Community 15 - "NetworkMonitor"
Cohesion: 0.18
Nodes (3): Ewma, NetworkMonitor, ProbeOpts

### Community 16 - "providers.ts"
Cohesion: 0.12
Nodes (18): AUDIO_FORMATS, canPlayAudio(), clean(), first(), IA_MUSIC_FILTER, IaAudioDoc, iaDocToAlbum(), IaFile (+10 more)

### Community 17 - "plex.ts"
Cohesion: 0.12
Nodes (28): fetchWithTimeout(), HttpError, authHeader(), deviceId(), heightForBitrate(), mb(), mbHeaders(), snapTarget() (+20 more)

### Community 18 - "catalog.ts"
Cohesion: 0.30
Nodes (13): first(), getDetails(), getEpisodes(), publicDomainRows(), seasonsOf(), docToTitle(), iaEpisodes(), iaMetadata() (+5 more)

### Community 19 - "controller.ts"
Cohesion: 0.13
Nodes (20): classify(), Listener, NetSnapshot, networkMonitor, Sample, ControllerEvents, ControllerOpts, AudioTrackInfo (+12 more)

### Community 20 - "readJson"
Cohesion: 0.15
Nodes (12): markCodecBad(), ls(), readJson(), writeJson(), createOutbox(), save(), Listener, Rec (+4 more)

### Community 22 - "capabilities.ts"
Cohesion: 0.20
Nodes (16): cache, cachedDecodeInfo(), CodecFamily, codecFamily(), DecodeInfo, decodeInfo(), EFFICIENCY, isCodecBad() (+8 more)

### Community 26 - "libraries.ts"
Cohesion: 0.17
Nodes (18): commonsMusicSearch(), commonsCandidates(), CommonsDerivative, commonsDetails(), commonsFind(), CommonsInfo, commonsLicenceAllowsCopy(), commonsLicense() (+10 more)

### Community 27 - "SyncEngine"
Cohesion: 0.18
Nodes (3): Outbox, Remote, SyncEngine

### Community 28 - "downloads.ts"
Cohesion: 0.18
Nodes (15): controllers, downloadedUrl(), DownloadEntry, DownloadMeta, downloads, entries, fileName(), listeners (+7 more)

### Community 29 - "getJson"
Cohesion: 0.29
Nodes (11): tmdb(), chain, coverArt(), mbSearch(), get(), throttled(), iaAlbum(), getJson() (+3 more)

### Community 31 - "servers.ts"
Cohesion: 0.25
Nodes (10): jellyfinMusicSearch(), mbReportProgress(), mbServers(), MediaServer, plexServers(), SERVER_LABEL, serverById(), ServerKind (+2 more)

### Community 32 - "Settings.tsx"
Cohesion: 0.33
Nodes (7): PROFILE_LABELS, Profile(), fmtBps(), PlaybackSection(), Settings(), TmdbSection(), save()

### Community 33 - "native.ts"
Cohesion: 0.38
Nodes (4): isNative(), nativeOAuth(), OAUTH_REDIRECT, startNative()

### Community 34 - "mbLogin"
Cohesion: 0.50
Nodes (4): jellyfinLogin(), mbLogin(), addServer(), connectMb()

## Knowledge Gaps
- **3 isolated node(s):** `Background`, `Interactive`, `Playback`
  These have ≤1 connection - possible missing edges. (Counts symbols only; 203 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **5 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `StreamCandidate` connect `Details.tsx` to `PlaybackController`, `SourceSession`, `probe.ts`, `internetArchive.ts`, `HlsEngine`, `jellyfin.ts`, `plex.ts`, `controller.ts`, `NativeEngine`, `capabilities.ts`, `DashEngine`, `libraries.ts`?**
  _High betweenness centrality (0.063) - this node is a cross-community bridge._
- **What connects `Background`, `Interactive`, `Playback` to the rest of the system?**
  _3 weakly-connected nodes found - possible missing edges._
- **Should `Music.tsx` be split into smaller, more focused modules?**
  _Cohesion score 0.054240335630806116 - nodes in this community are weakly interconnected._
- **Why does `PlaybackController` connect `PlaybackController` to `Player`, `Details.tsx`, `controller.ts`, `NetworkMonitor`?**
  _High betweenness centrality (0.062) - this node is a cross-community bridge._
- **Should `Profile.tsx` be split into smaller, more focused modules?**
  _Cohesion score 0.14962121212121213 - nodes in this community are weakly interconnected._
- **Why does `Player()` connect `Player` to `Music.tsx`, `Details.tsx`, `PlaybackController`, `HlsEngine`, `readJson`?**
  _High betweenness centrality (0.043) - this node is a cross-community bridge._
- **Should `Details.tsx` be split into smaller, more focused modules?**
  _Cohesion score 0.05106382978723404 - nodes in this community are weakly interconnected._