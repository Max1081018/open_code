# Development notes

## Building

```bash
./gradlew clean build
```

The jar ends up in `build/libs/thesmile-1.0.0.jar`. Always build with `clean`. A plain incremental build can leave files from older versions inside the jar.

Requirements for building are the same as for playing: Minecraft 1.21.1, Fabric Loader 0.16+, Fabric API 0.116+ and Java 21. Mod Menu 11.0.3 is only needed at compile time and is optional at runtime.

There's no AI model and no internet connection involved anywhere. It's ordinary game code, so it works offline and costs next to nothing per tick, which matters on phones.

## Config file

`config/thesmile.json`: `enabled`, `invulnerable`, `intensity` (0.1 to 4), `graceSeconds`, `quietMinutesAfterEncounter`, `hudEffects`, `shader`, `shaderStrength` (0 to 1), `shaderOnMobile`, `redNights`, `welcomeSign`, `volume`, `debug`.

## How it decides what to do

`EncounterDirector` checks every second. Tension builds while you're in the dark, at night, underground or alone, and once it's high enough and enough time has passed since the last thing, it picks one encounter by weight.

The weights depend on where you are, what happened recently (it never repeats the last one, and each has its own cooldown), and on you:

- If you keep spinning round to check behind you, you get fewer things from behind and more in front of you.
- If you never check, more comes from behind.
- With a chest or furnace open, your back is to the room. That's when it steps in behind you.
- After each encounter it watches for about twelve seconds. If you turned round, started running or froze, that encounter counts as having worked, and it gets picked more often for you. This is saved per player (`reactions` in the save file).

There are always a few minutes between things (more on the surface in daylight), and never too long in the dark without anything. The gaps get shorter as the days go by.

`SmileTricks` holds the encounters that react while they happen: the footsteps that copy yours, the staring animals, and the chest lid. The animals get a temporary AI goal (an access widener opens `MobEntity.goalSelector` for this). The goal turns itself off after a few seconds and goals are never saved, so nothing sticks to the animal. The chest only gets its lid animation sent, its contents are never touched.

Everything that changes blocks goes through `SmileTraces`, which records the original block and puts it back later. If 96 changes are already waiting to be put back, nothing else is changed until some of them are. A torch is only swapped for a red one when nothing around it reacts to redstone (doors, pistons, TNT, lamps, rails, dust or anything with a block entity), because a lit redstone torch powers what's next to it. Turning the mod off in the settings puts everything back within five seconds.

## How it looks

Red nights tint the game's own sky, fog and cloud colours through two small client mixins (`BackgroundRendererMixin`, `ClientWorldMixin`), so they look the same on phones. The night filter is one post-shader pass (`thesmile_grade.fsh`) that leaves daytime alone. When it's off or blocked, the dark edges use Minecraft's own vignette texture.

## Tests

### Headless

```bash
THESMILE_QA_HEADLESS=1 ./gradlew runServer
```

Runs a fake player through the days on a real dedicated server and writes the results to `run/thesmile_qa_headless.txt`. The latest report is in [thesmile_qa_headless.txt](thesmile_qa_headless.txt).

### Client screenshots

```bash
THESMILE_QA=1 ./gradlew runClient --args="--quickPlaySingleplayer qa"
```

Renders a set of scenes and saves screenshots to `run/screenshots/thesmile/`. Copies are in [screenshots/](screenshots/). In this repo they were taken under Xvfb with Mesa software rendering.

## Assets

- Icon: `tools/build_icon.py`
- Skins: `tools/build_character_skins.py` (256x256). Black Smile's face was traced from the reference picture.
- Sounds: none are shipped. `sounds.json` points every event at Minecraft's own sound files with its own pitch and volume, see [SOUNDS.md](../SOUNDS.md).
- Animation is procedural (`SmileBodyModel`), no extra libraries.

## Known limitations

- Rendering was only checked with Mesa software OpenGL, not on a real GPU or a real phone.
- The colour grade is applied before your hand is drawn, so your hand and held item aren't graded.
- Chat answers are keyword rules and a list of lines. They answer anything but don't understand everything.
- In multiplayer each player has their own days, stage, and their own pair of them.
- Worlds from an older version of the mod log warnings about the removed ritual blocks. Minecraft replaces them with air and the world loads fine.
- `legacy/` is an old prototype and isn't compiled into the jar.
