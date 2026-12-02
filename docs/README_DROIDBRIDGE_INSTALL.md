# THE SMILE — DroidBridge Launcher install

THE SMILE is a standard Fabric mod jar for Minecraft Java 1.21.1. DroidBridge Launcher
runs that jar on the renderer it already provides — no custom graphics, no shaders, no
native code, no additional setup.

## 1. Add Fabric API for 1.21.1 inside the instance

THE SMILE requires `fabric-api-0.116+1.21.1` (or any 0.116.x for 1.21.1) in the same
instance.

- In DroidBridge Launcher, open the instance → mods list → install, or import the jar.
- Use the Fabric API file for **1.21.1** exactly, not a different Minecraft version.

## 2. Add THE SMILE jar

- File: `thesmile-1.0.0.jar` (this project's `build/libs/thesmile-1.0.0.jar`).
- Install into the same instance's `mods/` folder (launcher Open folder → mods, or import).
- Keep the instance set to **Fabric** and **Minecraft 1.21.1**.

## 3. Verify

1. Launch the instance.
2. Add the mod to a world and open it.
3. In-game: `/gives @s thesmile:smile_spawn_egg` (cheats enabled) — or a fresh world will
   just start accumulating attention quietly.
4. Optional: `/smile info` (permission level 2) shows what the mod currently knows and
   feels about that player.

## Compatibility notes

- Java 21 is required at the launcher level for 1.21.1; a Java 17 runtime will not
  correctly run Minecraft 1.21.1 and thus will not work with this mod.
- No shaders, no OptiFine tricks, no custom OpenGL contexts, no native libraries, no
  external network calls, no API keys, no store downloads at runtime. Negative to
  compatibility and to offline use: nothing.
- The mod does not touch gameplay balance (incompat with mods that rely on the player
  geometry / biped model in those terms), and it does not edit blocks the player placed.
