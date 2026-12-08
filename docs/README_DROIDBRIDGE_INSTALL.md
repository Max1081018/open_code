# Installing on Android (DroidBridge)

It's a normal Fabric mod jar for Minecraft Java 1.21.1. DroidBridge runs it like any other mod. There's no APK.

## What you need

| | |
|---|---|
| Minecraft | 1.21.1 exactly (1.21, 1.21.3, 1.21.4 won't work) |
| Mod loader | Fabric, Loader 0.16.0 or newer (tested with 0.16.14) |
| Java | 21 (Java 17 can't run 1.21.1) |
| Fabric API | the 1.21.1 version, `0.116.x+1.21.1` |
| THE SMILE | `thesmile-1.0.0.jar` from the zip |
| Mod Menu | optional, `optional/modmenu-11.0.3.jar` from the zip |

## Steps

1. In DroidBridge, make a new instance: Minecraft 1.21.1, Fabric, Java 21.
2. Add Fabric API for 1.21.1 to it, either from the launcher's mod browser or by downloading `fabric-api-0.116.x+1.21.1.jar` from Modrinth and importing it.
3. Unzip `THE_SMILE_final.zip` and put `thesmile-1.0.0.jar` in the instance's `mods` folder (*Open folder → mods*, or import the jar). Don't put the zip or `thesmile-source.zip` in `mods`.
4. Optional: put `optional/modmenu-11.0.3.jar` in `mods` too. You get a Mods button on the title screen, and **Mods → THE SMILE → Configure** opens the settings. Without it the settings are in `config/thesmile.json`.
5. Launch and join a world. A few seconds after you spawn there's a sign in front of you saying *welcome to the smile :)*. That means it's running.

## Phones and the night filter

The night filter (a post shader) is off by default on phones, because some phone graphics drivers crash on post shaders instead of just failing. Red nights still turn the sky red without it, and the edges of the screen still go dark when one of them is close, because neither uses the shader. Everything else works the same.

To try the full filter anyway, turn on **Filter on phones** in the mod's settings (needs Mod Menu), or set `"shaderOnMobile": true` in `config/thesmile.json`. The switch works straight away, without a restart. If it makes the game close while starting, the mod notices on the next launch and turns it back off (it leaves a file called `config/thesmile_shader_guard`; delete it to try again).

## If the game closes back to the launcher

The reason is in the log. In DroidBridge, open the instance folder and look at:

- `logs/latest.log`, the log of the last launch. Scroll to the bottom.
- `crash-reports/crash-<date>.txt`, only there if Minecraft itself caught the crash.

| If the log says | It means | Fix |
|---|---|---|
| `Incompatible mods found!` or `requires version 1.21.1 of minecraft` | wrong Minecraft version | use 1.21.1 exactly |
| `requires any version of fabric-api, which is missing` | no Fabric API | add Fabric API for 1.21.1 |
| `requires version >=21 of java` or `UnsupportedClassVersionError` | Java 17 or older | pick the Java 21 runtime |
| `NoSuchMethodError` or `NoSuchFieldError` with `net.minecraft` in it | a mod is for a different Minecraft version | use the 1.21.1 build of every mod |
| `OutOfMemoryError` | not enough memory | give the instance 2 GB or more |
| `[THE SMILE] ... failed; skipping it this tick` | a bug in this mod, but the game keeps going | send me `latest.log` |

On Android, Fabric's "incompatible mods" window can't open, so a missing or wrong dependency just looks like the game closing. The real reason is still in `latest.log`.

If none of that matches, send the last 100 lines of `logs/latest.log` (or the crash report).
