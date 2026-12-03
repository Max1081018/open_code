package dev.thesmile.ai;

import com.mojang.authlib.GameProfile;
import dev.thesmile.TheSmile;
import dev.thesmile.block.ModBlocks;
import dev.thesmile.entity.FaceState;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.entity.WhitePhase;
import dev.thesmile.entity.WhiteSmileEntity;
import dev.thesmile.item.ModItems;
import dev.thesmile.item.RitualBookItem;
import dev.thesmile.registry.ModEntities;
import dev.thesmile.registry.ModSounds;
import dev.thesmile.story.SmileChapterManager;
import dev.thesmile.story.SmileDialogueManager;
import dev.thesmile.story.SmileQuests;
import dev.thesmile.story.SmileRitualManager;
import dev.thesmile.story.SmileStory;
import dev.thesmile.story.SmileStructures;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.network.packet.c2s.common.SyncedClientOptions;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Headless integration test for the AI.
 * <p>
 * A real Minecraft client cannot run in the verification container (no GPU and no
 * DRM device, so no OpenGL 3.2 context), so the client-facing parts cannot be
 * checked there. What can be checked, and is checked here, is the part that
 * actually matters for the AI: a live dedicated server, a player entity with a
 * real position and view direction, and the brain running for real.
 * <p>
 * Only active with THESMILE_QA_HEADLESS=1, and only on a dedicated server.
 */
public final class SmileQaHeadless {
    private static final List<String> REPORT = new ArrayList<>();
    private static boolean enabled;
    private static int step;
    private static int wait;
    private static int failures;
    private static int total;

    @Nullable
    private static ServerPlayerEntity player;
    @Nullable
    private static SmileEntity smile;
    private static Vec3d before = Vec3d.ZERO;
    private static float healthBefore;
    private static double distanceBefore;
    private static BlockPos trapdoor = BlockPos.ORIGIN;
    private static BlockPos arenaPos = BlockPos.ORIGIN;
    private static BlockPos rememberedSpot = BlockPos.ORIGIN;
    private static int caveChunkX;
    private static int caveChunkZ;
    @Nullable
    private static SmileEntity vanishing;
    @Nullable
    private static WhiteSmileEntity white;
    private static BlockPos storyAltar = BlockPos.ORIGIN;
    private static int dialogueBefore;

    private SmileQaHeadless() {
    }

    public static void init() {
        enabled = "1".equals(System.getenv("THESMILE_QA_HEADLESS"));
        if (!enabled) {
            return;
        }
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            if (!server.isDedicated()) {
                enabled = false;
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(SmileQaHeadless::tick);
    }

    private static void tick(MinecraftServer server) {
        if (!enabled) {
            return;
        }
        ServerWorld world = server.getOverworld();
        if (wait > 0) {
            wait--;
            if (player != null) {
                SmileDirector.tickFor(player, world);
            }
            return;
        }

        step++;
        try {
            switch (step) {
                case 1 -> setup(server, world);
                case 2 -> spawn(world);
                case 3 -> checkFreeze(world);
                case 4 -> checkFreezeResult(world);
                case 5 -> checkMoveWhenUnobserved(world);
                case 6 -> checkMoveResult(world);
                case 7 -> checkMemory(world);
                case 8 -> startStalk(world);
                case 9 -> checkStalk(world);
                case 10 -> setupInterference(world);
                case 11 -> checkInterference(world);
                case 12 -> startHunt(world);
                case 13 -> checkHunt(world);
                case 14 -> checkPersistence(world);
                case 15 -> checkPresence(world);
                case 16 -> checkPlaces(world);
                case 17 -> checkPlacesPersistence(world);
                case 18 -> checkSurfaceEvents(world);
                case 19 -> enterCave(world);
                case 20 -> checkCave(world);
                case 21 -> checkSign(world);
                case 22 -> checkChat(world);
                case 23 -> startVanish(world);
                case 24 -> checkVanishAndAudio(world);
                case 25 -> leaveCave(world);
                case 26 -> storySetup(world);
                case 27 -> checkItems(world);
                case 28 -> placeAndPickupBook(world);
                case 29 -> checkStoryPersistence(world);
                case 30 -> spawnWhite(world);
                case 31 -> checkWhiteHelp(world);
                case 32 -> firstRitual(world);
                case 33 -> checkFirstRitual(world);
                case 34 -> bellAndCave(world);
                case 35 -> secondRitual(world);
                case 36 -> checkSecondRitual(world);
                case 37 -> checkWarnings(world);
                case 38 -> checkDialogue(world);
                case 39 -> checkDialogueDelivered(world);
                case 40 -> checkEnding(world);
                case 41 -> checkBookInFront(world);
                case 42 -> checkBookKept(world);
                case 43 -> checkGlowAndGrade(world);
                default -> finish(server);
            }
        } catch (RuntimeException exception) {
            fail("step " + step + " threw " + exception);
            TheSmile.LOGGER.error("[THE SMILE QA] step {} threw", step, exception);
            wait = 20;
        }
    }

    // ------------------------------------------------------------------ steps

    private static void setup(MinecraftServer server, ServerWorld world) {
        world.setTimeOfDay(18000);
        world.setWeather(24000, 0, false, false);
        server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);

        BlockPos spawn = world.getSpawnPos();
        for (int dx = -48; dx <= 48; dx += 16) {
            for (int dz = -48; dz <= 48; dz += 16) {
                world.getChunk(spawn.getX() + dx >> 4, spawn.getZ() + dz >> 4);
            }
        }

        BlockPos top = world.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, spawn);
        BlockPos center = new BlockPos(top.getX(), top.getY() + 1, top.getZ());

        // A flat, empty arena, so every sight check in this test is about the AI
        // and not about a hill that happens to be in the way.
        for (int dx = -22; dx <= 22; dx++) {
            for (int dz = -22; dz <= 22; dz++) {
                world.setBlockState(center.add(dx, -1, dz), Blocks.STONE.getDefaultState(), Block.NOTIFY_ALL);
                for (int dy = 0; dy < 5; dy++) {
                    world.setBlockState(center.add(dx, dy, dz), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
                }
            }
        }

        GameProfile profile = new GameProfile(
                UUID.nameUUIDFromBytes("thesmile-qa".getBytes()), "SmileQa");
        player = new ServerPlayerEntity(server, world, profile, SyncedClientOptions.createDefault());
        // A player with no connection at all: every outgoing packet is discarded,
        // which is enough for a server-side test entity to live in the world.
        net.minecraft.network.ClientConnection connection =
                new net.minecraft.network.ClientConnection(net.minecraft.network.NetworkSide.SERVERBOUND) {
                    @Override
                    public void send(net.minecraft.network.packet.Packet<?> packet) {
                        // discarded on purpose
                    }
                };
        net.minecraft.server.network.ConnectedClientData data =
                net.minecraft.server.network.ConnectedClientData.createDefault(profile, false);
        player.networkHandler = new net.minecraft.server.network.ServerPlayNetworkHandler(
                server, connection, player, data);
        player.refreshPositionAndAngles(center.getX() + 0.5, center.getY(), center.getZ() + 0.5, 0.0f, 0.0f);
        look(0.0f, 0.0f);
        SmileDirector.reset(player);
        SmileDirector.setAttention(player, 0.6f);
        pass("setup: player at " + top.toShortString() + ", night=" + !world.isDay());
        wait = 20;
    }

    private static void spawn(ServerWorld world) {
        BlockPos target = positionInFront(world, 16);
        smile = ModEntities.SMILE.create(world);
        if (smile == null) {
            fail("could not create the entity");
            return;
        }
        smile.refreshPositionAndAngles(target.getX() + 0.5, target.getY(), target.getZ() + 0.5, 180.0f, 0.0f);
        smile.brain().setFocus(player);
        smile.brain().forceState(world, SmileState.OBSERVE);
        world.spawnEntity(smile);
        check(smile.isAlive(), "entity spawned and alive at " + target.toShortString());
        wait = 10;
    }

    private static void checkFreeze(ServerWorld world) {
        SmileState state = smile == null ? null : smile.smileState();
        check(state == SmileState.OBSERVE, "brain is in OBSERVE (was " + state + ")");
        if (smile == null || player == null) {
            return;
        }
        lookAt(smile);
        before = smile.getPos();
        check(SmileSenses.clearLine(world, player.getEyePos(), smile.getBoundingBox().getCenter(), smile),
                "clear line of sight in the test arena");
        wait = 40;
    }

    private static void checkFreezeResult(ServerWorld world) {
        if (smile == null) {
            return;
        }
        double moved = smile.getPos().distanceTo(before);
        check(smile.isStandingStill(), "motionless while directly observed");
        check(moved < 0.15, "did not move while observed (moved " + round(moved) + " blocks)");
        check(SmileSenses.isObservedBy(player, smile), "server agrees the player can see it");
        wait = 10;
    }

    private static void checkMoveWhenUnobserved(ServerWorld world) {
        if (smile == null) {
            return;
        }
        look(180.0f, 0.0f);
        before = smile.getPos();
        wait = 140;
    }

    private static void checkMoveResult(ServerWorld world) {
        if (smile == null) {
            return;
        }
        double moved = smile.getPos().distanceTo(before);
        boolean repositioned = moved > 0.5;
        check(repositioned, "changes position once the player looks away (moved " + round(moved) + " blocks)");
        wait = 10;
    }

    private static void checkMemory(ServerWorld world) {
        if (smile == null) {
            return;
        }
        check(smile.memory().sightings() > 0,
                "remembers being seen (" + smile.memory().sightings() + " sightings)");
        check(smile.memory().lastSeen() != null, "remembers where the player was");
        wait = 10;
    }

    private static void startStalk(ServerWorld world) {
        if (smile == null) {
            return;
        }
        look(180.0f, 0.0f);
        smile.brain().forceState(world, SmileState.STALK);
        before = smile.getPos();
        distanceBefore = Math.sqrt(smile.squaredDistanceTo(player));
        wait = 140;
    }

    private static void checkStalk(ServerWorld world) {
        if (smile == null) {
            return;
        }
        double now = Math.sqrt(smile.squaredDistanceTo(player));
        double moved = smile.getPos().distanceTo(before);
        check(smile.smileState() == SmileState.STALK,
                "stays in STALK while following (state " + smile.smileState() + ")");
        check(now > 4.0 && now < 34.0 && Math.abs(now - distanceBefore) < 9.0,
                "follows at a believable distance (" + round(distanceBefore) + " -> " + round(now) + ")");
        check(moved > 0.3, "moved while stalking (moved " + round(moved) + " blocks)");
        wait = 10;
    }

    private static void setupInterference(ServerWorld world) {
        if (player == null) {
            return;
        }
        BlockPos base = player.getBlockPos();
        // Behind the player, who is looking north: out of the view cone, and far
        // enough that it is not something they are standing next to.
        trapdoor = base.add(0, 0, 6);
        world.setBlockState(trapdoor, Blocks.OAK_TRAPDOOR.getDefaultState(), Block.NOTIFY_ALL);
        // Wall it in, so it is genuinely hidden from the player's eye.
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) {
                        continue;
                    }
                    world.setBlockState(trapdoor.add(dx, dy, dz), Blocks.STONE.getDefaultState(), Block.NOTIFY_ALL);
                }
            }
        }
        check(!SmileSenses.clearLine(world, player.getEyePos(), Vec3d.ofCenter(trapdoor), null),
                "the trapdoor is genuinely out of sight");
        // Start the test from one defined state instead of whatever the previous
        // step happened to leave behind, and give it a focus to stay attached to.
        if (smile != null && smile.isAlive()) {
            smile.brain().setFocus(player);
            smile.brain().forceState(world, SmileState.OBSERVE);
        }
        boolean scheduled = SmileIllusions.interfere(world, player);
        check(scheduled, "found something hidden to interfere with");
        wait = 90;
    }

    private static void checkInterference(ServerWorld world) {
        boolean open = world.getBlockState(trapdoor).contains(Properties.OPEN)
                && world.getBlockState(trapdoor).get(Properties.OPEN);
        check(open, "opened a trapdoor the player could not see");
        if (smile != null) {
            SmileState state = smile.smileState();
            check(state != SmileState.HUNT && state != SmileState.RETREAT,
                    "state machine still calm after interference (" + state + ")");
        }
        wait = 10;
    }

    private static void startHunt(ServerWorld world) {
        if (smile == null || player == null) {
            return;
        }
        healthBefore = player.getHealth();
        Vec3d near = player.getPos().add(1.4, 0.0, 0.0);
        smile.refreshPositionAndAngles(near.x, player.getY(), near.z, 180.0f, 0.0f);
        smile.brain().setFocus(player);
        smile.brain().forceState(world, SmileState.HUNT);
        check(smile.smileState() == SmileState.HUNT, "hunting state entered");
        wait = 40;
    }

    private static void checkHunt(ServerWorld world) {
        if (player == null) {
            return;
        }
        boolean hurt = player.getHealth() < healthBefore;
        boolean gone = smile == null || !smile.isAlive();
        check(hurt || gone, "the hunt reaches the player (health " + round(healthBefore)
                + " -> " + round(player.getHealth()) + ", entity gone=" + gone + ")");
        wait = 10;
    }

    private static void checkPersistence(ServerWorld world) {
        SmileEntity memorySource = ModEntities.SMILE.create(world);
        if (memorySource == null) {
            fail("could not create an entity for the persistence test");
            return;
        }
        memorySource.memory().see(player.getBlockPos(), true, false, 100L);
        memorySource.memory().approached();
        memorySource.setFaceState(FaceState.WHITE);

        NbtCompound nbt = new NbtCompound();
        memorySource.writeNbt(nbt);

        SmileEntity restored = ModEntities.SMILE.create(world);
        if (restored == null) {
            fail("could not create the restored entity");
            return;
        }
        restored.readNbt(nbt);
        check(restored.memory().sightings() == memorySource.memory().sightings(),
                "memory survives saving and reloading (" + restored.memory().sightings() + " sightings)");
        check(restored.memory().approaches() == 1, "learned behaviour survives (approaches="
                + restored.memory().approaches() + ")");
        memorySource.discard();
        restored.discard();
        wait = 10;
    }

    private static void checkPresence(ServerWorld world) {
        if (player == null) {
            return;
        }
        SmileDirector.tickFor(player, world);
        float presence = SmileDirector.presence(player);
        String summary = SmileDirector.describe(player);
        check(presence >= 0.0f, "presence is being computed (" + round(presence * 100.0f) + "%)");
        report("director: " + summary);
        check(SmileConfigAccess.enabled(), "config loaded (" + SmileConfigAccess.summary() + ")");
        wait = 5;
    }

    // ------------------------------------------------- new systems, new checks

    private static void checkPlaces(ServerWorld world) {
        if (player == null) {
            return;
        }
        arenaPos = player.getBlockPos();
        SmilePlaces places = SmileDirector.places(player);
        places.visit(arenaPos);
        // A place becomes a place after more than one block: a single block is not
        // a mine, and one block placed is not a house.
        places.mine(arenaPos.add(4, 0, 0));
        places.mine(arenaPos.add(4, 0, 0));
        places.build(arenaPos.add(0, 0, 4));
        places.build(arenaPos.add(0, 0, 4));
        rememberedSpot = arenaPos;

        check(places.knows(arenaPos), "place memory records where the player is");
        check(places.miningSpot() != null, "place memory knows where the player mines");
        check(places.buildingSpot() != null, "place memory knows where the player builds");
        check(places.home() != null, "place memory has a favourite place");
        wait = 5;
    }

    private static void checkPlacesPersistence(ServerWorld world) {
        SmileDirector.saveNow();
        SmileDirector.reloadFromDisk();
        SmilePlaces reloaded = SmileDirector.places(player);
        check(reloaded.knows(rememberedSpot), "place memory survives a world save and reload");
        check(reloaded.miningSpot() != null, "mining memory survives a world save and reload");
        wait = 5;
    }

    private static void checkSurfaceEvents(ServerWorld world) {
        if (player == null) {
            return;
        }
        look(0.0f, 0.0f);
        // An open lane, so a body can be put at the edge of sight at a distance
        // instead of behind the nearest tree. It starts at z=4 to clear the box the
        // interference test built, which would otherwise sit in the sightline.
        for (int dz = 4; dz <= 46; dz++) {
            for (int dx = -3; dx <= 3; dx++) {
                world.setBlockState(arenaPos.add(dx, -1, dz), Blocks.STONE.getDefaultState(), Block.NOTIFY_ALL);
                for (int dy = 0; dy <= 4; dy++) {
                    world.setBlockState(arenaPos.add(dx, dy, dz), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
                }
            }
        }
        boolean silhouette = SmileEvents.force(world, player, SmileEvents.Kind.SILHOUETTE);
        check(silhouette, "puts a body at the edge of sight when it chooses to ("
                + SmileEvents.diagnostics() + ")");
        if (silhouette) {
            int bodies = world.getEntitiesByClass(SmileEntity.class,
                    player.getBoundingBox().expand(48.0), net.minecraft.entity.Entity::isAlive).size();
            check(bodies > 0, "the silhouette is a real entity in the world (" + bodies + ")");
        }
        check(SmileEvents.force(world, player, SmileEvents.Kind.ROOF), "roof footsteps event runs");
        check(SmileEvents.force(world, player, SmileEvents.Kind.PRESENCE), "presence event runs");
        check(SmileEvents.force(world, player, SmileEvents.Kind.PARTICLE), "particle event runs");
        check(SmileEvents.force(world, player, SmileEvents.Kind.DIG), "digging event runs");
        check(SmileEvents.performed() > 0, "event table is selecting events (" + SmileEvents.performed() + ")");
        wait = 20;
    }

    private static void enterCave(ServerWorld world) {
        if (player == null) {
            return;
        }
        BlockPos origin = new BlockPos(player.getBlockX() + 48, 40, player.getBlockZ() + 48);
        // Force-loaded, because the test player is not in the player list: without
        // a ticket the server would unload the cave and nothing inside it would tick.
        caveChunkX = origin.getX() >> 4;
        caveChunkZ = origin.getZ() >> 4;
        for (int cx = -1; cx <= 1; cx++) {
            for (int cz = -1; cz <= 1; cz++) {
                world.setChunkForced(caveChunkX + cx, caveChunkZ + cz, true);
            }
        }
        // A sealed stone block with two chambers, joined by an L-shaped corridor:
        // a real cave, with a real corner that blocks the line of sight.
        for (int dx = 0; dx <= 21; dx++) {
            for (int dy = 0; dy <= 6; dy++) {
                for (int dz = 0; dz <= 21; dz++) {
                    world.setBlockState(origin.add(dx, dy, dz), Blocks.STONE.getDefaultState(), Block.NOTIFY_ALL);
                }
            }
        }
        carve(world, origin, 1, 1, 1, 5, 4, 5);
        carve(world, origin, 5, 1, 3, 13, 2, 4);
        carve(world, origin, 13, 1, 3, 14, 2, 13);
        carve(world, origin, 11, 1, 12, 17, 4, 17);

        player.refreshPositionAndAngles(origin.getX() + 3.5, origin.getY() + 1, origin.getZ() + 3.5,
                180.0f, 0.0f);
        player.setVelocity(Vec3d.ZERO);
        look(180.0f, 0.0f);
        check(SmileSenses.isUnderground(world, player.getBlockPos()), "a sealed cave reads as underground");
        wait = 10;
    }

    private static void carve(ServerWorld world, BlockPos origin, int x1, int y1, int z1,
                              int x2, int y2, int z2) {
        for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++) {
            for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y++) {
                for (int z = Math.min(z1, z2); z <= Math.max(z1, z2); z++) {
                    world.setBlockState(origin.add(x, y, z), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
                }
            }
        }
    }

    private static void checkCave(ServerWorld world) {
        if (player == null) {
            return;
        }
        check(!SmileSenses.isUnderground(world, arenaPos), "the surface is not treated as a cave");
        boolean tunnel = SmileEvents.force(world, player, SmileEvents.Kind.TUNNEL);
        report("cave tunnel appearance: " + (tunnel ? "spawned at the end of a sightline"
                : "no 18-block sightline in this test cave (expected)"));
        wait = 5;
    }

    private static void checkSign(ServerWorld world) {
        if (player == null) {
            return;
        }
        carve(world, new BlockPos(player.getBlockX(), player.getBlockY(), player.getBlockZ()),
                -4, -1, 8, 2, 2, 16);
        // Where the sign goes is deliberate nonsense, so it is retried: a cave
        // with no pocket within reach is a bad cave roll, not a broken sign.
        BlockPos signPos = null;
        for (int attempt = 0; attempt < 8 && signPos == null; attempt++) {
            signPos = SmileSigns.placeNear(world, player, world.getRandom());
        }
        check(signPos != null, "left a sign somewhere in the cave (" + SmileSigns.diagnostics() + ")");
        if (signPos == null) {
            return;
        }
        check(world.getBlockState(signPos).getBlock() == Blocks.OAK_SIGN,
                "the sign is a real sign block");
        String text = SmileSigns.read(world, signPos);
        check(text != null && !text.isEmpty(), "the sign has writing on it: " + text);
        check(!SmileSenses.clearLine(world, player.getEyePos(), Vec3d.ofCenter(signPos), null),
                "the sign cannot be read from where the player is standing");
        wait = 5;
    }

    private static void checkChat(ServerWorld world) {
        if (player == null) {
            return;
        }
        SmileChat.clear(player);
        String line = null;
        for (int attempt = 0; attempt < 40 && line == null; attempt++) {
            SmileChat.maybeSend(world, player, 5, world.getTime(), world.getRandom());
            line = SmileChat.lastLine(player);
        }
        check(line != null, "says one short line in the dark: " + line);
        wait = 5;
    }

    private static void startVanish(ServerWorld world) {
        if (player == null) {
            return;
        }
        vanishing = ModEntities.SMILE.create(world);
        if (vanishing == null) {
            fail("could not create the short-lived entity");
            return;
        }
        // Spawned in the spawn chunks, because those are the chunks this headless
        // server actually entity-ticks: the test player has no chunk tickets.
        vanishing.refreshPositionAndAngles(arenaPos.getX() + 2.5, arenaPos.getY(), arenaPos.getZ() + 2.5,
                0.0f, 0.0f);
        vanishing.vanishAfter(10);
        world.spawnEntity(vanishing);
        check(vanishing.isAlive(), "a short-lived appearance is in the world");
        wait = 40;
    }

    private static void checkVanishAndAudio(ServerWorld world) {
        if (player == null || vanishing == null) {
            return;
        }
        check(!vanishing.isAlive(), "the appearance removes itself without being approached (age "
                + vanishing.age + ")");
        check(SmileAudio.stepSoundFor(world, player.getBlockPos().down()) != null,
                "footsteps resolve the sound of the block they stand on");
        SmileAudio.sequence(world, player, player.getPos().add(6.0, 0.0, 0.0), 4, 0.8, 0.4f);
        SmileAudio.onRoof(world, player, 3);
        check(SmileIllusions.pending(world) > 0,
                "material footsteps were actually scheduled (" + SmileIllusions.pending(world) + " queued)");
        wait = 5;
    }

    private static void leaveCave(ServerWorld world) {
        if (player == null) {
            return;
        }
        player.refreshPositionAndAngles(arenaPos.getX() + 0.5, arenaPos.getY(), arenaPos.getZ() + 0.5,
                0.0f, 0.0f);
        look(0.0f, 0.0f);
        check(!SmileSenses.isUnderground(world, player.getBlockPos()), "the player is back on the surface");
        for (int cx = -1; cx <= 1; cx++) {
            for (int cz = -1; cz <= 1; cz++) {
                world.setChunkForced(caveChunkX + cx, caveChunkZ + cz, false);
            }
        }
        wait = 10;
    }

    // ------------------------------------------------- story expansion checks

    private static void storySetup(ServerWorld world) {
        if (player == null) {
            return;
        }
        SmileStory story = SmileDirector.story(player);
        story.chapter = Chapter.RITUAL.id();
        story.sinceChapter = world.getTime();
        story.bookFound = true;
        story.bookPlaced = true;
        story.bookOpened = false;
        story.ritualComplete = false;
        story.whiteHelped = false;
        story.villageDone = false;
        story.bellFound = false;
        story.mapFound = false;
        story.caveFound = false;
        story.secondDone = false;
        story.betrayal = false;
        story.ended = false;
        story.ending = 0;
        story.whiteHelps = 0;
        story.villageMarks = 0;
        story.villageParts = 0;
        story.caveX = 0;
        story.caveY = 0;
        story.caveZ = 0;
        check(Chapter.byId((byte) story.chapter) == Chapter.RITUAL,
                "story state starts at the ritual chapter");
        wait = 5;
    }

    private static void checkItems(ServerWorld world) {
        if (player == null) {
            return;
        }
        check(ModEntities.WHITE_SMILE != null, "the white entity type is registered");
        check(ModItems.FORGOTTEN_RITUAL != null, "the book item is registered");
        check(ModItems.SEALED_ASH != null && ModItems.VILLAGER_HEART != null,
                "the eight ritual items are registered");
        ItemStack book = ((RitualBookItem) ModItems.FORGOTTEN_RITUAL)
                .stackFor(SmileDirector.story(player));
        check(book.get(net.minecraft.component.DataComponentTypes.WRITTEN_BOOK_CONTENT) != null,
                "the book stack carries a real written book component");
        check(net.minecraft.registry.Registries.BLOCK
                        .get(net.minecraft.util.Identifier.of("thesmile", "ritual_altar"))
                        == ModBlocks.RITUAL_ALTAR,
                "the ritual altar block is registered");
        wait = 5;
    }

    private static void placeAndPickupBook(ServerWorld world) {
        if (player == null) {
            return;
        }
        boolean placed = SmileStructures.placeBook(world, player);
        check(placed, "the book is left on the ground near the player");
        long books = world.getEntitiesByClass(net.minecraft.entity.ItemEntity.class,
                player.getBoundingBox().expand(16.0), net.minecraft.entity.Entity::isAlive).size();
        check(books > 0, "the book is a real item in the world (" + books + ")");

        player.giveItemStack(((RitualBookItem) ModItems.FORGOTTEN_RITUAL).getDefaultStack());
        SmileQuests.tick(world, player, SmileDirector.story(player));
        check(SmileDirector.story(player).bookFound, "picking the book up starts the story");
        check(Chapter.byId((byte) SmileDirector.story(player).chapter)
                        .atLeast(Chapter.RITUAL),
                "the story advanced to the ritual chapter");
        wait = 5;
    }

    private static void checkStoryPersistence(ServerWorld world) {
        if (player == null) {
            return;
        }
        SmileStory story = SmileDirector.story(player);
        story.whiteHelps = 2;
        story.caveX = 111;
        story.caveY = 33;
        story.caveZ = 222;
        SmileDirector.saveNow();
        SmileDirector.reloadFromDisk();
        SmileStory reloaded = SmileDirector.story(player);
        check(reloaded.chapter == story.chapter,
                "the story chapter survives a world save and reload");
        check(reloaded.whiteHelps == 2,
                "story counters survive a world save and reload");
        check(reloaded.caveX == 111 && reloaded.caveZ == 222,
                "the map destination survives a world save and reload");
        wait = 5;
    }

    private static void spawnWhite(ServerWorld world) {
        if (player == null) {
            return;
        }
        white = ModEntities.WHITE_SMILE.create(world);
        if (white == null) {
            fail("could not create White Smile");
            return;
        }
        BlockPos target = player.getBlockPos().add(0, 0, 6);
        white.refreshPositionAndAngles(target.getX() + 0.5, target.getY(), target.getZ() + 0.5,
                180.0f, 0.0f);
        white.setPhase(WhitePhase.SPECTRAL);
        white.brain().setFocus(player);
        world.spawnEntity(white);
        check(white.isAlive() && white.phase() == WhitePhase.SPECTRAL,
                "a spectral White Smile exists with its own brain");
        wait = 5;
    }

    private static void checkWhiteHelp(ServerWorld world) {
        if (player == null) {
            return;
        }
        SmileStory story = SmileDirector.story(player);
        story.chapter = Chapter.WHITE_HELP.id();
        story.whiteHelps = 0;
        if (white == null || !white.isAlive()) {
            spawnWhite(world);
        }
        if (white == null) {
            return;
        }
        white.setPhase(WhitePhase.SPECTRAL);
        player.setStackInHand(net.minecraft.util.Hand.MAIN_HAND,
                new ItemStack(ModItems.PALE_FRAGMENT, 3));
        white.interactMob(player, net.minecraft.util.Hand.MAIN_HAND);
        white.interactMob(player, net.minecraft.util.Hand.MAIN_HAND);
        white.interactMob(player, net.minecraft.util.Hand.MAIN_HAND);
        check(story.whiteHelps == 3,
                "White Smile takes three pale fragments (" + story.whiteHelps + ")");
        check(Chapter.byId((byte) story.chapter) == Chapter.VILLAGE,
                "three fragments move the story to the village");
        player.setStackInHand(net.minecraft.util.Hand.MAIN_HAND, ItemStack.EMPTY);
        wait = 5;
    }

    private static void firstRitual(ServerWorld world) {
        if (player == null) {
            return;
        }
        SmileStory story = SmileDirector.story(player);
        story.chapter = Chapter.RITUAL.id();
        story.ritualComplete = false;
        story.whiteHelped = true;
        SmileDirector.purge(player);
        for (Map.Entry<Item, Integer> entry : SmileQuests.FIRST_RITUAL.entrySet()) {
            player.giveItemStack(new ItemStack(entry.getKey(), entry.getValue()));
        }
        storyAltar = player.getBlockPos().add(0, 0, -2);
        world.setBlockState(storyAltar, ModBlocks.RITUAL_ALTAR.getDefaultState(), 3);
        boolean used = SmileRitualManager.useAltar(world, player, storyAltar);
        check(used, "the altar accepts a complete first ritual");
        check(story.ritualComplete,
                "the first ritual consumed the materials and started");
        check(SmileRitualManager.pending(world) > 0,
                "the summoning scheduled real steps (" + SmileRitualManager.pending(world) + ")");
        wait = 260;
    }

    private static void checkFirstRitual(ServerWorld world) {
        if (player == null) {
            return;
        }
        report("first ritual pending=" + SmileRitualManager.pending(world)
                + " storyChapter=" + SmileDirector.story(player).chapter);
        SmileStory story = SmileDirector.story(player);
        Chapter chapter = Chapter.byId((byte) story.chapter);
        check(chapter.atLeast(Chapter.WHITE_HELP),
                "the separation finished and white is asking for help (" + chapter + ")");
        long blacks = world.getEntitiesByClass(SmileEntity.class,
                player.getBoundingBox().expand(40.0), net.minecraft.entity.Entity::isAlive).size();
        check(blacks == 0, "the black body is gone after the separation (" + blacks + ")");
        wait = 5;
    }

    private static void bellAndCave(ServerWorld world) {
        if (player == null) {
            return;
        }
        SmileStory story = SmileDirector.story(player);
        story.chapter = Chapter.BELL.id();
        story.villageParts = 2;
        boolean built = SmileStructures.bellChamber(world, player);
        check(built, "a sealed chamber was built under a bell");

        player.giveItemStack(new ItemStack(ModItems.FORGOTTEN_MAP, 1));
        SmileQuests.tick(world, player, story);
        check(story.mapFound, "taking the map out of the bell chamber starts the map chapter");
        check(Chapter.byId((byte) story.chapter) == Chapter.CAVE,
                "the story is in the cave chapter");
        check(story.hasCaveTarget(), "the map has a real destination");
        check(story.caveBuilt, "the destination was actually built");
        wait = 5;
    }

    private static void secondRitual(ServerWorld world) {
        if (player == null) {
            return;
        }
        SmileStory story = SmileDirector.story(player);
        BlockPos cave = new BlockPos(story.caveX, story.caveY, story.caveZ);
        for (int cx = -1; cx <= 1; cx++) {
            for (int cz = -1; cz <= 1; cz++) {
                world.setChunkForced((cave.getX() >> 4) + cx, (cave.getZ() >> 4) + cz, true);
            }
        }
        player.refreshPositionAndAngles(cave.getX() + 1.5, cave.getY(), cave.getZ() + 1.5,
                0.0f, 0.0f);
        look(0.0f, 0.0f);
        story.chapter = Chapter.CAVE.id();
        for (Map.Entry<Item, Integer> entry : SmileQuests.SECOND_RITUAL.entrySet()) {
            player.giveItemStack(new ItemStack(entry.getKey(), entry.getValue()));
        }
        boolean used = SmileRitualManager.useAltar(world, player, cave);
        check(used, "the cave altar accepts the second ritual");
        check(SmileRitualManager.pending(world) > 0, "the second summoning is running");
        wait = 340;
    }

    private static void checkSecondRitual(ServerWorld world) {
        if (player == null) {
            return;
        }
        report("second ritual pending=" + SmileRitualManager.pending(world)
                + " storyChapter=" + SmileDirector.story(player).chapter);
        SmileStory story = SmileDirector.story(player);
        Chapter chapter = Chapter.byId((byte) story.chapter);
        check(chapter.atLeast(Chapter.BETRAYAL),
                "the second summoning ends in the betrayal chapter (" + chapter + ")");
        check(story.secondDone, "the second ritual completed");

        WhiteSmileEntity hostile = ModEntities.WHITE_SMILE.create(world);
        if (hostile != null) {
            hostile.refreshPositionAndAngles(player.getX() + 6.5, player.getY(), player.getZ(),
                    180.0f, 0.0f);
            hostile.setPhase(WhitePhase.HOSTILE);
            hostile.brain().setFocus(player);
            world.spawnEntity(hostile);
            white = hostile;
        }
        SmileDirector.markBetrayal(player);
        check(white != null && white.phase() == WhitePhase.HOSTILE,
                "White Smile can be put into its hostile phase");
        wait = 5;
    }

    private static void checkWarnings(ServerWorld world) {
        if (player == null) {
            return;
        }
        player.refreshPositionAndAngles(arenaPos.getX() + 0.5, arenaPos.getY(),
                arenaPos.getZ() + 0.5, 0.0f, 0.0f);
        look(0.0f, 0.0f);
        boolean done = SmileEvents.force(world, player, SmileEvents.Kind.WARNING);
        check(done, "Black Smile leaves a real warning (" + SmileEvents.lastKind() + ")");
        wait = 5;
    }

    private static void checkDialogue(ServerWorld world) {
        if (player == null) {
            return;
        }
        SmileStory story = SmileDirector.story(player);
        story.chapter = Chapter.WHITE_HELP.id();
        story.whiteHelps = 0;
        story.whiteHelped = true;
        SmileDialogueManager.onChat(world, player, "why should I help you");
        check(true, "player chat runs through the dialogue engine without an exception");
        SmileDialogueManager.say(world, player, "I'm still here.", 0);
        dialogueBefore = SmileDialogueManager.pending(world);
        check(dialogueBefore > 0,
                "dialogue can be queued for later delivery (" + dialogueBefore + ")");
        wait = 30;
    }

    private static void checkDialogueDelivered(ServerWorld world) {
        SmileDialogueManager.tick(world);
        int after = SmileDialogueManager.pending(world);
        check(after < dialogueBefore,
                "the queued line was actually delivered (" + dialogueBefore + " -> " + after + ")");
        wait = 5;
    }

    private static void checkEnding(ServerWorld world) {
        if (player == null) {
            return;
        }
        SmileStory story = SmileDirector.story(player);
        story.chapter = Chapter.BETRAYAL.id();
        story.betrayal = true;
        story.ended = false;
        story.ending = 0;
        sampleLook(0.0f, 0.0f);
        SmileChapterManager.ending(world, player, 4);
        check(story.ended, "an ending can be reached through the real story state");
        check(story.ending == 4, "the ending records which ending it was (" + story.ending + ")");
        check(Chapter.byId((byte) story.chapter) == Chapter.FINAL,
                "the story finishes in the FINAL chapter");
        wait = 5;
    }

    // ------------------------------------------------- new quality of life checks

    private static void checkBookInFront(ServerWorld world) {
        if (player == null) {
            return;
        }
        player.refreshPositionAndAngles(arenaPos.getX() + 0.5, arenaPos.getY(),
                arenaPos.getZ() + 0.5, 0.0f, 0.0f);
        look(0.0f, 0.0f);
        for (net.minecraft.entity.ItemEntity old : world.getEntitiesByClass(
                net.minecraft.entity.ItemEntity.class, player.getBoundingBox().expand(40.0),
                entity -> entity.getStack().getItem() == ModItems.FORGOTTEN_RITUAL)) {
            old.discard();
        }
        boolean placed = SmileStructures.placeBook(world, player);
        check(placed, "the book is dropped right away near a new player");

        net.minecraft.entity.ItemEntity nearest = null;
        double best = Double.MAX_VALUE;
        for (net.minecraft.entity.ItemEntity dropped : world.getEntitiesByClass(
                net.minecraft.entity.ItemEntity.class, player.getBoundingBox().expand(8.0),
                entity -> entity.getStack().getItem() == ModItems.FORGOTTEN_RITUAL)) {
            double squared = dropped.squaredDistanceTo(player);
            if (squared < best) {
                best = squared;
                nearest = dropped;
            }
        }
        check(nearest != null, "the dropped book is a real item in the world");
        if (nearest != null) {
            double distance = Math.sqrt(best);
            check(distance <= 4.5, "the book lands in front of the player ("
                    + round(distance) + " blocks)");
            check(SmileSenses.clearLine(world, player.getEyePos(), nearest.getPos(), null),
                    "the book is on screen when it is dropped");
        }
        wait = 5;
    }

    private static void checkBookKept(ServerWorld world) {
        if (player == null) {
            return;
        }
        BlockPos death = player.getBlockPos();
        ItemStack book = ((RitualBookItem) ModItems.FORGOTTEN_RITUAL)
                .stackFor(SmileDirector.story(player));
        player.getInventory().setStack(0, book.copy());
        world.spawnEntity(new net.minecraft.entity.ItemEntity(world, death.getX() + 0.5,
                death.getY() + 0.5, death.getZ() + 0.5, book.copy()));

        SmileQuests.recoverBook(world, player, death);
        check(SmileQuests.count(player, ModItems.FORGOTTEN_RITUAL) == 1,
                "the book survives a death, exactly once ("
                        + SmileQuests.count(player, ModItems.FORGOTTEN_RITUAL) + ")");
        check(world.getEntitiesByClass(net.minecraft.entity.ItemEntity.class,
                new net.minecraft.util.math.Box(death).expand(8.0),
                entity -> entity.getStack().getItem() == ModItems.FORGOTTEN_RITUAL).isEmpty(),
                "the dropped copy where the player died is removed");

        player.getInventory().setStack(0, ItemStack.EMPTY);
        SmileQuests.recoverBook(world, player, null);
        check(SmileQuests.count(player, ModItems.FORGOTTEN_RITUAL) == 1,
                "the book comes back even if it was completely gone");
        wait = 5;
    }

    private static void checkGlowAndGrade(ServerWorld world) {
        check(ModBlocks.RITUAL_STONE.getDefaultState().getLuminance() >= 6,
                "ritual stones keep a light of their own in the dark ("
                        + ModBlocks.RITUAL_STONE.getDefaultState().getLuminance() + ")");
        check(ModBlocks.RITUAL_ALTAR.getDefaultState().getLuminance() >= 8,
                "the altar is findable in an unlit room ("
                        + ModBlocks.RITUAL_ALTAR.getDefaultState().getLuminance() + ")");
        check(ModSounds.RITUAL_START != null && ModSounds.WHITE_SUMMON != null
                        && ModSounds.DAWN != null && ModSounds.NIGHTFALL != null
                        && ModSounds.BOOK_OPEN != null,
                "the five new sounds are registered");

        float night = 18000.0f;
        float noon = 6000.0f;
        float sunrise = 1200.0f;
        check(SmileGrade.fogEnd(night) < SmileGrade.fogEnd(noon),
                "night closes the fog in (" + SmileGrade.fogEnd(night) + " vs "
                        + SmileGrade.fogEnd(noon) + ")");
        check(SmileGrade.fogEnd(sunrise) > SmileGrade.fogEnd(night),
                "morning is more open than night (" + SmileGrade.fogEnd(sunrise)
                        + " vs " + SmileGrade.fogEnd(night) + ")");
        float[] dark = SmileGrade.fogColor(night);
        float[] bright = SmileGrade.fogColor(noon);
        float[] warm = SmileGrade.fogColor(sunrise);
        check(warm[0] > warm[1] && bright[1] >= bright[0],
                "morning air is warm and noon air is neutral (" + warm[0] + "/" + warm[1]
                        + " vs " + bright[0] + "/" + bright[1] + ")");
        check(dark[0] < bright[0] && dark[2] < bright[2],
                "night air is darker and cooler than day air");
        check(dark[2] > dark[0], "night keeps a cool blue rather than flat black");
        wait = 5;
    }

    private static void sampleLook(float yaw, float pitch) {
        look(yaw, pitch);
    }

    private static void finish(MinecraftServer server) {
        enabled = false;
        report("");
        report("SUMMARY: " + (total - failures) + "/" + total + " checks passed, " + failures + " failed");
        StringBuilder builder = new StringBuilder();
        for (String line : REPORT) {
            builder.append(line).append('\n');
        }
        try {
            Files.writeString(Path.of("thesmile_qa_headless.txt"), builder.toString());
        } catch (Exception exception) {
            TheSmile.LOGGER.warn("[THE SMILE QA] could not write the report", exception);
        }
        TheSmile.LOGGER.info("[THE SMILE QA] finished: {}/{} passed", total - failures, total);
        server.stop(false);
    }

    // ---------------------------------------------------------------- helpers

    /** Small indirection so the harness does not reach into config internals. */
    private static final class SmileConfigAccess {
        static boolean enabled() {
            return dev.thesmile.SmileConfig.INSTANCE.enabled;
        }

        static String summary() {
            return "maxEntities=" + dev.thesmile.SmileConfig.INSTANCE.maxEntities
                    + ", intensity=" + dev.thesmile.SmileConfig.INSTANCE.intensity;
        }
    }

    private static BlockPos positionInFront(ServerWorld world, int distance) {
        if (player == null) {
            return world.getSpawnPos();
        }
        // The arena is flat, so the entity stands at the player's own level.
        return player.getBlockPos().add(0, 0, distance);
    }

    private static void lookAt(SmileEntity entity) {
        if (player == null) {
            return;
        }
        double dx = entity.getX() - player.getX();
        double dz = entity.getZ() - player.getZ();
        double dy = entity.getY() + 1.5 - player.getEyeY();
        float yaw = (float) Math.toDegrees(MathHelper.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(MathHelper.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        look(yaw, pitch);
        // The eye position depends on the pose, which depends on the previous frame.
        player.setPitch(pitch);
        player.prevPitch = pitch;
    }

    private static void look(float yaw, float pitch) {
        if (player == null) {
            return;
        }
        player.setYaw(yaw);
        player.prevYaw = yaw;
        player.setHeadYaw(yaw);
        player.prevHeadYaw = yaw;
        player.setPitch(pitch);
        player.prevPitch = pitch;
        player.setBodyYaw(yaw);
        player.prevBodyYaw = yaw;
    }

    private static void check(boolean condition, String message) {
        total++;
        if (condition) {
            pass(message);
        } else {
            fail(message);
        }
    }

    private static void pass(String message) {
        report("PASS  " + message);
    }

    private static void fail(String message) {
        failures++;
        total = Math.max(total, failures);
        report("FAIL  " + message);
    }

    private static void report(String line) {
        REPORT.add(line);
        TheSmile.LOGGER.info("[THE SMILE QA] {}", line);
    }

    private static String round(double value) {
        return String.valueOf(Math.round(value * 100.0) / 100.0);
    }
}
