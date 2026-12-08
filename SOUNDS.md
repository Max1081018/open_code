# Sounds

THE SMILE doesn't ship any sound files of its own. Every sound it plays is one of Minecraft's,
taken from the game you already have, with its own pitch and volume. That's all done in
`src/main/resources/assets/thesmile/sounds.json`.

Footsteps aren't a fixed sound at all. Like any mob, they use the step sound of the block
underneath, so they sound like grass on grass, stone in a cave, wood on your floor.

| Sound | What it plays |
|---|---|
| `amb_cave` | cave ambience (`ambient.cave`) |
| `amb_wind` | soul sand valley and warped forest mood, pitched down |
| `amb_drone` | crimson forest and nether wastes mood, pitched down |
| `amb_distortion` | the rare dark underwater sounds |
| `black_step`, `white_step` | only used when there's no block to take a step sound from (stone, wool) |
| `black_breath`, `white_breath` | horse breathing and warden sniffing, pitched down |
| `black_warn` | a zombie banging on a wooden door, pitched down |
| `black_knock` | wood hits, pitched down |
| `black_appear`, `black_vanish`, `white_appear`, `white_vanish` | enderman teleport, illusioner mirror move, amethyst shimmer |
| `white_shriek` | sculk shrieker, enderman scream |
| `white_close` | warden "nearby closer / closest" |
| `heartbeat` | warden heartbeat |
| `sting` | enderman stare, elder guardian curse |
| `presence` | nether portal hum and respawn anchor ambience, pitched down |
| `door_creak` | wooden door opening slowly, warped forest creaks |
| `dig_far` | stone breaking and stone hits, pitched down |
| `nightfall` | a wolf howling far away when night starts |

The chest, doors, trapdoors, torches and so on just play their normal sounds.

The `amb_` sounds play 6 to 16 blocks away from you, so they come from a direction. Minecraft
normally fades a sound to nothing at 16 blocks, so they carry 32 blocks instead (64 for
`nightfall`, which plays 40 blocks away).
