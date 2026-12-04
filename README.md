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

1. In DroidBridge Launcher, create an instance for **Minecraft 1.21.1** with
   **Fabric** and select a **Java 21** runtime (Java 17 will not run 1.21.1).
2. Install **Fabric API** for 1.21.1 into that instance.
3. Copy `thesmile-1.0.0.jar` into the instance's `mods` folder (the launcher's
   *Open folder → mods*, or import the jar from storage).
4. Launch the instance. It runs on the renderer the launcher already uses; there
   are no shaders, no custom OpenGL, and no client-side native code, so nothing
   extra is required.

No APK is produced by this project: DroidBridge (like other Java launchers) runs
the desktop mod jar directly. The deliverable is the jar above.

## Playing it

Nothing needs to be configured. Start a survival world and play normally: the
first minutes are quiet, then the book turns up near you. Everything after that
follows from what you do with it.

`config/thesmile.json` holds the tunables (`enabled`, `intensity`,
`graceSeconds`, `quietMinutesAfterEncounter`, `maxEntities`, `hudEffects`,
`volume`, `debug`). The defaults are the intended experience.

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

**White Smile** — a white head with dark eyes and a dark grin on a body that
changes with the story:

| Phase | Look | Behaviour |
| --- | --- | --- |
| `spectral` | translucent, echoing, more solid each time you help it | friendly, asks for help, beckons |
| `complete` | a solid body after the second ritual | warm, persuasive, follows you |
| `turning` | wrong proportions, head held at the wrong angle | manipulative, stops answering straight |
| `hostile` | pale, stretched, reaching | stalks you, freezes when you look, reaches when close |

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
them in a weighted random order until one can actually be staged. The 13
encounters, each with a minimum stage and its own cooldown:

`SILHOUETTE_TREES`, `CAVE_WATCHER`, `WINDOW_FIGURE`, `DOOR_AJAR`,
`FOOTSTEPS_BEHIND`, `DIGGING`, `TUNNEL_END`, `SIGN_AT_PLACE`, `HOME_CHANGED`,
`WHITE_OUTSIDE`, `BLACK_WARNING`, `VANISHING_FOLLOWER`, `WHISPER`.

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
| RITUAL | The book is a plain guide: altar, four stones, what to offer and where to find it. |
| FIRST_SUMMONING | Offer the items one at a time. One body rises with **two heads**, then tears in two. |
| WHITE_HELP | White Smile is incomplete and asks for help. Black Smile appears to warn. |
| VILLAGE | White marks two villagers. A Ritual Thread draws out **Villager Blood** and a **Villager Heart**; the villager is left *Hollow* for a while and then recovers. Nobody has to die. |
| BELL | A chest under a village bell. |
| CAVE | **The Forgotten Map** is a real explorer map with a red X on a real, generated cave. |
| SECOND_SUMMONING | The cave altar makes White Smile whole. |
| BETRAYAL | It is still friendly. It is also wrong. |
| TRUTH | It stops pretending. Black Smile guides you to the torn pages. |
| FINAL | The sealing, or giving it the book; then an epilogue that continues. |

Materials (Sealed Ash, Forgotten Bone, Pale Fragment, Bound Essence, Ritual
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
- **Particles**: spectral wisp, void ash, ritual glyph.

## Verification

The project builds and is tested headlessly against a live dedicated server, because
the verification container has no GPU and therefore no OpenGL 3.2 context.

```bash
THESMILE_QA_HEADLESS=1 ./gradlew runServer
```

It creates a flat arena and a sealed two-chamber cave, spawns a real player entity,
runs the actual brain and director, and writes `run/thesmile_qa_headless.txt`. The
last run: **100/100 checks passed, 0 exceptions**, covering

- spawn, freezing while observed, moving only while unobserved,
- memory of sightings, stalking distance and movement,
- interference with a hidden trapdoor,
- hunting and the grab, memory surviving save/reload,
- presence and attention,
- place memory (visits, mining, building) surviving a world save and reload,
- a body placed in sight at the edge of a sightline and removed on its own,
- roof/presence/particle/digging events,
- underground detection, cave sign placement and sign text,
- chat output, material footstep resolution and sound scheduling,
- the whole story: book pickup and open, material gathering, altar and cave
  altars, both rituals and both chapter jumps, the village quest, the bell
  chamber and The Forgotten Map, White Smile, the betrayal, warnings,
  dialogue delivery, story persistence across a save and reload, and the ending,
- the book landing in front of the player, inside the view and within 4.5 blocks,
- the book surviving a death exactly once and coming back if it was completely
  gone,
- the glow of the ritual stones and the altar, the five new sounds, and the
  automatic grade (night closes the fog in, morning is open and warm, noon is
  neutral, night air stays a cool blue rather than flat black).

Not verified, and not claimed: rendering, HUD effects, animation timing and the
audio mix have never been seen or heard, because no graphical client can start in
this environment.

For a machine with a display, a client-side scenario harness exists that captures
real screenshots at exact moments:

```bash
THESMILE_QA=1 ./gradlew runClient --args="--quickPlaySingleplayer <world>"
```

Screenshots are written to `run/screenshots/thesmile/`.

## Limitations

- World manipulation is deliberately limited to doors, trapdoors, gates, levers,
  sound and cave signs. It never breaks player builds and never edits blocks you
  placed.
- Unnatural tunnel generation is not implemented. Carving new geometry near an
  arbitrary base risks destroying builds, which the design forbids; caves are
  used instead of rewritten.
- `legacy/` contains the earlier prototype from this repository and is not
  compiled or included in the jar.
