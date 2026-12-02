Add THE SMILE horror mod.

Mod id: `thesmile`, Fabric 1.21.1, Minecraft Java 1.21.1. Everything is offline; no external services, no shaders, no custom OpenGL, no native code, so it is compatible with DroidBridge Launcher on Android as a standard Fabric jar.

Features (actual implementations, not placeholder descriptions):

- Body is vanilla BipedEntityModel geometry, vanilla 64×64 skin layout, hitbox 0.6×1.8 — exactly a player in every dimension, black body, glowing red eyes, white cut grin, white-eyed/blink/blank faces, emissive rendering so the face stays visible in the dark.
- AI: `SmileBrain` (OBSERVE, STALK, DECEIVE, INTERFERE, HUNT, RETREAT), `SmileMemory` (per-entity, in NBT), `SmileSenses` (no teleport-to-player anywhere; perception only), `SmileDirector` (per-player pacing: attention, quiet windows, encounter roll, ghost events), `SmilePlaces` (per-player place memory in the world save), `SmileIllusions` (queued sounds, door/trapdoor/gate/lever toggles), `SmileSigns` (cave writing, real placement logic, 13 messages), `SmileEvents` (ten event kinds, each with its own cooldown and context conditions, never the same twice in a row), `SmileChat` (one line, once in hours, dark + alone + already seen), `SmileAudio` (material footsteps using the block below, distance attenuation, slice rhythms, roof footsteps, digging, placement, presence).
- Server/client separation, persistence via world save JSON, Fabric events for block break/place feeding place memory, optional `/smile` commands (permission level 2).

Tested (headless dedicated server, real player entity, live brain + director):

```
THESMILE_QA_HEADLESS=1 ./gradlew runServer
```

Last run: 47/47 checks passed, 0 exceptions. Report in `run/thesmile_qa_headless.txt`.

Not verified: rendering timing/contrast, HUD effects, animated door pose, shaders (none), or a graphical client — no GPU/GLX available in this environment, so those remain unverified. Client-side harness (`THESMILE_QA=1 ./gradlew runClient`) writes screenshots to `run/screenshots/thesmile/` for a machine with a display.
