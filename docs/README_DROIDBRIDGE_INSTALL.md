# THE SMILE — DroidBridge Launcher install (Android)

THE SMILE is a normal Fabric mod jar for **Minecraft Java 1.21.1**. DroidBridge
Launcher (like other Java launchers on Android) runs that jar directly. There is
no APK.

## What the instance needs

| Thing | Exactly |
|---|---|
| Minecraft | **1.21.1** (not 1.21, 1.21.3, 1.21.4 or any other 1.21.x) |
| Mod loader | **Fabric**, Loader **0.16.0 or newer** (tested with 0.16.14) |
| Java | **21** (Java 17 cannot run 1.21.1) |
| Fabric API | **0.116.x+1.21.1** (tested with 0.116.19+1.21.1), in the same `mods` folder |
| THE SMILE | `thesmile-1.0.0.jar` |
| Mod Menu (optional) | `modmenu-11.0.x` for 1.21.1, for the Mods list and the settings screen |

## Steps

1. In DroidBridge Launcher, create an instance: Minecraft **1.21.1**, **Fabric**,
   Java **21** runtime.
2. Install **Fabric API for 1.21.1** into that instance (the launcher's mod
   browser, or download `fabric-api-0.116.x+1.21.1.jar` from Modrinth and import it).
3. Put **only** `thesmile-1.0.0.jar` into the instance's `mods` folder (launcher
   *Open folder → mods*, or import the jar). It is inside the downloaded
   `THE_SMILE_final.zip`: unzip it first. Do not put the ZIP itself, or
   `thesmile-source.zip`, in `mods`.
4. Launch, create or open a survival world, and play. A few seconds after you
   join, a sign stands in front of you saying *welcome to the smile :)*: that
   means the mod is running. There is nothing to build or summon. They are
   already in the world, and it gets worse day by day. The white one does not
   come for the first few in-game days.
5. Optional: to see THE SMILE in a **Mods** list (with its icon) and change its
   settings in game, also add **Mod Menu for 1.21.1** to the same `mods`
   folder. A copy is in the ZIP: `optional/modmenu-11.0.3.jar`. Then: **Mods → THE SMILE →
   Configure**. Without it, the settings are in `config/thesmile.json`.

Optional check, with cheats on: `/give @s thesmile:smile_spawn_egg`, and
`/smile status` (permission level 2) shows the day, the stage and what it is waiting for.

## On a phone

- The mod's own colour grade (a post shader) is **off by default on phones**,
  because some phone GL drivers crash outright on post shaders instead of
  reporting an error. Nights still get darker and colder: the mod draws a faint
  cold tint and soft dark corners on the screen instead, which is safe on any
  phone. Everything else (both entities, the signs, the sounds, the fog, red
  nights) is unchanged. To try the full grade anyway, set
  `"shaderOnMobile": true` in `config/thesmile.json`.
- If the grade ever makes the game close while it starts, the mod notices on the
  next launch (`config/thesmile_shader_guard` is left behind) and keeps it off.
  Delete that file to try it again.
- No native code, no network calls and no Java desktop libraries (`java.awt`)
  are used, so nothing else needs installing.

## If the game closes back to the launcher

The reason is always written in the instance's log. In DroidBridge, open the
instance folder (*Open folder*) and look in:

- `logs/latest.log`: the log of the last launch. Scroll to the bottom.
- `crash-reports/crash-<date>.txt`: only there if Minecraft itself caught the crash.

What the usual messages mean:

| In the log | Cause | Fix |
|---|---|---|
| `Incompatible mods found!` / `requires version 1.21.1 of minecraft` | wrong Minecraft version | use **1.21.1** exactly |
| `requires any version of fabric-api, which is missing` | Fabric API not installed | add Fabric API **for 1.21.1** |
| `requires version >=21 of java` / `UnsupportedClassVersionError` | Java 17 or older | pick the **Java 21** runtime |
| `NoSuchMethodError` / `NoSuchFieldError` naming `net.minecraft` | Fabric API or another mod is for a different Minecraft version | use the 1.21.1 builds of every mod |
| `OutOfMemoryError` | too little memory for the game | raise the instance's RAM (2 GB or more) |
| `[THE SMILE] ... failed; skipping it this tick` | a bug in the mod, caught: the game keeps running | please report it with `latest.log` |

On Android, Fabric's own "incompatible mods" window cannot open, so a missing or
wrong-version dependency looks like the game simply closing. The real message is
still in `latest.log`.

If none of these match, send the bottom 100 lines of `logs/latest.log` (or the
crash report) and it can be fixed precisely.
