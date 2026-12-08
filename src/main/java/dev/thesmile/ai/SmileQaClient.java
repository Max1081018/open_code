package dev.thesmile.ai;

import dev.thesmile.TheSmile;
import dev.thesmile.SmileConfig;
import dev.thesmile.entity.FaceState;
import dev.thesmile.entity.Gesture;
import dev.thesmile.entity.SmileBodyEntity;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.entity.WhitePhase;
import dev.thesmile.entity.WhiteSmileEntity;
import dev.thesmile.net.QaShotPayload;
import dev.thesmile.registry.ModParticles;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.BlockState;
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
    private static BlockPos welcomeAt;
    private static int phoneFrames;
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
        step("white turning", 5, (w, p) -> white(w, p, WhitePhase.TURNING, 1.0f));
        step("shot turning", 40, (w, p) -> shot(p, "13_white_turning"));
        step("white hostile", 5, (w, p) -> white(w, p, WhitePhase.HOSTILE, 1.0f));
        step("shot hostile", 40, (w, p) -> shot(p, "14_white_hostile"));
        step("white reach", 5, (w, p) -> gesture(Gesture.REACH));
        step("shot reach", 10, (w, p) -> shot(p, "15_white_reach"));

        // The first time the white one is seen: far off, at night, faint.
        step("arrival", 10, (w, p) -> {
            clear();
            w.setTimeOfDay(17500);
            camera(w, p);
            WhiteSmileEntity white = EncounterDirector.spawnWhite(w, p, origin.add(-2, 0, 24), WhitePhase.SPECTRAL);
            if (white != null) {
                pose(white, p);
                white.setMaterialized(0.5f);
                cast.add(white);
            }
        });
        step("shot arrival", 60, (w, p) -> shot(p, "16_white_arrives_far"));
        // Their signs: Black's red on dark oak, the white one's pale on birch.
        step("signs", 10, (w, p) -> {
            clear();
            w.setTimeOfDay(15000);
            p.teleport(w, origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, 0.0f, 12.0f);
            Vec3d eye = p.getPos();
            SmileSigns.place(w, origin.add(-1, 0, 3), eye, SmileSigns.Voice.BLACK, "IT IS COMING");
            SmileSigns.place(w, origin.add(1, 0, 3), eye, SmileSigns.Voice.WHITE, "can i come in");
        });
        step("shot signs", 40, (w, p) -> shot(p, "17_signs"));
        step("unsign", 5, (w, p) -> {
            w.setBlockState(origin.add(-1, 0, 3), Blocks.AIR.getDefaultState());
            w.setBlockState(origin.add(1, 0, 3), Blocks.AIR.getDefaultState());
            w.setTimeOfDay(12600);
        });

        // Both of them, and Black stepping between.
        step("pair", 30, SmileQaClient::pair);
        step("shot pair", 40, (w, p) -> shot(p, "18_black_between"));

        // Effects.
        step("particles", 5, SmileQaClient::particles);
        step("shot particles", 12, (w, p) -> shot(p, "19_particles"));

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

        // Something leaning out from behind a tree trunk.
        step("peek", 10, (w, p) -> {
            clear();
            w.setTimeOfDay(14500);
            p.teleport(w, origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, 0.0f, 2.0f);
            BlockPos trunk = origin.add(0, 0, 11); // peeking starts 8 blocks out
            for (int y = 0; y < 4; y++) {
                w.setBlockState(trunk.up(y), Blocks.DARK_OAK_LOG.getDefaultState());
            }
            // Where a player looks is where their head points; a teleport turns the body
            // only, and the client would turn the head a tick later. Turn it now.
            faceHead(p, 0.0f);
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
            BlockPos trunk = origin.add(0, 0, 11); // peeking starts 8 blocks out
            for (int y = 0; y < 4; y++) {
                w.setBlockState(trunk.up(y), Blocks.AIR.getDefaultState());
            }
        });
        // A red night, from a little way up.
        step("red night", 10, (w, p) -> {
            SmileDirector.setDay(p, 4);
            long day = 2;
            while (!RedNight.redDay(w.getSeed(), day)) {
                day++;
            }
            w.setTimeOfDay(day * 24000L + 17000L);
            p.teleport(w, origin.getX() + 0.5, origin.getY() + 6, origin.getZ() + 0.5, 200.0f, 8.0f);
            report("red night " + day + " active " + RedNight.active(w, p, SmileDirector.story(p)));
        });
        step("shot red night", 160, (w, p) -> shot(p, "29_red_night"));
        // Behind you: what is there when you turn round.
        step("behind", 10, (w, p) -> {
            clear();
            w.setTimeOfDay(18000);
            camera(w, p);
            SmileEntity black = EncounterDirector.spawnBlack(w, p, origin.add(0, 0, 2));
            if (black != null) {
                pose(black, p);
                black.setFace(FaceState.RED);
                cast.add(black);
            }
        });
        step("shot behind", 40, (w, p) -> shot(p, "30_right_behind_you"));
        // The welcome sign, as it goes up a few seconds after joining.
        step("welcome", 10, (w, p) -> {
            clear();
            w.setTimeOfDay(12400);
            p.teleport(w, origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, 0.0f, 14.0f);
            faceHead(p, 0.0f);
            welcomeAt = SmileWelcome.place(w, p, "welcome|to the smile|:)");
            report(welcomeAt == null ? "welcome sign: nowhere to put it" : "welcome sign at " + welcomeAt.toShortString());
        });
        step("shot welcome", 40, (w, p) -> shot(p, "31_welcome_sign"));
        // Look away, look back: it says something else now.
        step("welcome turns", 5, (w, p) -> {
            if (welcomeAt != null) {
                SmileSigns.rewrite(w, welcomeAt, SmileSigns.Voice.WHITE, "now you|can't leave|:)", true);
            }
            w.setTimeOfDay(13600);
        });
        step("shot welcome turned", 30, (w, p) -> shot(p, "32_welcome_changed"));
        step("unwelcome", 5, (w, p) -> SmileTraces.tick(w, true));
        // The animals all stop and look at the same spot behind you.
        step("stare", 10, (w, p) -> {
            clear();
            w.setTimeOfDay(13000);
            p.teleport(w, origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, 0.0f, 4.0f);
            faceHead(p, 0.0f);
            int[][] at = {{-4, 7}, {-1, 9}, {2, 6}, {5, 8}};
            float[] yaws = {90.0f, 250.0f, 30.0f, 300.0f};
            for (int i = 0; i < at.length; i++) {
                net.minecraft.entity.passive.CowEntity cow = net.minecraft.entity.EntityType.COW.create(w);
                if (cow != null) {
                    cow.refreshPositionAndAngles(origin.getX() + 0.5 + at[i][0], origin.getY(), origin.getZ() + 0.5 + at[i][1],
                            yaws[i], 0.0f);
                    cow.setHeadYaw(yaws[i]);
                    cow.setBodyYaw(yaws[i]);
                    w.spawnEntity(cow);
                    cast.add(cow);
                }
            }
        });
        step("stare starts", 5, (w, p) -> report("animals stare: " + SmileTricks.stare(w, p)));
        step("shot stare", 90, (w, p) -> shot(p, "33_animals_stare"));
        step("unstare", 5, (w, p) -> {
            SmileTricks.forget(p.getUuid());
            clear();
        });
        // Walking home at night: something is already standing at the door.
        step("door", 10, (w, p) -> {
            clear();
            w.setTimeOfDay(14200);
            BlockPos wall = origin.add(0, 0, 17);
            for (int dx = -4; dx <= 4; dx++) {
                for (int dy = 0; dy < 4; dy++) {
                    w.setBlockState(wall.add(dx, dy, 0), Blocks.SPRUCE_PLANKS.getDefaultState());
                }
            }
            BlockState lower = Blocks.SPRUCE_DOOR.getDefaultState().with(net.minecraft.block.DoorBlock.FACING,
                    net.minecraft.util.math.Direction.NORTH);
            w.setBlockState(wall, lower.with(net.minecraft.block.DoorBlock.HALF,
                    net.minecraft.block.enums.DoubleBlockHalf.LOWER));
            w.setBlockState(wall.up(), lower.with(net.minecraft.block.DoorBlock.HALF,
                    net.minecraft.block.enums.DoubleBlockHalf.UPPER));
            w.setBlockState(wall.add(-2, 2, -1), Blocks.WALL_TORCH.getDefaultState().with(
                    net.minecraft.block.WallTorchBlock.FACING, net.minecraft.util.math.Direction.NORTH));
            p.teleport(w, origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, 0.0f, 2.0f);
            faceHead(p, 0.0f);
            SmileEntity black = EncounterDirector.spawnBlack(w, p, wall.north());
            if (black != null) {
                pose(black, p);
                black.setFace(FaceState.RED);
                cast.add(black);
            }
        });
        step("shot door", 50, (w, p) -> shot(p, "34_at_the_door"));
        step("undoor", 5, (w, p) -> {
            clear();
            BlockPos wall = origin.add(0, 0, 17);
            for (int dx = -4; dx <= 4; dx++) {
                for (int dy = 0; dy < 4; dy++) {
                    w.setBlockState(wall.add(dx, dy, 0), Blocks.AIR.getDefaultState());
                }
            }
            w.setBlockState(wall.add(-2, 2, -1), Blocks.AIR.getDefaultState());
        });
        // A chest opening by itself.
        step("chest", 10, (w, p) -> {
            w.setTimeOfDay(13000);
            BlockPos box = origin.add(0, 0, 4);
            w.setBlockState(box, Blocks.CHEST.getDefaultState().with(net.minecraft.block.ChestBlock.FACING,
                    net.minecraft.util.math.Direction.NORTH));
            p.teleport(w, origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, 0.0f, 22.0f);
            faceHead(p, 0.0f);
        });
        step("chest opens", 5, (w, p) -> report("chest lid: " + SmileTricks.lid(w, p, origin.add(0, 0, 4))));
        step("shot chest", 14, (w, p) -> shot(p, "35_chest_opens"));
        step("unchest", 70, (w, p) -> {
            SmileTricks.forget(p.getUuid());
            w.setBlockState(origin.add(0, 0, 4), Blocks.AIR.getDefaultState());
        });
        // On a phone the filter waits for "Filter on phones", and comes on as soon as it is switched on.
        step("phone", 5, (w, p) -> {
            w.setTimeOfDay(18000);
            SmileConfig.INSTANCE.shader = true;
            SmileConfig.INSTANCE.shaderOnMobile = false;
            dev.thesmile.client.SmileShader.pretendPhone(true);
        });
        step("phone settles", 40, (w, p) -> phoneFrames = dev.thesmile.client.SmileShader.framesDrawn());
        step("phone switch on", 60, (w, p) -> {
            report("phone, switch off: frames drawn with the filter " + (dev.thesmile.client.SmileShader.framesDrawn() - phoneFrames));
            SmileConfig.INSTANCE.shaderOnMobile = true;
            phoneFrames = dev.thesmile.client.SmileShader.framesDrawn();
        });
        step("phone filter on", 60, (w, p) -> report("phone, switch on: frames drawn with the filter "
                + (dev.thesmile.client.SmileShader.framesDrawn() - phoneFrames)));
        step("not a phone", 5, (w, p) -> {
            SmileConfig.INSTANCE.shaderOnMobile = false;
            dev.thesmile.client.SmileShader.pretendPhone(false);
        });
        // The mod in Mod Menu's list, and its settings screen.
        step("mods screen", 10, (w, p) -> shot(p, "screen:mods"));
        step("config screen", 60, (w, p) -> shot(p, "screen:config"));
        step("finish", 60, SmileQaClient::finish);
    }

    /** Whether the screenshot scenario is running in this game. */
    public static boolean running() {
        return enabled;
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
        faceHead(player, 0.0f);
    }

    private static void faceHead(ServerPlayerEntity player, float yaw) {
        player.setHeadYaw(yaw);
        player.prevHeadYaw = yaw;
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

    private static void pair(ServerWorld world, ServerPlayerEntity player) {
        clear();
        camera(world, player);
        WhiteSmileEntity white = EncounterDirector.spawnWhite(world, player, origin.add(1, 0, 9), WhitePhase.TURNING);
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
    }

    private static void liveWarning(ServerWorld world, ServerPlayerEntity player) {
        clear();
        camera(world, player);
        SmileEntity black = EncounterDirector.spawnBlack(world, player, origin.add(2, 0, 6));
        if (black != null) {
            black.brain().setFocus(player);
            black.brain().warn("NOT SAFE");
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
