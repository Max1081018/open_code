# THE SMILE

A psychological horror mod for Minecraft Java 1.21.1 (Fabric). There is nothing to
summon and nothing to craft. Two of them are simply in the world from the moment
you join, and they get worse as the days go by.

- **Black Smile**: black, ragged, two ears, red eyes, a wide blocky grin. It
  watches, and it warns you, on signs, in red capitals, because it knows what is
  coming.
- **White Smile**: pale and friendly. It does not come at once. It arrives late,
  on its own night, far away and barely there, and from then on it comes closer.

It runs on Android through DroidBridge Launcher as an ordinary Fabric mod jar.

## Requirements

- Minecraft Java **1.21.1**
- **Fabric Loader** 0.16+ and **Fabric API** 0.116+ for 1.21.1
- Java **21**
- No other mods, no internet, no accounts, no API keys. Everything runs offline
  inside the game.

## Build

```bash
./gradlew clean build
```

Output: `build/libs/thesmile-1.0.0.jar` (code, skins, sounds, shader). Use
`clean`: a plain incremental build can keep files from older versions in the jar.

## Install (desktop)

1. Install Fabric for 1.21.1.
2. Put `thesmile-1.0.0.jar` and Fabric API in `.minecraft/mods/`.
3. Optional: add **[Mod Menu](https://modrinth.com/mod/modmenu)** for 1.21.1
   (`modmenu-11.0.x`; a copy is in the download ZIP under `optional/`). It gives
   the title screen a **Mods** button, where THE SMILE shows with its icon,
   description and a **Configure** button.
4. Start a world and play. A few seconds after you join, a sign stands in front
   of you: that is how you know it is running.

## Install (DroidBridge Launcher, Android)

1. In DroidBridge Launcher, create an instance for **Minecraft 1.21.1 exactly**
   with **Fabric Loader 0.16 or newer** and a **Java 21** runtime.
2. Install **Fabric API for 1.21.1** (`0.116.x+1.21.1`) into that instance.
3. Copy only `thesmile-1.0.0.jar` into the instance's `mods` folder. Do **not**
   put `THE_SMILE_final.zip` or `thesmile-source.zip` in `mods`.
4. Launch. On a phone the post shader is off by default, but the night look
   still comes through (see below).

If it closes back to the launcher, see
[docs/README_DROIDBRIDGE_INSTALL.md](docs/README_DROIDBRIDGE_INSTALL.md#if-the-game-closes-back-to-the-launcher).

## How it plays

Nothing has to be configured or done. Play survival normally.

### The welcome sign

A few seconds after you join a world, a sign stands a few blocks in front of
you, in White Smile's small handwriting, its letters glowing so you can read it
at night: *welcome to the smile :)* the first time, *welcome back* and your name
after that. It is how you know the mod is running. Read it, look away for a few
seconds, and look back: the first time, it says *now you can't leave :)*. On
later visits that happens about one time in three, with other words. It goes up
only on open floor you can see, never replaces anything, and takes itself away
after three minutes. `"welcomeSign": false` turns it off.

The haunting follows **days lived in the world and minutes actually played,
both together**, so sleeping through nights does not rush it and leaving the
game open does not either. `intensity` in the config scales both.

| Stage | From | What can happen |
|---|---|---|
| Uncertainty | first join | a figure between the trees, footsteps behind you, digging nearby, a door you closed standing open |
| Distant | day 1, 15 min | something at the end of a tunnel, at a window, peeking round a tree, breathing behind you, a follower that is gone when you turn |
| Environment | day 2, 30 min | a sign where you were, knocking on your walls, your home slightly changed, something far off copying your moves |
| Warnings | day 3, 45 min | Black Smile starts to warn you |
| Arrival | day 5, 75 min | **the white one arrives**, at night only |
| Closer | day 7, 100 min | it comes nearer every time you look away; torches go out one by one |
| Stalking | day 9, 125 min | it hunts |
| Danger | day 12, 160 min | everything, more often |

The stage is held at *Arrival* until White Smile has actually been seen: it
never skips its own entrance.

### White Smile comes late

On a night after day 5 (and over an hour played), late in the night, it is
simply there: 28 to 40 blocks away, standing still, faint (about half solid).
It does not move while you look at it. Walk towards it and it is gone. For the
first nights it only watches; each night it is a little more solid. From day 7
it turns: every time you look away it is closer, and if it reaches you the
screen floods red and it vanishes. From day 9 it hunts. Light keeps it at a
distance; standing in the dark, distracted, does not.

### Black Smile

Black watches from a distance and does not move while observed. When something
is wrong it comes out of hiding by itself: it points behind you at the zombie
you did not see, holds up a palm at a lit creeper, or steps between you and
White. It warns with its hands and with signs, never in chat. Hit it and it
flinches, remembers, trusts you less, and leaves. Some mornings it is standing
by your bed when you wake up, just out of sight, and gone when you look.

### Pacing: no spam, no long dead air

An encounter director picks one thing at a time from about eighteen, by how
tense you already are, where you are (underground, at home, alone, in the dark),
and what happened recently. It never repeats the last one, and each has its
own cooldown. There are at least about 5 minutes between things (twice that on
the surface in daylight) and at most about 13 minutes in the dark before
something happens. The gaps shrink as the days go by.

### They only write

Neither of them talks, whispers, hums or laughs, and nothing is ever written in
chat. Everything they say is left on a **sign** somewhere you will find it (out
of sight, often behind you), and it disappears again later. Black writes short
warnings in red capitals on dark wood. White writes small, friendly, wrong
things on pale birch.

If you type in chat, now and then one of them answers, on a sign, minutes
later, never at once, and only occasionally (in testing about one message in
three, and never more than one answer in fifteen minutes). It remembers what you
said. Saying hello gets *DON'T ANSWER IT* from Black, or *hi* and your name from White;
asking where it is gets *BEHIND YOU*.

### Changes to the world

Everything they do to your world is temporary and recorded: an opened door, a
torch that burns red, a sign, torches put out. Each change puts itself back
after a few minutes, and `/smile traces undo` puts everything back at once.
They never break or take anything of yours.

### Red nights

From the Warnings stage, about one night in four the moon is wrong (never two
in a row). The picture and fog go red as the light goes, a sign announces it,
encounters come faster, and White stops being careful. The morning after is
ordinary. `"redNights": false` turns them off.

## The look: dark nights like an old recording

The mod has its own colour grade
(`assets/minecraft/shaders/program/thesmile_grade.fsh`), one full-screen pass
with a few lines of maths per pixel:

- **Morning and day**: warm, clear and sunny.
- **Night**: most of the colour drained out, a cold blue-green cast in the
  shadows, darks pushed down, film grain and a closing vignette, like an old
  creepypasta recording. Torchlight keeps its warm colour, so a lit room still
  feels like shelter. The fog closes in to about 48 blocks and turns a dark
  blue-grey, so the distance is murky, not black.
- **When one of them is close**: colder, tighter corners, heavier grain, and a
  thin line of tape interference that jumps around the picture.
- **Red nights, and when it reaches you**: blood red.

On phones the post shader is off by default, because some phone GL drivers
crash on post shaders instead of reporting an error. The night look is then
drawn with plain screen rectangles instead: a cold, faint darkening and soft
dark corners at night, and nothing by day. `"shaderOnMobile": true` tries the
real shader anyway. If it ever kills the game while starting, a marker file
(`config/thesmile_shader_guard`) keeps it off on the next launch; delete it to
try again.

## Settings

With Mod Menu installed: **Mods → THE SMILE → Configure**. There are switches
and sliders for the haunting itself, intensity (patient, normal, cruel,
relentless), red nights, screen effects, the welcome sign, the night colour
grade and its strength, the grade on phones, and sound volume. Each one explains
itself when you point at it, and **Reset to defaults** puts everything back.
Changes apply at once.

Without Mod Menu, the same settings are in `config/thesmile.json`: `enabled`,
`invulnerable`, `intensity` (0.1 to 4), `graceSeconds`,
`quietMinutesAfterEncounter`, `hudEffects`, `shader`, `shaderStrength` (0 to 1),
`shaderOnMobile`, `redNights`, `welcomeSign`, `volume`, `debug`. The defaults are
the intended experience.

## Commands (operators only, for testing)

```
/smile status               day, stage, tension, and why nothing is happening
/smile day <n>              set the days lived and show the stage
/smile encounter [name]     list encounters with their scores, or run one now
/smile black                put Black Smile where you can see it
/smile white [phase]        the same for White: spectral | turning | hostile
/smile bedside              what waking up can bring, right now
/smile answer <text>        what they would write back to that
/smile traces [undo]        list, or put back, every change they made
/smile save | purge | reset
```

Both entities have a spawn egg in the creative tab **The Smile**.

## Why there is no AI model in it

The brief asked for them to be as smart as possible, using a free AI if that
helped, and also for it to be "simple and not ai". It uses no language model,
for four reasons:

1. **Offline and free forever.** A hosted model needs internet, an account and
   usually a key, and free tiers change or disappear. A mod should not stop being
   scary when a server goes down.
2. **Phones.** A local model is gigabytes of download and would make a phone
   crawl. The whole brain here costs about 0.01 ms per game tick.
3. **Smart where it matters.** The fear comes from timing and from knowing things
   about you, and that is plain game logic that is never wrong. They track where
   you live, where you sleep, what you killed and where you died, whether you are
   underground, alone, hurt or in the dark, where you are looking, and where you
   will be in a second. The director paces things around all of that.
4. **No chatbot voice.** A model writing replies sounds like a model. Short,
   hand-written lines on signs, chosen by what is true about you, do not.

## Assets

- **Icon**: `tools/build_icon.py`. It shows Black Smile's face close up (the
  same face as the skin), with its ears, glowing red eyes and a dark crimson
  glow. It is drawn in plain pixels so it stays sharp at 32x32 in a mod list.
- **Skins**: `tools/build_character_skins.py` (256x256). Black Smile's face was
  sampled from the reference picture onto the face grid: the raised corner blocks,
  the hard step down, the side teeth higher than the middle ones with two dark
  fang gaps, and square red eyes with a glow that bleeds sideways.
- **Sounds**: real recordings, all **CC0** from Freesound, none AI-generated or
  synthesised. They are cut, pitched, filtered and levelled by
  `tools/fetch_sounds.py`. Every source, its author and the exact processing of
  every file are in [SOUNDS.md](SOUNDS.md). There are no voice sounds.
- **Animation**: procedural (`SmileBodyModel`), no extra libraries.

## Verification

### Headless (dedicated server)

```bash
THESMILE_QA_HEADLESS=1 ./gradlew runServer
```

The headless run plays the days through on a real 1.21.1 server and checks 159
things. Last result: **159/159**. It covers:

- the stages by days and minutes, and the first join;
- the welcome sign: in front of you, in view, readable, worded for a first or a
  later visit, changing once after you look away, and gone again afterwards;
- pacing: no more than one thing within 5 minutes, something within 13 in the
  dark, at most 1 encounter in 20 seconds when left alone;
- White arriving late (not before day 5, far, faint, still), vanishing when you
  walk up to it, turning on day 7 and hunting on day 9;
- chat answered only sometimes, on signs, minutes later, never in chat;
- no voice sounds existing in the mod;
- bedside, behind you, knocking, lights out (every torch comes back), peek,
  mirror, red nights, door, home, signs, save and reload;
- Black seeing what you do not, stepping in front of White, White kept off by
  light;
- the director costing under a millisecond per tick and never throwing.

The report is in [docs/thesmile_qa_headless.txt](docs/thesmile_qa_headless.txt).

### Client (real rendering)

```bash
THESMILE_QA=1 ./gradlew runClient --args="--quickPlaySingleplayer qa"
```

This renders 33 screenshots under Xvfb with Mesa software OpenGL into
`run/screenshots/thesmile/`, with JPEG copies in `docs/screenshots/`. They
include Black's face up close, the graded and ungraded nights, White arriving
far away, the signs, something peeking from behind a tree, the red night,
something right behind you, the welcome sign before and after it changes, THE
SMILE in Mod Menu's list (`40_mod_menu`), and its settings screen
(`41_settings`).

The jar itself was also launched in a real Fabric 1.21.1 client as a player
would, normally, with Mod Menu installed, and with a simulated phone renderer.
It joined a world each time without errors, and the welcome sign went up in
front of the player by itself (`docs/screenshots/50_real_launch_welcome.jpg`).

## Known limitations

- Rendering was checked with Mesa software OpenGL, not on a real GPU or phone.
- The colour grade is applied before your hand is drawn, so your hand and held
  item are not graded.
- Answers to chat are keyword rules and a short list of lines, not a language
  model. They answer anything, but do not understand everything.
- Multiplayer: each player has their own days and stage, and their own Black and
  White.
- Worlds started with an older version of this mod log warnings for the removed
  ritual blocks and items. Minecraft replaces those with air and the world loads.
- `legacy/` contains an earlier prototype and is not compiled into the jar.
