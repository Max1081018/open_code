package dev.thesmile.ai;

import dev.thesmile.item.ModItems;
import dev.thesmile.block.ModBlocks;
import dev.thesmile.story.SmileRitualManager;
import dev.thesmile.story.SmileChapterManager;
import dev.thesmile.item.RitualBookItem;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Hand;
import dev.thesmile.TheSmile;
import dev.thesmile.SmileConfig;
import dev.thesmile.entity.FaceState;
import dev.thesmile.entity.Gesture;
import dev.thesmile.entity.SmileBodyEntity;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.entity.VesselEntity;
import dev.thesmile.entity.WhitePhase;
import dev.thesmile.entity.WhiteSmileEntity;
import dev.thesmile.net.QaShotPayload;
import dev.thesmile.registry.ModEntities;
import dev.thesmile.registry.ModParticles;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.Heightmap;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * The visual half of the test harness: drives a fixed scene inside a real
 * client and asks it to save the framebuffer at exact moments.
 * <p>
 * Only armed with -Dthesmile.qa=1 (or THESMILE_QA=1) on the single-player
 * server inside a client. Nothing here runs during normal play.
 */
public final class SmileQaClient {
    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();

    private static boolean enabled;
    private static int index;
    private static int wait;
    private static BlockPos origin = BlockPos.ORIGIN;
    private static final List<Entity> cast = new ArrayList<>();

    private record Step(String label, int delay, BiConsumer<ServerWorld, ServerPlayerEntity> action) {
    }

    private SmileQaClient() {
    }

    private static void step(String label, int delayBefore, BiConsumer<ServerWorld, ServerPlayerEntity> action) {
        STEPS.add(new Step(label, delayBefore, action));
    }

    static {
        step("travel", 100, SmileQaClient::travel);
        step("stage", 160, SmileQaClient::stage);
        step("shot empty", 80, (w, p) -> shot(p, "00_stage_dusk"));

        // Black Smile, posed.
        step("black", 5, (w, p) -> black(w, p, 4, FaceState.RED));
        step("shot black", 40, (w, p) -> shot(p, "01_black_close"));
        step("black tilt", 5, (w, p) -> gesture(Gesture.HEAD_TILT));
        step("shot tilt", 30, (w, p) -> shot(p, "02_black_head_tilt"));
        step("black stop", 45, (w, p) -> gesture(Gesture.PALM_STOP));
        step("shot stop", 25, (w, p) -> shot(p, "03_black_palm_stop"));
        step("black point", 40, (w, p) -> gesture(Gesture.POINT));
        step("shot point", 30, (w, p) -> shot(p, "04_black_point"));
        step("black shake", 45, (w, p) -> gesture(Gesture.SHAKE_HEAD));
        step("shot shake", 18, (w, p) -> shot(p, "05_black_shake_head"));
        step("black behind", 40, (w, p) -> gesture(Gesture.LOOK_BEHIND));
        step("shot behind", 28, (w, p) -> shot(p, "06_black_look_behind"));
        step("black far", 40, (w, p) -> black(w, p, 18, FaceState.RED));
        step("shot far", 40, (w, p) -> shot(p, "07_black_far"));
        step("night", 5, (w, p) -> w.setTimeOfDay(18000));
        step("shot night", 60, (w, p) -> shot(p, "08_black_far_night"));
        step("black night close", 5, (w, p) -> black(w, p, 5, FaceState.RED));
        step("shot night close", 40, (w, p) -> shot(p, "09_black_close_night"));
        step("dusk", 5, (w, p) -> w.setTimeOfDay(12600));

        // White Smile, every phase.
        step("white spectral", 30, (w, p) -> white(w, p, WhitePhase.SPECTRAL, 0.35f));
        step("shot spectral", 40, (w, p) -> shot(p, "10_white_spectral"));
        step("white beckon", 5, (w, p) -> gesture(Gesture.BECKON));
        step("shot beckon", 30, (w, p) -> shot(p, "11_white_beckon"));
        step("white complete", 40, (w, p) -> white(w, p, WhitePhase.COMPLETE, 1.0f));
        step("shot complete", 40, (w, p) -> shot(p, "12_white_complete"));
        step("white turning", 5, (w, p) -> white(w, p, WhitePhase.TURNING, 1.0f));
        step("shot turning", 40, (w, p) -> shot(p, "13_white_turning"));
        step("white hostile", 5, (w, p) -> white(w, p, WhitePhase.HOSTILE, 1.0f));
        step("shot hostile", 40, (w, p) -> shot(p, "14_white_hostile"));
        step("white reach", 5, (w, p) -> gesture(Gesture.REACH));
        step("shot reach", 10, (w, p) -> shot(p, "15_white_reach"));

        // The vessel: two heads on one body.
        step("vessel", 30, (w, p) -> vessel(w, p, 0.0f));
        step("shot vessel", 40, (w, p) -> shot(p, "16_vessel_joined"));
        step("vessel split", 5, (w, p) -> split(0.65f));
        step("shot split", 30, (w, p) -> shot(p, "17_vessel_splitting"));

        // Both of them, and Black stepping between.
        step("pair", 30, SmileQaClient::pair);
        step("shot pair", 40, (w, p) -> shot(p, "18_black_between"));

        // Effects.
        step("particles", 5, SmileQaClient::particles);
        step("shot particles", 12, (w, p) -> shot(p, "19_particles"));
        step("static", 30, (w, p) -> SmileDirector.cinematic(p, "static", 40, 0.8f));
        step("shot static", 8, (w, p) -> shot(p, "20_cinematic_static"));

        // Black with his AI running: steps out and warns.
        step("live warning", 40, SmileQaClient::liveWarning);
        step("shot warning", 45, (w, p) -> shot(p, "21_black_live_warning"));
        step("vanish", 30, (w, p) -> {
            for (Entity entity : cast) {
                if (entity instanceof SmileBodyEntity body && body.isAlive()) {
                    body.vanish();
                }
            }
        });
        step("shot vanish", 6, (w, p) -> shot(p, "22_black_vanishing"));
        // The colour grade: the same view with and without it, morning and night.
        step("morning", 40, (w, p) -> {
            clear();
            w.setTimeOfDay(1500);
            p.teleport(w, origin.getX() + 0.5, origin.getY() + 6, origin.getZ() + 0.5, 200.0f, 8.0f);
            SmileConfig.INSTANCE.shader = true;
        });
        step("shot morning", 60, (w, p) -> shot(p, "24_grade_morning"));
        step("raw morning", 6, (w, p) -> SmileConfig.INSTANCE.shader = false);
        step("shot raw morning", 6, (w, p) -> shot(p, "25_no_grade_morning"));
        step("night", 40, (w, p) -> {
            w.setTimeOfDay(18000);
            SmileConfig.INSTANCE.shader = true;
        });
        step("shot night", 60, (w, p) -> shot(p, "26_grade_night"));
        step("raw night", 6, (w, p) -> SmileConfig.INSTANCE.shader = false);
        step("shot raw night", 6, (w, p) -> shot(p, "27_no_grade_night"));
        step("grade back on", 5, (w, p) -> SmileConfig.INSTANCE.shader = true);

        // The book in hand: the guide, the torn page, the ripped stub.
        step("book", 60, (w, p) -> {
            clear();
            ItemStack book = ((RitualBookItem) ModItems.FORGOTTEN_RITUAL).stackFor(SmileDirector.story(p));
            p.setStackInHand(Hand.MAIN_HAND, book);
            shot(p, "book:1,2,4,5,9,10");
        });
        // The altar put down with two of its stones: the other two places glow.
        step("marks", 40, (w, p) -> {
            clear();
            p.setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
            p.teleport(w, origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, 0.0f, 38.0f);
            BlockPos altar = origin.add(0, 0, 5);
            w.setBlockState(altar, ModBlocks.RITUAL_ALTAR.getDefaultState());
            w.setBlockState(altar.west(2), ModBlocks.RITUAL_STONE.getDefaultState());
            w.setBlockState(altar.south(2), ModBlocks.RITUAL_STONE.getDefaultState());
            SmileRitualManager.showSpots(w, altar);
            report("marked spots " + SmileRitualManager.markedSpots(w, altar));
        });
        step("shot marks", 10, (w, p) -> shot(p, "23_altar_marks"));
        step("unmark", 5, (w, p) -> {
            BlockPos altar = origin.add(0, 0, 5);
            for (BlockPos pos : new BlockPos[]{altar, altar.west(2), altar.south(2)}) {
                w.setBlockState(pos, net.minecraft.block.Blocks.AIR.getDefaultState());
            }
        });
        // Something leaning out from behind a tree trunk.
        step("peek", 10, (w, p) -> {
            clear();
            w.setTimeOfDay(14500);
            p.teleport(w, origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, 0.0f, 2.0f);
            BlockPos trunk = origin.add(0, 0, 7);
            for (int y = 0; y < 4; y++) {
                w.setBlockState(trunk.up(y), Blocks.DARK_OAK_LOG.getDefaultState());
            }
            Vec3d stand = EncounterDirector.peekSpot(w, p, w.getRandom());
            report("peek spot " + stand);
            if (stand != null) {
                SmileEntity black = EncounterDirector.spawnBlack(w, p, BlockPos.ofFloored(stand));
                if (black != null) {
                    black.refreshPositionAndAngles(stand.x, stand.y, stand.z, 0.0f, 0.0f);
                    pose(black, p);
                    black.gesture(Gesture.HEAD_TILT);
                    cast.add(black);
                }
            }
        });
        step("shot peek", 30, (w, p) -> shot(p, "28_peek_behind_tree"));
        step("unpeek", 5, (w, p) -> {
            clear();
            BlockPos trunk = origin.add(0, 0, 7);
            for (int y = 0; y < 4; y++) {
                w.setBlockState(trunk.up(y), Blocks.AIR.getDefaultState());
            }
        });
        // A red night, from a little way up.
        step("red night", 10, (w, p) -> {
            SmileChapterManager.jump(w, p, Chapter.BELL);
            long day = 2;
            while (!RedNight.redDay(w.getSeed(), day)) {
                day++;
            }
            w.setTimeOfDay(day * 24000L + 17000L);
            p.teleport(w, origin.getX() + 0.5, origin.getY() + 6, origin.getZ() + 0.5, 200.0f, 8.0f);
            report("red night " + day + " active " + RedNight.active(w, p, SmileDirector.story(p)));
        });
        step("shot red night", 160, (w, p) -> shot(p, "29_red_night"));
        // The first ritual, burning.
        step("ritual", 10, (w, p) -> {
            clear();
            w.setTimeOfDay(16000);
            BlockPos altar = origin.add(0, 0, 6);
            w.setBlockState(altar, ModBlocks.RITUAL_ALTAR.getDefaultState());
            for (BlockPos spot : SmileRitualManager.spots(altar)) {
                w.setBlockState(spot, ModBlocks.RITUAL_STONE.getDefaultState());
            }
            p.teleport(w, origin.getX() + 0.5, origin.getY() + 1, origin.getZ() - 0.5, 0.0f, 22.0f);
            report("ritual began " + SmileRitualManager.begin(w, p, altar, "first"));
        });
        step("shot ritual", 140, (w, p) -> shot(p, "30_ritual_blood"));
        step("shot ritual late", 120, (w, p) -> shot(p, "31_ritual_blood_late"));
        step("finish", 60, SmileQaClient::finish);
    }

    public static void init() {
        String property = System.getProperty("thesmile.qa", "");
        enabled = property.equals("1") || property.equalsIgnoreCase("true")
                || "1".equals(System.getenv("THESMILE_QA"));
        if (!enabled) {
            return;
        }
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            if (server.isDedicated()) {
                enabled = false;
                return;
            }
            index = 0;
            wait = STEPS.get(0).delay();
            SmileConfig.INSTANCE.enabled = false; // nothing unscripted in the frame
            TheSmile.LOGGER.info("[THE SMILE QA] client scenario armed with {} steps", STEPS.size());
        });
        ServerTickEvents.END_SERVER_TICK.register(SmileQaClient::onTick);
    }

    private static void onTick(MinecraftServer server) {
        if (!enabled) {
            return;
        }
        List<ServerPlayerEntity> players = server.getPlayerManager().getPlayerList();
        if (players.isEmpty() || !(players.get(0).getEntityWorld() instanceof ServerWorld world)) {
            return;
        }
        ServerPlayerEntity player = players.get(0);
        if (--wait > 0) {
            return;
        }
        if (index >= STEPS.size()) {
            enabled = false;
            return;
        }
        Step step = STEPS.get(index);
        try {
            step.action().accept(world, player);
            report(step.label() + " ok");
        } catch (RuntimeException exception) {
            TheSmile.LOGGER.error("[THE SMILE QA] step {} failed", step.label(), exception);
            report(step.label() + " FAILED: " + exception);
        }
        index++;
        if (index < STEPS.size()) {
            wait = STEPS.get(index).delay();
        }
    }

    // ------------------------------------------------------------------ steps

    /** Away from anything earlier tests built, with no mobs to walk into frame. */
    private static void travel(ServerWorld world, ServerPlayerEntity player) {
        world.getServer().setDifficulty(Difficulty.PEACEFUL, true);
        BlockPos far = player.getBlockPos().add(320, 0, 320);
        world.getChunk(far);
        BlockPos top = world.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, far);
        player.teleport(world, top.getX() + 0.5, top.getY() + 1, top.getZ() + 0.5, 0.0f, 0.0f);
        report("travelled to " + top.toShortString());
    }

    /** A flat, cleared strip of ground in front of the camera, at dusk. */
    private static void stage(ServerWorld world, ServerPlayerEntity player) {
        world.setTimeOfDay(12600);
        world.setWeather(24000, 0, false, false);
        BlockPos top = world.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, player.getBlockPos());
        origin = top;
        for (int x = -9; x <= 9; x++) {
            for (int z = -3; z <= 26; z++) {
                world.setBlockState(origin.add(x, -1, z), Blocks.GRASS_BLOCK.getDefaultState());
                for (int y = 0; y <= 9; y++) {
                    world.setBlockState(origin.add(x, y, z), Blocks.AIR.getDefaultState());
                }
                world.setBlockState(origin.add(x, -2, z), Blocks.DIRT.getDefaultState());
            }
        }
        // A few dead trunks for a silhouette to stand among.
        for (int[] trunk : new int[][]{{-6, 14}, {5, 17}, {-3, 22}, {7, 23}}) {
            for (int y = 0; y < 6; y++) {
                world.setBlockState(origin.add(trunk[0], y, trunk[1]), Blocks.DARK_OAK_LOG.getDefaultState());
            }
        }
        player.getAbilities().invulnerable = true;
        player.sendAbilitiesUpdate();
        camera(world, player);
        report("stage at " + origin.toShortString());
    }

    private static void camera(ServerWorld world, ServerPlayerEntity player) {
        player.teleport(world, origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, 0.0f, 4.0f);
    }

    private static void clear() {
        for (Entity entity : cast) {
            entity.discard();
        }
        cast.clear();
    }

    private static SmileEntity black(ServerWorld world, ServerPlayerEntity player, int distance, FaceState face) {
        clear();
        camera(world, player);
        SmileEntity black = EncounterDirector.spawnBlack(world, player, origin.add(0, 0, distance));
        if (black != null) {
            pose(black, player);
            black.setFace(face);
            cast.add(black);
        }
        return black;
    }

    private static void white(ServerWorld world, ServerPlayerEntity player, WhitePhase phase, float solid) {
        clear();
        camera(world, player);
        WhiteSmileEntity white = EncounterDirector.spawnWhite(world, player, origin.add(0, 0, 4), phase);
        if (white != null) {
            pose(white, player);
            white.setMaterialized(solid);
            cast.add(white);
        }
    }

    private static void vessel(ServerWorld world, ServerPlayerEntity player, float split) {
        clear();
        camera(world, player);
        VesselEntity vessel = ModEntities.VESSEL.create(world);
        if (vessel == null) {
            report("vessel could not be created");
            return;
        }
        vessel.refreshPositionAndAngles(origin.getX() + 0.5, origin.getY(), origin.getZ() + 5.5, 180.0f, 0.0f);
        vessel.setHeadYaw(180.0f);
        vessel.setBodyYaw(180.0f);
        vessel.setAiDisabled(true);
        vessel.setSplit(split);
        world.spawnEntity(vessel);
        cast.add(vessel);
    }

    private static void split(float value) {
        for (Entity entity : cast) {
            if (entity instanceof VesselEntity vessel) {
                vessel.setSplit(value);
            }
        }
    }

    private static void pair(ServerWorld world, ServerPlayerEntity player) {
        clear();
        camera(world, player);
        WhiteSmileEntity white = EncounterDirector.spawnWhite(world, player, origin.add(1, 0, 9), WhitePhase.COMPLETE);
        SmileEntity black = EncounterDirector.spawnBlack(world, player, origin.add(-1, 0, 4));
        if (white != null) {
            pose(white, player);
            cast.add(white);
        }
        if (black != null) {
            pose(black, player);
            if (white != null) {
                black.faceTowards(white.getPos());
                black.setHeadYaw(black.getYaw());
                black.setBodyYaw(black.getYaw());
            }
            black.gesture(Gesture.PALM_STOP);
            cast.add(black);
        }
    }

    private static void particles(ServerWorld world, ServerPlayerEntity player) {
        clear();
        camera(world, player);
        Vec3d at = Vec3d.ofBottomCenter(origin.add(0, 1, 5));
        world.spawnParticles(player, ModParticles.SPECTRAL_WISP, true, at.x - 1.5, at.y, at.z, 40, 0.5, 0.8, 0.5, 0.01);
        world.spawnParticles(player, ModParticles.VOID_ASH, true, at.x + 1.5, at.y, at.z, 60, 0.5, 0.8, 0.5, 0.01);
        world.spawnParticles(player, ModParticles.RITUAL_GLYPH, true, at.x, at.y + 0.5, at.z + 1, 30, 1.2, 0.4, 0.3, 0.0);
    }

    private static void liveWarning(ServerWorld world, ServerPlayerEntity player) {
        clear();
        camera(world, player);
        SmileEntity black = EncounterDirector.spawnBlack(world, player, origin.add(2, 0, 6));
        if (black != null) {
            black.brain().setFocus(player);
            black.brain().warn("NOT HIM");
            cast.add(black);
            report("live black mode " + black.brain().mode());
        }
    }

    private static void finish(ServerWorld world, ServerPlayerEntity player) {
        clear();
        StringBuilder builder = new StringBuilder();
        for (String line : REPORT) {
            builder.append(line).append('\n');
        }
        try {
            Path path = Path.of("thesmile_qa_client.txt");
            Files.writeString(path, builder.toString());
            TheSmile.LOGGER.info("[THE SMILE QA] report written to {}", path.toAbsolutePath());
        } catch (Exception exception) {
            TheSmile.LOGGER.warn("[THE SMILE QA] could not write the report", exception);
        }
        shot(player, "done");
    }

    // ---------------------------------------------------------------- helpers

    /** Freezes a body in place facing the camera, as a statue (NoAI). */
    private static void pose(SmileBodyEntity body, ServerPlayerEntity player) {
        body.faceTowards(player.getEyePos());
        body.setHeadYaw(body.getYaw());
        body.setBodyYaw(body.getYaw());
        body.setAiDisabled(true);
    }

    private static void gesture(Gesture gesture) {
        for (Entity entity : cast) {
            if (entity instanceof SmileBodyEntity body) {
                body.gesture(gesture);
            }
        }
    }

    private static void shot(ServerPlayerEntity player, String name) {
        ServerPlayNetworking.send(player, new QaShotPayload(name));
        report("shot " + name);
    }

    private static void report(String line) {
        REPORT.add(line);
        TheSmile.LOGGER.info("[THE SMILE QA] {}", line);
    }
}
