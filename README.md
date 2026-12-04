# THE SMILE

A psychological horror mod for Minecraft Java 1.21.1 (Fabric). It is not a monster
that spawns and runs at you. It is an intelligence that lives in the world: it
watches, it remembers where you go, and it occasionally makes its presence known in
ways you cannot quite prove.

It is also playable on Android through DroidBridge Launcher, as a normal Fabric mod
jar.

## Requirements

- Minecraft Java **1.21.1**
- **Fabric Loader** 0.16+ and **Fabric API** 0.116+ for 1.21.1
- Java **21**
- No other mods, no external services, no API keys. Everything is offline.

## Build

```bash
./gradlew build
```

Output: `build/libs/thesmile-1.0.0.jar` (code, skins, synthesised sounds). Nothing is downloaded at runtime.

## Install (desktop)

1. Install Fabric 1.21.1.
2. Put `thesmile-1.0.0.jar` and Fabric API in `.minecraft/mods/`.
3. Launch. Nothing spawns until a world has been played for a while.

## Install (DroidBridge Launcher, Android)

1. In DroidBridge Launcher, create an instance for **Minecraft 1.21.1 exactly**
   (not 1.21.4 or any other 1.21.x) with **Fabric Loader 0.16 or newer**, and
   select a **Java 21** runtime (Java 17 will not run 1.21.1).
2. Install **Fabric API for 1.21.1** (version `0.116.x+1.21.1`) into that instance.
   Without it the game closes straight back to the launcher.
3. Copy only `thesmile-1.0.0.jar` into the instance's `mods` folder (the launcher's
   *Open folder → mods*, or import the jar from storage). Do **not** put the
   downloaded `THE_SMILE_final.zip` or `thesmile-source.zip` in `mods`.
4. Launch the instance. On a phone the mod's colour grade is off by default
   (see below), so it runs on exactly the renderer the launcher already uses.

If it still closes back to the launcher, see
[docs/README_DROIDBRIDGE_INSTALL.md](docs/README_DROIDBRIDGE_INSTALL.md#if-the-game-closes-back-to-the-launcher)
for where the log is and what each message means.

No APK is produced by this project: DroidBridge (like other Java launchers) runs
the desktop mod jar directly. The deliverable is the jar above.

## Playing it

Nothing needs to be configured. Start a survival world and play normally: the
first minutes are quiet, then the book turns up near you. Everything after that
follows from what you do with it.

`config/thesmile.json` holds the tunables (`enabled`, `intensity`,
`graceSeconds`, `quietMinutesAfterEncounter`, `hudEffects`, `shader`,
`shaderStrength`, `shaderOnMobile`, `redNights`, `volume`, `debug`). The defaults are the intended
experience; new settings are written into an existing file automatically.

### The look: the mod's own shader

The mod ships its own colour grade (`assets/minecraft/shaders/program/thesmile_grade.fsh`,
driven by `SmileShader`). It is one full-screen pass with a few lines of maths
per pixel and no extra textures, so it costs about as much as vanilla's own
spectator effects. You do not need a shader pack, and it works alongside the
fog grade that was already there:

- **Morning and day**: warm, clear and a little more saturated: sunny and nice.
  Sunrise and sunset get a honey-coloured tint.
- **Night**: darker and cooler, with shadows pushed down and a soft vignette and
  film grain, but torchlight keeps its warm colour, so a lit room still feels safe.
- **When one of them is close**: the colour drains and goes cold and the corners
  close in.
- **Rituals and red nights**: everything sinks towards blood red.

It is built to never be the reason the game will not start:

- If the shader cannot load on a driver, it logs one warning and switches itself
  off for the session.
- On phone launchers (Android, or a GLES translation layer such as gl4es, LTW,
  ANGLE or MobileGlues, or a Mali / Adreno / PowerVR GPU) it stays off unless you
  set `"shaderOnMobile": true`, because those drivers can crash outright instead of
  reporting an error.
- While it is first being set up it leaves a marker file,
  `config/thesmile_shader_guard`, which it deletes once 120 frames have drawn
  cleanly. If the game ever dies in that window, the marker is still there on the
  next launch and the grade stays off. Delete the file to try again.

`"shader": false` turns it off everywhere, and `"shaderStrength"` (0 to 1) makes
it subtler. Every per-tick and per-frame hook of the mod is also fenced: if one
ever throws, it is logged once in full and skipped for that tick instead of
taking the game down.

### Red nights

From the point where Black starts warning, about one night in four the moon is
wrong. The world seed fixes which nights, and two never come in a row. The
picture and the fog go red as the light goes, a line in the chat and Black's
`NOT SAFE` announce it, encounters come about twice as fast, and White stops
being careful when it stalks you. No mob gets stronger and nothing in the world
changes. The morning after is always ordinary. `"redNights": false` turns them off.

Both entities and every item are in the creative tab **The Smile**, including a
spawn egg for each of them.

### Commands (operators only, for testing)

```
/smile status                     chapter, horror stage, tension, and why nothing is happening
/smile chapter <name>             jump to a chapter (runs what entering it does)
/smile encounter [name]           list encounters with their current scores, or run one now
/smile black                      put Black Smile somewhere you can see it
/smile white [phase]              the same for White Smile: spectral|complete|turning|hostile
/smile ask <text>                 what White Smile would answer to that, and the intent it heard
/smile ritual [first|second|seal] build a circle in front of you and give what it needs
/smile traces [undo]              list, or put back, every change they made to the world
/smile ending <1-4>               end the story (1 sealed, 2 understood, 3 joined, 4 margins)
/smile book | save | purge | reset
```

## The two of them

**Black Smile** — black body, glowing red eyes, a wide white grin, ears. It moves
like stop-motion: whole steps, then nothing. It is a guardian, not a monster. It
does not hurt you. It warns, in single words and gestures:
`NO`, `NOT HIM`, `HE LIES`, `STOP`, `BEHIND YOU`, `NOT SAFE`, `RUN`,
`YOU HELPED HIM`. It shakes its head, holds a palm up, points, looks behind you,
and steps between you and the other one. The word it chooses depends on what is
actually happening (who is near, what you are carrying, what you just did).
If a zombie is coming up behind you, or a creeper is lit, Black comes out of
hiding by itself, faces the danger, points at it and says `BEHIND YOU` or `RUN`.
It then checks whether you listened (did you turn round, did you get away) and
trusts you more or less for it. It shadows where you are *going*, not where you
are, and when White gets close it steps between you on its own.

**White Smile** — a white head with dark eyes and a dark grin on a body that
changes with the story:

| Phase | Look | Behaviour |
| --- | --- | --- |
| `spectral` | translucent, echoing, more solid each time you help it | friendly, asks for help, beckons |
| `complete` | a solid body after the second ritual | warm, persuasive, follows you |
| `turning` | wrong proportions, head held at the wrong angle | manipulative, stops answering straight |
| `hostile` | pale, stretched, reaching | stalks you, freezes when you look, reaches when close |

White, once hostile, hunts like something that knows you. It never moves while
you are looking at it; if you stare for long, it is somewhere else when you look
again. It keeps out of torchlight and away from anyone carrying a light. It
moves when you are busy (in a chest, mining, looking at the ground, running) and
holds still if you keep checking behind you, then creeps a little at a time. It
heads for where you will be, not where you are. And it listens: things you say
near it come back later, in its voice.

Both read the same `PlayerModel`, rebuilt from what you actually do: your
speed and heading, how often you spin round, whether you are busy, whether you
are lit, and what is sneaking up on you.

Each has its own brain (`BlackBrain`, `WhiteBrain`) and its own memory, saved
with the world: how often Black warned you and whether you struck it, how many
times you helped White, what it asked, what it is still waiting to hear back.

### Talking to White Smile

Type in normal chat while it is within 28 blocks. An offline intent classifier
(`IntentClassifier`, phrase and keyword based, no network, no API) sorts what you
said into intents (greeting, who are you, why help, refuse, agree, threaten,
mention Black, and so on), and `DialogueEngine` picks a line from `DialogueBank`
by intent, chapter, phase and what it remembers, never repeating a one-off line.
If it asked you something, your next message is read as the answer. Black
sometimes cuts in.

## The horror stages

The director tracks one stage per player, 1 to 8, from the chapter and from what
has happened:

1. **Uncertainty** — footsteps, digging, a whisper, nothing you can point at.
2. **Distant** — a figure among trees, at the end of a tunnel, in a cave.
3. **Environment** — a door left open, signs, something at home changed.
4. **Warnings** — Black Smile steps out and warns.
5. **Manipulation** — White Smile's requests have a shape.
6. **Betrayal** — it is whole, and it lied.
7. **Stalking** — it follows; it is always somewhere behind.
8. **Danger** — it can hurt you now.

### The encounter director

`EncounterDirector` keeps a tension value per player: it rises in the dark, at
night, underground and alone, and drains in daylight. When tension passes a
threshold that drops as the stage rises, and a quiet gap (also shorter at later
stages) has passed, it scores every encounter for the current situation and tries
them in a weighted random order until one can actually be staged. The 15
encounters, each with a minimum stage and its own cooldown:

`SILHOUETTE_TREES`, `CAVE_WATCHER`, `WINDOW_FIGURE`, `DOOR_AJAR`,
`FOOTSTEPS_BEHIND`, `DIGGING`, `TUNNEL_END`, `SIGN_AT_PLACE`, `HOME_CHANGED`,
`WHITE_OUTSIDE`, `BLACK_WARNING`, `VANISHING_FOLLOWER`, `WHISPER`, `PEEK`, `MIRROR`.

- **PEEK**: it finds a tree trunk or wall corner in front of you, stands behind
  it and leans out just far enough to be seen. Look at it properly and it ducks
  back.
- **MIRROR**: far off on open ground, it moves as you move, reflected. Walk at
  it and it walks at you, back away and it backs away, stop and it stops. When
  you look away it gains a little ground. Close enough to touch, it is gone.

It never repeats the last encounter, decays the weight of recent ones, prefers
warnings and distance when you are hurt, and records history and cooldowns in the
save. Nothing runs during the grace period, in peaceful, while you are dead or
spectating, or while a ritual is in progress.

### Changes to the world

Only doors, trapdoors and gates, a sign, or a single small object at your home.
Each change is recorded as a trace and put back automatically after a while
(`/smile traces undo` puts back all of them at once). Player builds are never
broken.

## The story

| Chapter | What happens |
| --- | --- |
| BEGINNING | *The Forgotten Ritual* turns up near you. |
| RITUAL | The book is a plain guide. One page near the end is torn: only *be careful-* is left. The next is ripped out to a stub. |
| FIRST_SUMMONING | Offer the items at the altar (one click gives a whole stack). One body rises with **two heads**, then tears in two. |
| WHITE_HELP | White Smile is incomplete and asks for help. Black Smile appears to warn. |
| VILLAGE | White marks two villagers. A Ritual Thread draws out **Villager Blood** and a **Villager Heart**; the villager is left *Hollow* for a while and then recovers. Nobody has to die. |
| BELL | A chest under a village bell. |
| CAVE | **The Forgotten Map** is a real explorer map with a red X on a real, generated cave. |
| SECOND_SUMMONING | The cave altar makes White Smile whole. |
| BETRAYAL | It is still friendly. It is also wrong. |
| TRUTH | It stops pretending. Black Smile guides you to the torn pages. |
| FINAL | The sealing, or giving it the book; then an epilogue that continues. |

The first ritual only needs ordinary things:

| What | How |
| --- | --- |
| Ritual Altar | 8 cobblestone around 1 raw iron |
| 4 Ritual Stones | cobblestone + coal, shapeless, gives 2 (craft twice) |
| Offering | 3 coal, 2 raw iron, 2 raw copper, 4 cobblestone |

Altogether: 14 cobblestone, 5 coal, 3 raw iron, 2 raw copper. Charcoal counts as
coal and cobbled deepslate as cobblestone. Place the altar, put one stone two
blocks away on each side, then right-click the altar holding each offering.

The book shows all of this in pictures: item icons next to the shopping list,
both crafting grids, the circle from above (with the empty block between altar
and stone crossed out) and a 3D view of the finished circle. They are glyphs in
the mod's own book font, drawn by `tools/build_book_pictures.py`. In the world,
placing the altar (or clicking it without enough stones) makes the empty stone
spots glow for ten seconds.

Later materials (Sealed Ash, Forgotten Bone, Pale Fragment, Bound Essence, Ritual
Thread, Hollow Relic) come from crafting recipes, mob drops, chests in the
generated structures and the village. Missing a chest or losing an item is
recoverable: quest progress is read from what you actually hold.

Four endings, chosen by what you did, not by a menu:

1. **Sealed** — sealed with Black Smile's help.
2. **Understood** — sealed, you heeded its warnings and never struck it.
3. **Joined** — you gave White Smile the book. It says it will see you tonight, and it does.
4. **Margins** — sealed, but a villager died on the way.

## Assets

- **Skins**: generated by `tools/build_character_skins.py` from the two reference
  images (128x128, laid out like a 64x64 player skin), with separate eye glow maps.
- **Sounds**: 46 sound events, all synthesised offline by
  `tools/build_horror_sounds.py` (layered noise, filters, envelopes, formant
  voices). No samples from anywhere else; every file is original.
- **Animation**: procedural, in `SmileBodyModel` / `VesselModel` (no GeckoLib):
  idle breathing, stop-motion walk, stalking stillness, head tilt and snap,
  appear and vanish distortion, reach, flinch, spectral float, and every warning
  gesture.
- **Particles**: spectral wisp, void ash, ritual glyph, plus vanilla dust, smoke
  and falling-dust particles tinted blood red for the rituals.
- **Ritual blocks**: drawn by `tools/build_demonic_blocks.py`: black stone and
  blood red, animated so the red pulses slowly. The altar top is a blood circle
  around a grin, and blood has run down its sides. The stones are basalt split
  by glowing cracks. In the world the altar weeps blood and the stones smoulder.
  While a ritual runs, a blood ring turns on the ground, embers crawl from each
  stone to the altar, black smoke rises, red falls into the circle, and the
  shader and fog turn red.
- **Shader**: `assets/thesmile/shaders/post/grade.json` and
  `assets/minecraft/shaders/program/thesmile_grade.{json,fsh}`. Post-effect
  programs can only be loaded from the `minecraft` namespace in 1.21.1, hence
  the `thesmile_` prefix; it overrides nothing.

## Verification

### Headless (dedicated server, the whole story)

```bash
THESMILE_QA_HEADLESS=1 ./gradlew runServer
```

Builds a test arena and a sealed cave, adds a real `ServerPlayerEntity` driven
by the actual director, and plays the story start to finish. The report goes to
`run/thesmile_qa_headless.txt`. Latest run: **191/191 checks passed**. It covers:

- Black Smile arriving, watching, warning (word and gesture), being struck and
  vanishing; White Smile following as a companion.
- All eight horror stages, the intent classifier, conversations, a pending
  question being answered, earshot, Black interrupting.
- Encounter scoring, every encounter forced on the surface and underground, no
  immediate repeats, a door left ajar and put back, home changed and restored,
  signs.
- The book (plain guide, the torn page, the ripped stub) and the new recipes;
  the first ritual with ordinary items (whole stacks, charcoal, cobbled
  deepslate);
- PEEK finding a trunk, leaning past its edge and ducking back when looked at;
  MIRROR walking towards a player who walks towards it; red nights (about one in
  four, never two in a row, active only at night and after the warning stage,
  announced once); the shader's day, night and blood maths; and the shader and
  blood-red ritual files being in the jar.
- The player model (prediction, turn-arounds, busy, light); Black warning about
  a real zombie behind the player and a lit creeper, coming out of hiding by
  itself, and intercepting White; White keeping out of torchlight, closing in
  once it is gone, remembering and quoting the player, and standing at the edge
  of sight as a companion.
- The first ritual (refused without a circle, the two-headed vessel,
  the split); torn pages; the village (marking, the thread, Hollow villagers
  recovering, a killing being noticed); the bell, the real map, the wrong place,
  the cave, the second ritual; the betrayal, the truth, Black's guidance, the
  danger phase and White's strike; the sealing and all four endings.
- Save and reload of all story state.
- Launch safety: the director never threw during the whole run, the jar asks
  for exactly Minecraft 1.21.1, and the client code has no desktop-only Java
  (`java.awt` / `ImageIO`, which phone Java runtimes do not have).
- Director cost (about 0.014 ms per tick) and the director starting an encounter
  by itself when left alone.

### Client (real rendering, screenshots)

```bash
THESMILE_QA=1 ./gradlew runClient --args="--quickPlaySingleplayer <world>"
```

Builds a set at dusk, then poses Black (close, far, at night, every warning
gesture), White in each phase, the vessel joined and splitting, Black stepping
between them, the particles and the static effect, and finally a live Black
warning with its AI running. Frames are read from the real framebuffer into
`run/screenshots/thesmile/`. It was run here under Xvfb with Mesa software
rendering: all 38 frames were captured with no errors, and they show both
faces matching the reference images, upright in every phase. `book_page_*.png`
open the book in hand: the item list, the crafting pictures, the circle from
above, the 3D view, the torn *be careful-* page and the ripped-out stub.
`23_altar_marks.png` shows an altar with two stones and the two empty spots
glowing. `24`–`27` show the same view with and without the colour grade, in the
morning and at night. `28_peek_behind_tree.png` shows the peek, `29_red_night.png`
a red night, and `30`/`31_ritual_blood*.png` the first ritual burning.

The same run wrote OpenAL's output to a WAV file through the `wave` driver
(`~/.alsoftrc`). That file has sound in 61 of its 88 seconds, with peaks at the
appear, warning and vanish moments, and the log shows no missing or failed mod
sounds. The audio was measured, not listened to.

The frames from the last run are in `docs/screenshots/`, and both reports are in
`docs/thesmile_qa_headless.txt` and `docs/thesmile_qa_client.txt`.

## Known limitations

- Rendering was checked with Mesa software OpenGL under Xvfb, not on a GPU. The
  colour grade is plain GLSL 1.50 in vanilla's post-effect format, so it should
  behave the same, but it has not been measured on real hardware or on Android
  (DroidBridge). On phones it is off by default for that reason. The mod itself was
  launched in a real Fabric 1.21.1 client (Loader 0.16.14, Fabric API 0.116.19)
  as a player would, including with a simulated phone launcher, and joined a
  world each time without errors; it has not been run on an actual phone.
- The colour grade is applied before the hand is drawn, so your hand and held
  item are not graded.
- The sounds are synthesised offline. They are original, but they are not
  studio-recorded foley.
- Dialogue is a classifier and a written line bank, not a language model. It
  understands the phrasings it was written for, and answers anything else in
  character without really understanding it.
- Multiplayer: each player has their own story, chapter and stage. The two
  entities are per-player, so two players near each other can each see their
  own Black or White.
- The sealing ritual and the epilogue are short compared with the middle of the
  story.
- `legacy/` contains the earlier prototype from this repository and is not
  compiled or included in the jar.
