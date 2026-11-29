# Graph Report - src  (2026-11-29)

## Corpus Check
- 78 files · ~62,393 words
- Verdict: corpus is large enough that graph structure adds value.

## Summary
- 996 nodes · 3054 edges · 46 communities (38 shown, 8 thin omitted)
- Extraction: 98% EXTRACTED · 2% INFERRED · 0% AMBIGUOUS · INFERRED: 56 edges (avg confidence: 0.85)
- Token cost: 0 input · 0 output

## Graph Freshness
- Built from commit: `73e769e9`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- Music.tsx
- Profile.tsx
- state.ts
- providers.ts
- PlaybackController
- kv.ts
- SourceSession
- probe.ts
- subtitles.ts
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
- core/types.ts
- libraries.ts
- SyncEngine
- downloads.ts
- getJson
- SyncedMap
- serverSync.ts
- Settings.tsx
- native.ts
- inspect.ts
- Details.tsx
- engines.ts
- sources/engine.ts
- Profile.tsx
- Persisted
- Player.tsx
- Player
- stats.ts
- RequestScheduler
- opfsWorker.ts
- Observable

## God Nodes (most connected - your core abstractions)
1. `usePersisted()` - 44 edges
2. `Icon()` - 41 edges
3. `PlaybackController` - 40 edges
4. `Player()` - 31 edges
5. `AudioPlayer` - 29 edges
6. `StreamCandidate` - 28 edges
7. `href()` - 28 edges
8. `App()` - 25 edges
9. `useAsync()` - 25 edges
10. `Empty()` - 24 edges

## Surprising Connections (you probably didn't know these)
- `start()` --calls--> `startDownload()`  [EXTRACTED]
  src/ui/views/Details.tsx → src/core/offline/downloads.ts
- `load()` --indirect_call--> `docToTitle()`  [INFERRED]
  src/ui/views/Browse.tsx → src/core/providers/internetArchive.ts
- `probe()` --indirect_call--> `isVideoRep()`  [INFERRED]
  src/core/sources/probe.ts → src/core/sources/hlsParse.ts
- `save()` --calls--> `getJson()`  [EXTRACTED]
  src/ui/views/Settings.tsx → src/core/net/http.ts
- `goEp()` --calls--> `go()`  [EXTRACTED]
  src/ui/views/Watch.tsx → src/ui/router.ts

## Import Cycles
- None detected.

## Communities (46 total, 8 thin omitted)

### Community 0 - "Music.tsx"
Cohesion: 0.05
Nodes (123): localSuggestions(), rankHits(), PlayerState, commonsMusicSearch(), directTrack(), iaMusicSearch(), isAudioUrl(), jamendoSearch() (+115 more)

### Community 1 - "Profile.tsx"
Cohesion: 0.18
Nodes (13): outbox, syncedCollections, currentUser(), L, listeners, onUser(), setUser(), startAccount() (+5 more)

### Community 2 - "state.ts"
Cohesion: 0.07
Nodes (32): contentRef(), SearchHit, defaultSettings, Favorite, playbackKey(), Playlist, prefsMap, progress (+24 more)

### Community 4 - "PlaybackController"
Cohesion: 0.09
Nodes (4): PlaybackController, AudioTrackInfo, Engine, Level

### Community 5 - "kv.ts"
Cohesion: 0.23
Nodes (13): indexedTitles(), indexTitles(), load(), cacheGet(), cacheSet(), Entry, inflight, Listener (+5 more)

### Community 6 - "SourceSession"
Cohesion: 0.25
Nodes (3): isTransient(), openSession(), SourceSession

### Community 7 - "probe.ts"
Cohesion: 0.15
Nodes (16): anySignal(), backoffDelay(), defaultShouldRetry(), FetchOpts, isAbort(), RetryOpts, sleep(), TimeoutError (+8 more)

### Community 8 - "subtitles.ts"
Cohesion: 0.20
Nodes (7): Cue, loadSubtitles(), parseSubtitles(), SubtitleRenderer, ts(), SubtitleTrack, selectSub()

### Community 9 - "tmdb.ts"
Cohesion: 0.10
Nodes (23): anime(), details(), discover(), GENRE_ANIMATION, GENRE_DOCUMENTARY, genres(), img(), list() (+15 more)

### Community 10 - "search.ts"
Cohesion: 0.16
Nodes (20): mergeTitles(), keyOf(), SearchOpts, SearchUpdate, unifiedSearch(), emit(), run(), internetArchiveProvider (+12 more)

### Community 11 - "internetArchive.ts"
Cohesion: 0.16
Nodes (19): baseName(), candidatesFromMetadata(), canPlay(), episodeFromName(), findItem(), first(), groupVideos(), IaDoc (+11 more)

### Community 12 - "registry.ts"
Cohesion: 0.15
Nodes (28): checkProvider(), enabledProviders(), Health, health, isEnabled(), pingUrl(), ProviderInfo, ProviderKind (+20 more)

### Community 13 - "HlsEngine"
Cohesion: 0.10
Nodes (7): markCodecBad(), HlsEngine, policy(), retry(), levelLabel(), capIndex(), Governor

### Community 14 - "jellyfin.ts"
Cohesion: 0.13
Nodes (20): mbTrack(), uni(), authHeader(), chapterSegments(), itemPath(), jellyfinEpisodes(), jellyfinLogin(), JfItem (+12 more)

### Community 16 - "providers.ts"
Cohesion: 0.09
Nodes (25): audioPlayer, L, Repeat, AUDIO_FORMATS, canPlayAudio(), clean(), first(), IA_MUSIC_FILTER (+17 more)

### Community 17 - "plex.ts"
Cohesion: 0.16
Nodes (22): hasTmdb(), deviceId(), heightForBitrate(), itemToTitle(), jellyfinItem(), snapTarget(), guid(), matchPlex() (+14 more)

### Community 18 - "catalog.ts"
Cohesion: 0.31
Nodes (13): first(), getDetails(), getEpisodes(), publicDomainRows(), seasonsOf(), docToTitle(), iaEpisodes(), iaMetadata() (+5 more)

### Community 19 - "controller.ts"
Cohesion: 0.14
Nodes (16): classify(), Listener, NetSnapshot, networkMonitor, Sample, ControllerEvents, ControllerOpts, PlayerPhase (+8 more)

### Community 20 - "readJson"
Cohesion: 0.15
Nodes (9): readJson(), createOutbox(), save(), Listener, Rec, RemoteRow, SyncState, SyncStatus (+1 more)

### Community 22 - "capabilities.ts"
Cohesion: 0.26
Nodes (11): cache, cachedDecodeInfo(), CodecFamily, codecFamily(), DecodeInfo, decodeInfo(), EFFICIENCY, isCodecBad() (+3 more)

### Community 24 - "core/types.ts"
Cohesion: 0.14
Nodes (16): directProvider, offlineProvider, ProviderAdapter, ProviderCapabilities, ResolveContext, ContentRef, DownloadOption, Episode (+8 more)

### Community 26 - "libraries.ts"
Cohesion: 0.17
Nodes (15): commonsCandidates(), CommonsDerivative, commonsFind(), CommonsInfo, commonsLicenceAllowsCopy(), commonsLicense(), commonsProvider, commonsTitleName() (+7 more)

### Community 27 - "SyncEngine"
Cohesion: 0.19
Nodes (3): Outbox, Remote, SyncEngine

### Community 28 - "downloads.ts"
Cohesion: 0.08
Nodes (42): cancelDownload(), clearHistory(), controllers, deleteFile(), downloadedUrl(), DownloadEntry, DownloadMeta, downloads (+34 more)

### Community 29 - "getJson"
Cohesion: 0.29
Nodes (11): tmdb(), chain, coverArt(), mbSearch(), get(), throttled(), iaAlbum(), getJson() (+3 more)

### Community 30 - "SyncedMap"
Cohesion: 0.22
Nodes (3): toggleWatchlist(), clock(), SyncedMap

### Community 31 - "serverSync.ts"
Cohesion: 0.18
Nodes (17): fetchWithTimeout(), HttpError, mb(), mbReportProgress(), mbResumeItems(), plexClientHeaders(), plexCreatePin(), plexDiscoverServers() (+9 more)

### Community 32 - "Settings.tsx"
Cohesion: 0.39
Nodes (6): Profile(), fmtBps(), PlaybackSection(), Settings(), TmdbSection(), save()

### Community 33 - "native.ts"
Cohesion: 0.38
Nodes (4): isNative(), nativeOAuth(), OAUTH_REDIRECT, startNative()

### Community 34 - "inspect.ts"
Cohesion: 0.17
Nodes (17): inspectLink(), isLocalHost(), LinkReport, LinkTrack, mediaElementCheck(), SafeUrl, sanitizeUrl(), guessProtocol() (+9 more)

### Community 35 - "Details.tsx"
Cohesion: 0.18
Nodes (17): redactUrl(), addMyLink(), linkKey(), MyLink, myLinks, myLinksProvider, removeMyLink(), refTitleKey() (+9 more)

### Community 36 - "engines.ts"
Cohesion: 0.21
Nodes (12): EngineDeps, engineFor(), FatalHandler, hasMSE(), nativeHls(), Advice, BufferPlan, bufferPlan() (+4 more)

### Community 37 - "sources/engine.ts"
Cohesion: 0.20
Nodes (13): ProviderState, ProviderStatus, rank(), SessionOpts, SessionState, Variant, ProbeResult, clamp() (+5 more)

### Community 38 - "Profile.tsx"
Cohesion: 0.32
Nodes (12): accountError(), backendConfig(), backendFromBuild(), redirectUrl(), setRuntimeBackend(), signInWithGoogle(), signOut(), supabase() (+4 more)

### Community 39 - "Persisted"
Cohesion: 0.18
Nodes (7): authFor(), hostAuth, recordHealth(), Persisted, addUsage(), monthUsage(), usage

### Community 40 - "Player.tsx"
Cohesion: 0.20
Nodes (11): RankedSource, fmtBps(), SourceList(), statusText(), useSession(), fmt(), fmtBps(), Menu (+3 more)

### Community 41 - "Player"
Cohesion: 0.33
Nodes (10): Player(), onTouchEnd(), onTouchMove(), onTouchStart(), seekBy(), setRate(), toggleFs(), togglePip() (+2 more)

### Community 42 - "stats.ts"
Cohesion: 0.39
Nodes (8): combinedReliability(), empty(), getStats(), recordOutcome(), reliability(), SourceStats, sourceStats, statsKeys()

## Knowledge Gaps
- **3 isolated node(s):** `Background`, `Interactive`, `Playback`
  These have ≤1 connection - possible missing edges. (Counts symbols only; 223 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **8 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `StreamCandidate` connect `core/types.ts` to `Details.tsx`, `PlaybackController`, `engines.ts`, `sources/engine.ts`, `SourceSession`, `Player.tsx`, `probe.ts`, `internetArchive.ts`, `HlsEngine`, `jellyfin.ts`, `plex.ts`, `controller.ts`, `NativeEngine`, `libraries.ts`, `serverSync.ts`?**
  _High betweenness centrality (0.059) - this node is a cross-community bridge._
- **Are the 2 inferred relationships involving `Player()` (e.g. with `.destroy()` and `.stats()`) actually correct?**
  _`Player()` has 2 INFERRED edges - model-reasoned connections that need verification._
- **What connects `Background`, `Interactive`, `Playback` to the rest of the system?**
  _3 weakly-connected nodes found - possible missing edges._
- **Should `Music.tsx` be split into smaller, more focused modules?**
  _Cohesion score 0.052307409450266594 - nodes in this community are weakly interconnected._
- **Why does `PlaybackController` connect `PlaybackController` to `Player.tsx`, `Player`, `NetworkMonitor`, `controller.ts`, `core/types.ts`?**
  _High betweenness centrality (0.057) - this node is a cross-community bridge._
- **Should `state.ts` be split into smaller, more focused modules?**
  _Cohesion score 0.07149758454106281 - nodes in this community are weakly interconnected._
- **Why does `NetworkMonitor` connect `NetworkMonitor` to `Music.tsx`, `PlaybackController`, `engines.ts`, `sources/engine.ts`, `probe.ts`, `tmdb.ts`, `controller.ts`, `downloads.ts`?**
  _High betweenness centrality (0.040) - this node is a cross-community bridge._