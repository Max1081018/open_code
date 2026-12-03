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

Output: `build/libs/thesmile-1.0.0.jar` (~250 KB — code, four skins, eleven
synthesised sounds, icon). Nothing is downloaded at runtime.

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

```
/give @s thesmile:smile_spawn_egg
```

or, with cheats:

```
/smile summon                  put one somewhere you cannot see
/smile info                    what it currently knows and feels
/smile places                  where it thinks you live, mine and build
/smile state OBSERVE|STALK|DECEIVE|INTERFERE|HUNT|RETREAT
/smile event SILHOUETTE|TUNNEL|ROOF|DIG|DOOR|WINDOW|SIGN|CHAT|PARTICLE|PRESENCE
/smile sign                    leave writing in a nearby cave
/smile escalate 0-100          set its attention toward you
/smile quiet <minutes>         force a quiet period
/smile ghost                   one unexplained event, immediately
/smile glitch                  a brief screen disturbance
/smile save                    write its memory to disk now
/smile reset | /smile clear
```

`config/thesmile.json` holds every tunable. The defaults are the intended
experience; you never need to open it.

## What is in it

### The body

Vanilla player proportions, vanilla 64×64 skin layout, black body, glowing red
eyes and a white notched grin. Four skins are the entire facial animation (red,
white, blink, no face), rendered emissively so the face stays visible with no light
at all. The renderer builds the pose every frame: walk/run blend, a still pose, a
lean-and-peek pose, head tracking with slow scanning and rare twitches.

### The intelligence

`SmileBrain` is a decision loop, not a mob AI: perceive → remember → decide → act,
across seven behaviours. It freezes when you look straight at it, moves only when
you do not, closes distance while you look away, uses cover when you sweep the area,
opens doors out of sight, and hunts only when pressure, darkness and distance all
line up. It can lose you: hunting follows a last-known position, and if that fails
it retreats and leaves.

`SmileMemory` (on the entity, in NBT) holds last-seen position, a lossy map of where
you spend time, how often you looked for it, whether you hide indoors, and how many
times you approached it.

`SmilePlaces` (in the world save, per player) is the long memory: places you visit,
places you mine, places you build. Broken blocks and placed blocks feed it directly
through Fabric's interaction events. It is written to
`<world>/thesmile_state.json` and reloaded on start.

### The director

`SmileDirector` paces everything per player: attention rises in darkness, at night,
underground and indoors, drains in daylight; encounters cost quiet periods (default
6 minutes); bodies are capped; a session's first minutes are safe. Nothing is
scripted to a fixed timetable — the director rolls rarely, and most rolls do nothing
at all.

### The events

`SmileEvents` is a weighted table with per-event cooldowns (6–25 minutes) and
context conditions, and it never repeats the same trick twice in a row:

- **SILHOUETTE** — a body at the edge of sight that removes itself.
- **TUNNEL** — something standing further down the cave you are in.
- **ROOF** — footsteps on the roof above you.
- **DIG** — digging from a direction with no tunnel in it.
- **DOOR** — a door, trapdoor, gate or lever moved where you cannot see it.
- **WINDOW** — dust and pressure outside a window at night.
- **SIGN** — cave writing.
- **CHAT** — one short line, in the dark, alone.
- **PARTICLE**, **PRESENCE** — dust or air where nothing is standing.

### Sound

Sixteen synthesised sounds plus the world's own block sounds: footsteps use the
actual step sound of the block being walked on, are scheduled as a rhythm rather
than played instantly, and attenuate with distance (nothing at 32 blocks). Roof
steps come from the roof. Cave digging uses the stone break sound at a hidden
position. Silence is used deliberately — a state change is not always announced.
The two rituals have their own sounds (the altar waking up and the second
summoning), the book makes a page turn when it is opened, and the day itself has
two sounds: dawn and nightfall.

### Caves

Underground is detected from sky light, block light and depth. Caves can produce
writing (`SmileSigns`, fourteen lines, never visible from where you stand), distant
digging and placement sounds, and appearances deeper in the tunnel you are already
in. Signs are rare and placed only in real, dark, reachable cave space.

### Chat

`SmileChat` sends one of fourteen short lines, at most once every 4 minutes to
2 hours, only when you are alone and in the dark, and only after it has seen you
before. Most sessions get nothing.

## The story: two entities, one ritual

The expansion is a full multi-chapter story played in a normal survival world. It is
not a cutscene: every step is an item, a recipe, a structure, a spawned body, a
queue of dialogue lines or a saved story flag.

**Black Smile** is the original body you already know. Its model, textures,
proportions, red eyes and white grin are unchanged. It is quiet, it watches, it
warns — and its warnings are almost unreadable.

**White Smile** is new: a solid white head with dark eyes and a dark grin, on a
spectral, translucent body (the exact negative of the black face), its own model,
its own animations, its own brain and its own dialogue.

```
/smile story          the chapter, the flags and what it currently wants
/smile quests         the material quest and the village quest
/smile materials      the six ritual materials you carry
/smile chapter <n>     jump to a chapter (1..10) for testing
/smile altar          build a ritual altar where you look
/smile ruin            build the buried ruin where you look
/smile bell            build a bell chamber where you look
/smile betray         trigger the late-story turn
/smile ending <0-3>    pick a final direction
```

| Chapter | What happens |
| --- | --- |
| 1 RITUAL | A book, *The Forgotten Ritual*, lies near the first spawn. Walking over it opens it. |
| 2 FIRST_SUMMONING | The altar accepts six materials. Two heads share one body, then separate. |
| 3 WHITE_HELP | White Smile starts to talk, and asks for help. |
| 4 VILLAGE | Farmers marked with the pale ritual. Villager Blood and a Villager Heart. |
| 5 BELL | A chest under a village bell holds The Forgotten Map. |
| 6 CAVE | The map points to a real, built ritual cave somewhere in the world. |
| 7 SECOND_SUMMONING | The cave altar finishes what the first ritual started. |
| 8 BETRAYAL | It becomes physical, then silent. Then it stops answering. |
| 9 FINAL | Black Smile returns. The warnings become plain. |
| 10 ENDING | Four different directions, chosen by what you actually did. |

The six materials — Sealed Ash, Forgotten Bone, Pale Fragment, Bound Essence,
Ritual Thread and Hollow Relic — are real items from real sources (mining, mobs,
structures, village trades) and are used in real recipes at the Ritual Altar. The
book and map are ordinary written books in the real book screen. The book is
recovered if it is destroyed. The story cannot be permanently soft-locked.

*The Forgotten Ritual* itself starts as a plain tutorial: numbered steps, four
ASCII pictures (the six things, where each comes from, the altar, the room and the
steps), and a troubleshooting page. It never names what the ritual actually
contains; those pages only appear once the player has reached that chapter.

Every ritual material carries its own bright colour, and the ritual stones and the
altar give off light (6 and 11), so a room you built is still readable with no
torches at all. The book is always dropped two blocks in front of the player, at
their own eye level and inside their view, and it is never lost: on death it is
taken back out of the drop pile and returned to the inventory, exactly once.

The two entities run two separate decision loops (`SmileBrain` for Black,
`WhiteSmileBrain` for White) with separate memory, cooldowns and dialogue state.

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
