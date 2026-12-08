# THE SMILE

Horror mod for Minecraft 1.21.1 (Fabric).

There are two of them in your world. You don't summon them and you can't craft anything to get rid of them. They were there before you joined.

The black one is trying to help you. It can't talk, so it leaves signs.

The white one is friendly. Don't let it in.

![Black Smile](docs/screenshots/01_black_close.jpg)

It starts slow. A door you closed is open. Footsteps behind you that stop when you stop. Something standing between the trees that's gone when you look again. It gets a bit worse every night, and the white one doesn't show up for the first few days.

## Install

You need:

- Minecraft **1.21.1** (not 1.21 or 1.21.4, exactly 1.21.1)
- Fabric Loader 0.16 or newer
- Fabric API for 1.21.1
- Java 21

Then:

1. Unzip the download.
2. Put `thesmile-1.0.0.jar` and Fabric API in your `mods` folder. Don't put the zip itself in there.
3. If you want a Mods button with settings in game, also put `optional/modmenu-11.0.3.jar` in `mods`.
4. Join a world. After a few seconds there's a sign in front of you. That means it's working.

On Android (DroidBridge and similar launchers) it's the same jar. There's a step by step guide in [docs/README_DROIDBRIDGE_INSTALL.md](docs/README_DROIDBRIDGE_INSTALL.md), with what to do if the game closes on launch.

## Things to know

- They never talk. No voices and nothing in chat, only signs.
- If you type in chat, sometimes one of them answers. On a sign, somewhere, a few minutes later.
- Nothing they do to your world is permanent. Doors, torches and signs go back by themselves after a while. They don't break or take your stuff.
- Some nights the moon goes red. Stay inside on those.
- Carry a torch.
- It notices what makes you jump. You'll get more of that.
- One you put down with a spawn egg or `/summon` stays where you put it and watches. Hit it and it goes.

<details>
<summary>What happens, day by day (spoilers)</summary>

| Day | What can happen |
|---|---|
| 0 | a shape in the trees, footsteps behind you that copy yours, digging in the rock, a door open that you closed |
| 1 | something at the end of a tunnel or outside a window, a head leaning out from behind a tree, the animals all staring at the same spot behind you, something waiting at your door when you walk home at night |
| 2 | signs, knocking on your walls, your chest opening by itself, your house not quite how you left it, something far off copying how you move |
| 3 | Black Smile starts warning you. Red nights start |
| 5 | the white one shows up. Far away, at night, barely there |
| 7 | it's closer every time you look away. Torches go out. Some nights the bed says there are monsters nearby |
| 9 | it hunts you |
| 12 | all of it, more often |

The days only count if you've also played long enough (15 minutes for day 1, about an hour and a quarter for day 5), so skipping nights doesn't rush it.

</details>

## Settings

With Mod Menu: **Mods → THE SMILE → Configure**. Without it, the same settings are in `config/thesmile.json`. If you make a mistake editing that file, the game still starts with the default settings, and your version is kept as `thesmile.json.broken` so you can fix it.

You can turn the whole thing off, make it go faster or slower, and turn off red nights, the screen effects, the night filter or the welcome sign. There's also a volume slider.

On phones the night filter is off by default because it crashes some phones. Red skies and the dark edges still work without it. If you want to try it anyway, turn on **Filter on phones** in the settings (or set `"shaderOnMobile": true`). It takes effect straight away.

## If the game crashes

Open `logs/latest.log` in your game folder and scroll to the bottom. Nine times out of ten it's the wrong Minecraft version, a missing Fabric API, or Java 17 instead of 21. The Android guide has a table of the usual errors and their fixes.

## Credits

All the sounds are Minecraft's own. Which sound is used for what is in [SOUNDS.md](SOUNDS.md).

Mod Menu (the optional jar in the zip) is made by TerraformersMC and is MIT licensed.

Building it yourself and test reports: [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).
