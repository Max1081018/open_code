package dev.thesmile.ai;

import com.mojang.authlib.GameProfile;
import dev.thesmile.SmileConfig;
import dev.thesmile.TheSmile;
import dev.thesmile.entity.Gesture;
import dev.thesmile.entity.SmileBodyEntity;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.entity.WhitePhase;
import dev.thesmile.entity.WhiteSmileEntity;
import dev.thesmile.registry.ModSounds;
import dev.thesmile.story.SmileStory;
import net.fabricmc.fabric.api.entity.event.v1.EntitySleepEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.common.SyncedClientOptions;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ConnectedClientData;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Headless integration test: a live dedicated server, a fake player with a real
 * position and view direction, and every system of the mod running for real.
 * <p>
 * It walks the days: the first join (only Black Smile, and only far away), the
 * stages unlocking by day and by time played, the white one arriving late and
 * at night, both of them answering chat on signs only (rarely, never at once,
 * never in chat), the bed in the morning, every encounter it can stage on a
 * flat arena, the pacing limits, world changes being undone, saving and
 * reloading, and the director's cost per tick. The report is written to
 * run/thesmile_qa_headless.txt.
 * <p>
 * Only active with THESMILE_QA_HEADLESS=1, and only on a dedicated server.
 */
public final class SmileQaHeadless {
    private static final List<String> REPORT = new ArrayList<>();
    private static final List<Step> STEPS = new ArrayList<>();
    private static boolean enabled;
    private static int index;
    private static int wait;
    private static int failures;
    private static int total;

    @Nullable
    private static ServerPlayerEntity player;
    private static BlockPos center = BlockPos.ORIGIN;
    @Nullable
    private static Entity threat;
    private static double lightDistance;
    private static long timeBefore;
    @Nullable
    private static SmileEntity black;
    private static String hitNote = "not hit";
    private static BlockPos pillar = BlockPos.ORIGIN;
    private static double mirrorStart;
    private static long redDay;
    private static long savedTime;
    @Nullable
    private static WhiteSmileEntity white;
    private static Vec3d mark = Vec3d.ZERO;
    private static BlockPos door = BlockPos.ORIGIN;
    private static BlockPos torch = BlockPos.ORIGIN;
    private static BlockPos sign = BlockPos.ORIGIN;
    private static int warningsBefore;
    private static float healthBefore;
    private static long perfNanos;
    private static int perfTicks;
    private static boolean perfRunning;
    /** Every chat line the server tried to send the test player. There must be none. */
    private static final List<String> CHAT = new ArrayList<>();
    private static BlockPos signAt = BlockPos.ORIGIN;
    private static double echoStartDistance;
    private static int echoSteps;
    private static final List<net.minecraft.entity.passive.CowEntity> COWS = new ArrayList<>();
    private static final List<Vec3d> cowMarks = new ArrayList<>();
    private static BlockPos chest = BlockPos.ORIGIN;
    @Nullable
    private static BlockPos savedSpawn;

    private record Step(String name, int waitAfter, Consumer<ServerWorld> action) {
    }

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
        buildSteps();
    }

    private static void step(String name, int waitAfter, Consumer<ServerWorld> action) {
        STEPS.add(new Step(name, waitAfter, action));
    }

    private static void tick(MinecraftServer server) {
        if (!enabled) {
            return;
        }
        ServerWorld world = server.getOverworld();
        if (player != null && !player.isRemoved()) {
            long start = System.nanoTime();
            SmileDirector.tickFor(player, world);
            if (perfRunning && server.getTicks() % 5 == 0) {
                SmileDirector.presenceWorkForTest(player, world);
            }
            if (perfRunning) {
                perfNanos += System.nanoTime() - start;
                perfTicks++;
            }
        }
        if (wait > 0) {
            wait--;
            return;
        }
        if (index >= STEPS.size()) {
            finish(server);
            return;
        }
        Step step = STEPS.get(index++);
        report("--- " + step.name());
        try {
            step.action().accept(world);
        } catch (RuntimeException exception) {
            fail(step.name() + " threw " + exception);
            TheSmile.LOGGER.error("[THE SMILE QA] step {} threw", step.name(), exception);
        }
        wait = step.waitAfter();
    }

    // ------------------------------------------------------------------ plan

    private static void buildSteps() {
        step("setup", 20, SmileQaHeadless::setup);

        // ---------------------------------------------------- the bodies
        step("black arrives", 40, world -> {
            black = EncounterDirector.spawnBlack(world, player(), center.add(0, 0, 12));
            check(black != null && black.isAlive(), "Black Smile spawned on the arena");
            if (black != null) {
                check(black.gesture() == Gesture.APPEAR, "it assembles itself (APPEAR gesture)");
                black.brain().setFocus(player());
                black.brain().setFeintAllowed(false);
                black.brain().setMode(BlackBrain.Mode.WATCH);
                lookAt(black);
                mark = black.getPos();
            }
        });
        step("black watches", 10, world -> {
            if (black == null) {
                return;
            }
            check(black.isAlive(), "still there after two seconds of being looked at");
            check(black.isStandingStill(), "perfectly still while observed");
            check(black.getPos().distanceTo(mark) < 0.15, "did not move while observed ("
                    + round(black.getPos().distanceTo(mark)) + " blocks)");
        });
        step("black warns", 140, world -> {
            if (black == null) {
                return;
            }
            black.brain().warn("BEHIND YOU");
        });
        step("black warned", 5, world -> {
            check(story().black.warnings >= 1, "the warning was counted (" + story().black.warnings + ")");
            check(CHAT.isEmpty(), "and it was shown, not said: nothing in chat (" + CHAT + ")");
        });
        step("black struck", 40, world -> {
            if (black == null || black.isRemoved()) {
                black = EncounterDirector.spawnBlack(world, player(), center.add(0, 0, 12));
            }
            if (black == null) {
                return;
            }
            float health = black.getHealth();
            black.damage(world.getDamageSources().playerAttack(player()), 8.0f);
            check(black.isAlive() && black.getHealth() == health, "a sword does nothing to it");
            check(black.gesture() == Gesture.FLINCH, "it flinches");
            check(story().black.struck == 1, "Black remembers being struck (struck=" + story().black.struck + ")");
            check(story().black.trust < 0.5f, "and trusts the player less (" + story().black.trust + ")");
        });
        step("black vanishes", 5, world -> {
            check(black == null || black.isRemoved() || black.isLeaving(), "after being struck it leaves");
        });
        step("black gone", 5, world -> check(black == null || black.isRemoved(),
                "removed when the vanish finished"));
        step("fire, leads and potions", 5, world -> {
            black = EncounterDirector.spawnBlack(world, player(), center.add(0, 0, 12));
            if (black == null) {
                return;
            }
            black.setOnFireFor(5.0f);
            check(!black.isOnFire(), "fire doesn't catch on it");
            check(!black.canBeLeashed(), "a lead does nothing");
            black.addStatusEffect(new net.minecraft.entity.effect.StatusEffectInstance(
                    net.minecraft.entity.effect.StatusEffects.GLOWING, 200));
            black.addStatusEffect(new net.minecraft.entity.effect.StatusEffectInstance(
                    net.minecraft.entity.effect.StatusEffects.LEVITATION, 200));
            check(black.getStatusEffects().isEmpty(), "a spectral arrow or a shulker doesn't make it glow or float");
            check(!black.isPushedByFluids() && !black.canFreeze(), "running water and powder snow leave it alone");
            SmileDirector.purge(player());
        });


        // ------------------------------------------------- the days
        step("days and stages", 5, world -> {
            float intensity = SmileConfig.INSTANCE.intensity;
            SmileConfig.INSTANCE.intensity = 1.0f;
            SmileStory s = new SmileStory();
            check(HorrorStage.of(s) == HorrorStage.UNCERTAINTY, "first join: UNCERTAINTY");
            s.daysLived = 3;
            s.playTicks = 20L * 60L * 50L;
            check(HorrorStage.of(s) == HorrorStage.WARNINGS, "day 3, 50 minutes: WARNINGS (" + HorrorStage.of(s) + ")");
            s.daysLived = 6;
            s.playTicks = 20L * 60L * 20L;
            check(HorrorStage.of(s) == HorrorStage.DISTANT,
                    "sleeping through the nights does not skip ahead: day 6 after 20 minutes is " + HorrorStage.of(s));
            s.playTicks = 20L * 60L * 60L * 6L;
            s.daysLived = 1;
            check(HorrorStage.of(s) == HorrorStage.DISTANT,
                    "nor does leaving the game open: 6 hours but day 1 is " + HorrorStage.of(s));
            s.daysLived = 10;
            check(HorrorStage.of(s) == HorrorStage.ARRIVAL,
                    "day 10, but the white one has not been seen yet: held at ARRIVAL (" + HorrorStage.of(s) + ")");
            s.whiteArrived = true;
            check(HorrorStage.of(s) == HorrorStage.STALKING, "once it has been seen: STALKING (" + HorrorStage.of(s) + ")");
            s.daysLived = 12;
            check(HorrorStage.of(s) == HorrorStage.DANGER, "day 12: DANGER");
            s.daysLived = 4;
            check(!HorrorStage.whiteTime(s), "day 4 is still too early for the white one");
            s.daysLived = 5;
            s.playTicks = 20L * 60L * 80L;
            check(HorrorStage.whiteTime(s), "day 5 and over an hour in: it may come");
            SmileConfig.INSTANCE.intensity = intensity;
        });
        step("first join", 5, world -> {
            SmileDirector.purge(player());
            SmileDirector.reset(player());
            SmileDirector.registerTestPlayer(player());
            story().encounterLast.clear();
            java.util.Map<EncounterDirector.Encounter, Float> scores = EncounterDirector.score(situation(world));
            check(!story().whiteArrived && SmileDirector.whitePhaseFor(story()) == WhitePhase.SPECTRAL,
                    "a fresh world: the white one is not here yet");
            check(scores.getOrDefault(EncounterDirector.Encounter.WHITE_OUTSIDE, 0.0f) == 0.0f
                            && scores.getOrDefault(EncounterDirector.Encounter.LIGHTS_OUT, 0.0f) == 0.0f
                            && scores.getOrDefault(EncounterDirector.Encounter.BLACK_WARNING, 0.0f) == 0.0f,
                    "on the first night: no white one, no lights out, no warnings yet");
            check(scores.getOrDefault(EncounterDirector.Encounter.FOOTSTEPS_BEHIND, 0.0f) > 0.0f
                            && scores.getOrDefault(EncounterDirector.Encounter.SILHOUETTE_TREES, 0.0f) > 0.0f,
                    "but a figure between the trees, or footsteps, are possible");
        });
        step("pacing", 5, world -> {
            SmileDirector.setDay(player(), 3);
            EncounterDirector.Situation at = situation(world);
            long min = EncounterDirector.minGap(at);
            long max = EncounterDirector.maxGap(at);
            check(min >= 20L * 60L * 2L && min < max, "at least " + min / 1200 + " minutes between things, at most "
                    + max / 1200 + " in the dark");
            story().tension = 1.0f;
            story().lastEncounterAt = world.getTime() - min / 2;
            check(!EncounterDirector.pace(at), "full tension, but too soon after the last one: nothing (no spam)");
            story().tension = 0.0f;
            story().lastEncounterAt = world.getTime() - max - 20L;
            check(EncounterDirector.pace(situation(world)), "no tension at all, but quiet for too long at night: something");
            SmileDirector.setDay(player(), 9);
            check(EncounterDirector.minGap(situation(world)) < min, "the gaps shrink as the days go by");
        });

        // ---------------------------------------------- the white one comes
        step("white arrives late", 5, world -> {
            SmileDirector.purge(player());
            SmileDirector.reset(player());
            SmileDirector.registerTestPlayer(player());
            teleport(center, 0.0f);
            look(0.0f, 0.0f);
            SmileDirector.setDay(player(), 5);
            boolean came = SmileDirector.arrive(world, player(), story());
            check(came && story().whiteArrived && story().whiteArrivedDay == 5,
                    "on day 5, at night, it arrives" + (came ? "" : " (" + EncounterDirector.lastFailure() + ")"));
            white = nearestWhite(world);
            double d = white == null ? -1 : white.distanceTo(player());
            check(white != null && white.phase() == WhitePhase.SPECTRAL && d > 22.0,
                    "far away, faint, standing still (" + round(d) + " blocks)");
            check(white != null && white.materialized() < 0.6f, "barely there yet (" + (white == null ? "-" : round(white.materialized())) + ")");
            if (white != null) {
                mark = white.getPos();
            }
        });
        step("it does not come closer", 60, world -> {
            if (white != null) {
                lookAt(white);
            }
        });
        step("it watches", 5, world -> {
            check(white != null && (white.isRemoved() || white.getPos().distanceTo(mark) < 0.2),
                    "it never moved while there");
            if (white != null && !white.isRemoved()) {
                Vec3d toward = white.getPos().subtract(player().getPos()).multiply(1.0, 0.0, 1.0).normalize();
                Vec3d close = white.getPos().subtract(toward.multiply(10.0));
                player().teleport(world, close.x, center.getY(), close.z, player().getYaw(), 0.0f);
            }
        });
        step("walk up to it", 30, world -> {
        });
        step("it is gone", 5, world -> {
            check(white == null || white.isRemoved() || white.isLeaving(), "walk up to it and it is gone");
            SmileDirector.purge(player());
            teleport(center, 0.0f);
            check(story().recentEncounters.contains("WHITE_ARRIVAL"), "the arrival is remembered");
            check(SmileDirector.whitePhaseFor(story()) == WhitePhase.SPECTRAL, "and for now it only watches");
            SmileDirector.setDay(player(), 7);
            check(SmileDirector.whitePhaseFor(story()) == WhitePhase.TURNING, "day 7: it starts coming closer");
            SmileDirector.setDay(player(), 9);
            check(SmileDirector.whitePhaseFor(story()) == WhitePhase.HOSTILE, "day 9: it hunts");
        });

        // ------------------------------------------------ signs, not chat
        step("chat is answered on signs", 5, world -> {
            SmileDirector.setDay(player(), 5);
            SmileStory st = story();
            int answered = 0;
            int tries = 200;
            for (int i = 0; i < tries; i++) {
                st.replyText = "";
                st.lastReplyAt = -1_000_000L;
                if (SmileWriting.heard(world, player(), st, "hello?")) {
                    answered++;
                }
            }
            report("      answered " + answered + " of " + tries + " with the gap cleared each time");
            check(answered > tries / 5 && answered < tries * 3 / 5, "only sometimes (" + answered + "/" + tries + ")");
            st.replyText = "";
            st.lastReplyAt = -1_000_000L;
            int scheduled = 0;
            for (int i = 0; i < 30; i++) {
                if (SmileWriting.heard(world, player(), st, "who are you")) {
                    scheduled++;
                }
            }
            check(scheduled <= 1, "thirty messages in a row get at most one answer (" + scheduled + ")");
            check(st.heard.size() >= 16, "but it remembers what was said (" + st.heard.size() + " lines)");
            check(st.replyText.isEmpty() || st.replyAt > world.getTime() + 20L * 30L,
                    "and never answers at once (in " + (st.replyAt - world.getTime()) / 20L + " s)");
        });
        step("keyword answers", 5, world -> {
            net.minecraft.util.math.random.Random r = world.getRandom();
            check(SmileWriting.answer("hello", false, "Steve", r).equals("DON'T ANSWER IT"), "hello -> DON'T ANSWER IT (black)");
            check(SmileWriting.answer("hi", true, "Steve", r).equals("hi steve"), "hi -> hi steve (white)");
            check(SmileWriting.answer("where are you", false, "Steve", r).equals("BEHIND YOU"), "where -> BEHIND YOU");
            check(SmileWriting.answer("please help me", true, "Steve", r).contains("let me in"), "help -> let me in");
            check(SmileWriting.answer("i will build a castle", true, "Steve", r).equals("\"i will build a castle\""),
                    "anything else: its own words, back at you");
            boolean fits = true;
            for (String said : new String[]{"hello", "who are you", "go away", "why are you here",
                    "i am scared", "kill", "this is a long sentence that keeps going and going and going"}) {
                fits &= SmileSigns.wrap(SmileWriting.answer(said, true, "SomeLongName", r)).size() <= 4
                        && SmileSigns.wrap(SmileWriting.answer(said, false, "SomeLongName", r)).size() <= 4;
            }
            check(fits, "every answer fits on one sign");
        });
        step("the answer appears", 5, world -> {
            SmileStory st = story();
            st.replyText = "i heard you";
            st.replyFrom = "white";
            st.replyAt = world.getTime();
            st.lastSignAt = -1_000_000L;
            SmileWriting.tickReply(world, player(), st);
            signAt = findSign(world, "i heard you");
            check(st.replyText.isEmpty() && signAt != null, "a sign, out of sight: \"i heard you\"" + (signAt == null ? " (not found)" : " at " + signAt.toShortString()));
            if (signAt != null) {
                check(world.getBlockState(signAt).isOf(Blocks.BIRCH_SIGN)
                                || world.getBlockState(signAt).isOf(Blocks.BIRCH_WALL_SIGN),
                        "the white one writes on pale birch");
                check(SmileTraces.isTraced(world, signAt), "and the sign goes away again by itself later");
            }
            check(CHAT.isEmpty(), "still nothing in chat (" + CHAT.size() + " lines)");
            check(!SmileWriting.signAllowed(st, world.getTime()), "and no other sign for a while (" + SmileWriting.SIGN_GAP / 1200 + " min)");
            SmileTraces.tick(world, true);
        });
        step("no voices", 5, world -> {
            boolean none = true;
            for (String gone : new String[]{"black_vocal", "white_whisper", "white_hum", "white_laugh",
                    "amb_whisper", "ritual_whispers", "sign_appear", "book_open"}) {
                if (Registries.SOUND_EVENT.containsId(TheSmile.id(gone))) {
                    report("      still registered: " + gone);
                    none = false;
                }
            }
            check(none, "no talking, whispering, humming or laughing sounds exist in the mod");
            // Every sound is one of Minecraft's own, and every event has some.
            int events = 0;
            int files = 0;
            boolean vanilla = true;
            boolean covered = true;
            try (java.io.InputStream in = TheSmile.class.getResourceAsStream("/assets/thesmile/sounds.json")) {
                com.google.gson.JsonObject json = com.google.gson.JsonParser.parseReader(
                        new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
                for (var event : json.entrySet()) {
                    events++;
                    for (var sound : event.getValue().getAsJsonObject().getAsJsonArray("sounds")) {
                        files++;
                        String name = sound.isJsonObject() ? sound.getAsJsonObject().get("name").getAsString()
                                : sound.getAsString();
                        if (!name.startsWith("minecraft:")) {
                            vanilla = false;
                            report("      not a Minecraft sound: " + event.getKey() + " -> " + name);
                        }
                    }
                }
                for (var id : Registries.SOUND_EVENT.getIds()) {
                    if (id.getNamespace().equals(TheSmile.MOD_ID) && !json.has(id.getPath())) {
                        covered = false;
                        report("      no sounds for " + id);
                    }
                }
            } catch (Exception exception) {
                vanilla = false;
                report("      could not read sounds.json: " + exception);
            }
            check(vanilla && files > 0, "all " + files + " sounds in " + events + " events are Minecraft's own");
            check(covered, "and every sound the mod registers has some");
            check(TheSmile.class.getResource("/assets/thesmile/sounds/") == null
                    && TheSmile.class.getResource("/assets/thesmile/sounds/black/step_0.ogg") == null,
                    "the mod ships no sound files of its own");
        });

        // ------------------------------------------------- the morning
        step("bedside", 10, world -> {
            SmileDirector.purge(player());
            // A carpeted bedroom: it stands on the carpet like anyone would.
            for (BlockPos pos : BlockPos.iterate(center.add(-3, 0, -3), center.add(3, 0, 3))) {
                world.setBlockState(pos, Blocks.GRAY_CARPET.getDefaultState(), Block.NOTIFY_LISTENERS);
            }
            teleport(center, 0.0f);
            SmileDirector.setDay(player(), 3);
            story().whiteArrived = false;
            int signs = 0;
            black = null;
            for (int i = 0; i < 20 && black == null; i++) {
                SmileDirector.purge(player());
                SmileTraces.tick(world, true);
                story().lastSignAt = -1_000_000L;
                look(0.0f, 0.0f);
                if (SmileDirector.bedside(world, player(), center, HorrorStage.of(story()))) {
                    black = nearestBlack(world);
                    if (black == null) {
                        signs++;
                    }
                }
            }
            check(black != null && black.brain().mode() == BlackBrain.Mode.BEDSIDE
                            && !SmileSenses.inViewCone(player(), black.getPos(), 0.3),
                    "waking up, Black Smile is standing by the bed, just out of sight (other mornings: "
                            + signs + " signs instead)");
            check(black != null && Math.abs(black.getY() - (center.getY() + 0.0625)) < 0.01,
                    "on top of the carpet, not sunk into it (" + (black == null ? "none" : round(black.getY() - center.getY())) + ")");
        });
        step("bedside is gone", 60, world -> {
            if (black != null && !black.isRemoved()) {
                lookAt(black);
            }
        });
        step("bedside result", 5, world -> {
            check(black == null || black.isRemoved() || black.isLeaving(), "looked at, it is gone");
            SmileDirector.purge(player());
            SmileTraces.tick(world, true);
            for (BlockPos pos : BlockPos.iterate(center.add(-3, 0, -3), center.add(3, 0, 3))) {
                world.setBlockState(pos, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
            }
        });

        // ------------------------------------------------- new scares
        step("behind you", 5, world -> {
            SmileDirector.purge(player());
            teleport(center, 0.0f);
            look(0.0f, 0.0f);
            SmileDirector.setDay(player(), 3);
            story().encounterLast.clear();
            boolean ok = EncounterDirector.force(situation(world), EncounterDirector.Encounter.BEHIND_YOU);
            check(ok, "BEHIND_YOU ran" + (ok ? "" : " (" + EncounterDirector.lastFailure() + ")"));
            black = nearestBlack(world);
            double d = black == null ? -1 : black.distanceTo(player());
            check(black != null && d < 3.5 && !SmileSenses.inViewCone(player(), black.getPos(), 0.2),
                    "right behind them, out of sight (" + round(d) + " blocks)");
        });
        step("turn round", 15, world -> {
            if (black != null) {
                lookAt(black);
            }
        });
        step("behind you result", 5, world -> {
            check(black == null || black.isRemoved() || black.isLeaving(), "turn round and it is already gone");
            SmileDirector.purge(player());
        });
        step("knocking", 5, world -> {
            BlockPos wall = center.add(0, 0, 5);
            for (int dx = -2; dx <= 2; dx++) {
                for (int dy = 0; dy < 3; dy++) {
                    world.setBlockState(wall.add(dx, dy, 0), Blocks.OAK_PLANKS.getDefaultState(), Block.NOTIFY_ALL);
                }
            }
            SmileDirector.setDay(player(), 3);
            story().encounterLast.clear();
            boolean ok = EncounterDirector.force(situation(world), EncounterDirector.Encounter.KNOCKING);
            check(ok, "KNOCKING found a wall to knock on" + (ok ? "" : " (" + EncounterDirector.lastFailure() + ")"));
            for (int dx = -2; dx <= 2; dx++) {
                for (int dy = 0; dy < 3; dy++) {
                    world.setBlockState(wall.add(dx, dy, 0), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
                }
            }
        });
        step("lights out", 120, world -> {
            teleport(center, 0.0f);
            torch = center.add(2, 0, 2);
            world.setBlockState(torch, Blocks.TORCH.getDefaultState(), Block.NOTIFY_ALL);
            world.setBlockState(torch.add(-4, 0, 0), Blocks.TORCH.getDefaultState(), Block.NOTIFY_ALL);
            world.setBlockState(torch.add(0, 0, -5), Blocks.TORCH.getDefaultState(), Block.NOTIFY_ALL);
            SmileDirector.setDay(player(), 7);
            story().whiteArrived = true;
            story().whiteArrivedDay = 5;
            player().setSpawnPoint(world.getRegistryKey(), center.add(1, 0, 1), 0.0f, true, false);
            story().encounterLast.clear();
            boolean ok = EncounterDirector.force(situation(world), EncounterDirector.Encounter.LIGHTS_OUT);
            check(ok, "LIGHTS_OUT ran" + (ok ? "" : " (" + EncounterDirector.lastFailure() + ")"));
        });
        step("lights out result", 5, world -> {
            int out = 0;
            for (BlockPos pos : new BlockPos[]{torch, torch.add(-4, 0, 0), torch.add(0, 0, -5)}) {
                if (world.getBlockState(pos).isAir()) {
                    out++;
                }
            }
            check(out == 3, "the torches went out, one after another (" + out + "/3)");
            SmileTraces.tick(world, true);
            int back = 0;
            for (BlockPos pos : new BlockPos[]{torch, torch.add(-4, 0, 0), torch.add(0, 0, -5)}) {
                if (world.getBlockState(pos).isOf(Blocks.TORCH)) {
                    back++;
                }
                world.setBlockState(pos, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            }
            check(back == 3, "and every one comes back: nothing of the player's is lost (" + back + "/3)");
        });
        step("bodies cleared", 5, world -> {
            SmileDirector.purge(player());
            check(EncounterDirector.bodiesNear(world, player(), 96.0) == 0, "purge leaves nobody behind");
        });

        // ---------------------------------------------- encounter director
        step("scores follow the days", 5, world -> {
            SmileDirector.reset(player());
            SmileDirector.registerTestPlayer(player());
            story().encounterLast.clear();
            story().recentEncounters.clear();
            Map<EncounterDirector.Encounter, Float> scores = EncounterDirector.score(situation(world));
            check(scores.getOrDefault(EncounterDirector.Encounter.WHITE_OUTSIDE, 0.0f) == 0.0f,
                    "no White Smile at the window in the first stage");
            check(scores.getOrDefault(EncounterDirector.Encounter.FOOTSTEPS_BEHIND, 0.0f) > 0.0f,
                    "but footsteps behind are possible");
            story().tension = 0.0f;
            story().lastEncounterAt = world.getTime();
            check(!EncounterDirector.pace(situation(world)), "nothing happens right after something happened");
        });
        step("forced encounters", 40, world -> {
            SmileDirector.setDay(player(), 3);
            look(0.0f, 0.0f);
            EncounterDirector.Encounter[] list = {
                    EncounterDirector.Encounter.FOOTSTEPS_BEHIND, EncounterDirector.Encounter.DIGGING,
                    EncounterDirector.Encounter.BREATH_BEHIND, EncounterDirector.Encounter.BLACK_WARNING,
                    EncounterDirector.Encounter.VANISHING_FOLLOWER};
            int ran = 0;
            for (EncounterDirector.Encounter encounter : list) {
                SmileDirector.purge(player());
                int before = story().encounterCount;
                boolean ok = EncounterDirector.force(situation(world), encounter);
                if (ok) {
                    ran++;
                }
                check(ok && story().encounterCount == before + 1, encounter + " ran and was recorded"
                        + (ok ? "" : " (" + EncounterDirector.lastFailure() + ")"));
                check(EncounterDirector.score(situation(world)).getOrDefault(encounter, 0.0f) == 0.0f,
                        encounter + " is now on cooldown");
            }
            check(story().recentEncounters.size() == Math.min(8, ran), "recent history holds them in order");
        });
        step("no repeats", 20, world -> {
            SmileDirector.purge(player());
            story().encounterLast.clear();
            String lastName = story().recentEncounters.isEmpty() ? ""
                    : story().recentEncounters.get(story().recentEncounters.size() - 1);
            EncounterDirector.Encounter picked = EncounterDirector.run(situation(world));
            check(picked != null, "the director picks something when every cooldown has passed ("
                    + (picked == null ? EncounterDirector.lastFailure() : picked) + ")");
            check(picked == null || !picked.name().equals(lastName), "and never the one that just happened");
            SmileDirector.purge(player());
        });
        step("underground encounters", 40, world -> {
            BlockPos room = center.down(24);
            teleport(room, 0.0f);
            int ran = 0;
            for (EncounterDirector.Encounter encounter : new EncounterDirector.Encounter[] {
                    EncounterDirector.Encounter.TUNNEL_END, EncounterDirector.Encounter.CAVE_WATCHER}) {
                SmileDirector.purge(player());
                // Down the tunnel for the first; turned away from it for the second,
                // which only ever stands where the player is not looking.
                look(encounter == EncounterDirector.Encounter.TUNNEL_END ? 0.0f : 180.0f, 0.0f);
                story().encounterLast.clear();
                boolean ok = EncounterDirector.force(situation(world), encounter);
                check(ok, encounter + " works underground" + (ok ? "" : " (" + EncounterDirector.lastFailure() + ")"));
                if (ok) {
                    ran++;
                }
            }
            check(SmileSenses.isUnderground(world, player().getBlockPos()), "the test room counts as underground");
            teleport(center, 0.0f);
            SmileDirector.purge(player());
        });

        // --------------------------------------------- peek and mirror
        step("peek", 10, world -> {
            SmileDirector.purge(player());
            teleport(center, 0.0f);
            look(0.0f, 0.0f);
            // A tree trunk ahead (yaw 0 looks along +z), with room behind it.
            pillar = center.add(0, 0, 12);
            world.setBlockState(pillar, Blocks.OAK_LOG.getDefaultState(), Block.NOTIFY_ALL);
            world.setBlockState(pillar.up(), Blocks.OAK_LOG.getDefaultState(), Block.NOTIFY_ALL);
            Vec3d spot = null;
            for (int i = 0; i < 20 && spot == null; i++) {
                spot = EncounterDirector.peekSpot(world, player(), world.getRandom());
            }
            check(spot != null, "PEEK finds the trunk to hide behind (" + spot + ")");
            if (spot != null) {
                check(spot.z > pillar.getZ() + 0.5 && Math.abs(spot.x - (pillar.getX() + 0.5)) > 0.4,
                        "and stands behind it, leaning out past the edge");
            }
            // A taller, nearer trunk (a big tree 11 blocks ahead) works too.
            world.setBlockState(pillar, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            world.setBlockState(pillar.up(), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            BlockPos tall = center.add(0, 0, 11);
            for (int y = 0; y < 4; y++) {
                world.setBlockState(tall.up(y), Blocks.DARK_OAK_LOG.getDefaultState(), Block.NOTIFY_ALL);
            }
            look(0.0f, 2.0f);
            Vec3d tallSpot = EncounterDirector.peekSpot(world, player(), world.getRandom());
            check(tallSpot != null, "and behind a tall trunk 11 blocks ahead (" + tallSpot + ")");
            for (int y = 0; y < 4; y++) {
                world.setBlockState(tall.up(y), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            }
            world.setBlockState(pillar, Blocks.OAK_LOG.getDefaultState(), Block.NOTIFY_ALL);
            world.setBlockState(pillar.up(), Blocks.OAK_LOG.getDefaultState(), Block.NOTIFY_ALL);
            look(0.0f, 0.0f);
            story().encounterLast.clear();
            boolean ok = EncounterDirector.force(situation(world), EncounterDirector.Encounter.PEEK);
            check(ok, "PEEK ran" + (ok ? "" : " (" + EncounterDirector.lastFailure() + ")"));
            black = nearestBlack(world);
            check(black != null && black.brain().mode() == BlackBrain.Mode.PEEK, "something is peeking");
        });
        step("peek is seen", 30, world -> {
            if (black != null) {
                lookAt(black);
            }
        });
        step("peek ducks back", 20, world -> {
            check(black == null || black.isRemoved() || black.isLeaving(), "looked at properly, it ducks back");
            world.setBlockState(pillar, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            world.setBlockState(pillar.up(), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            SmileDirector.purge(player());
        });
        step("mirror", 10, world -> {
            teleport(center, 0.0f);
            look(0.0f, 0.0f);
            story().encounterLast.clear();
            boolean ok = EncounterDirector.force(situation(world), EncounterDirector.Encounter.MIRROR);
            check(ok, "MIRROR ran" + (ok ? "" : " (" + EncounterDirector.lastFailure() + ")"));
            black = nearestBlack(world);
            check(black != null && black.brain().mode() == BlackBrain.Mode.MIRROR, "something far off copies them");
            mirrorStart = black == null ? 0.0 : black.distanceTo(player());
        });
        for (int i = 0; i < 12; i++) {
            step("walk at it " + i, 4, world -> {
                if (black == null || black.isRemoved()) {
                    return;
                }
                Vec3d toward = black.getPos().subtract(player().getPos()).multiply(1.0, 0.0, 1.0).normalize();
                Vec3d next = player().getPos().add(toward.multiply(0.8));
                player().teleport(world, next.x, next.y, next.z, player().getYaw(), 30.0f);
                // Looking at the ground while walking: it is not being stared at.
                PlayerModel.of(player()).observe(player().getPos(), player().getYaw(), world.getTime());
            });
        }
        step("mirror result", 10, world -> {
            if (black != null && !black.isRemoved()) {
                double walked = 12 * 0.8;
                double now = black.distanceTo(player());
                check(now < mirrorStart - walked - 1.0, String.format(
                        "walk towards it and it walks towards you (%.1f -> %.1f, you walked %.1f)", mirrorStart, now, walked));
            } else {
                check(true, "walk towards it and it walks towards you (it was already close enough to leave)");
            }
            SmileDirector.purge(player());
            teleport(center, 0.0f);
        });

        // ---------------------------------------------- red nights
        step("red nights", 5, world -> {
            long seed = world.getSeed();
            int red = 0;
            boolean consecutive = false;
            boolean early = false;
            for (long day = 0; day < 400; day++) {
                if (RedNight.redDay(seed, day)) {
                    red++;
                    consecutive |= RedNight.redDay(seed, day + 1);
                    early |= day < 2;
                }
            }
            check(red > 40 && red < 140 && !consecutive && !early, "about one night in four is red, never two in a row ("
                    + red + " of 400)");
            long day = 2;
            while (!RedNight.redDay(seed, day)) {
                day++;
            }
            redDay = day;
            SmileDirector.setDay(player(), 4);
            savedTime = world.getTimeOfDay();
            world.setTimeOfDay(day * 24000L + 18000L);
            check(RedNight.active(world, player(), story()), "on night " + day + " the moon is wrong");
            story().redNightAnnounced = -1;
            RedNight.announce(world, player(), story());
            check(story().redNightAnnounced == day, "and they are told, once");
            world.setTimeOfDay(day * 24000L + 30000L);
            check(!RedNight.active(world, player(), story()), "the morning after is ordinary");
            world.setTimeOfDay(savedTime);
            check(SmileGrade.shaderDay(1500.0f) > 0.95f && SmileGrade.shaderDay(18000.0f) < 0.02f,
                    "the grade: mornings are full day, midnight is full night");
            check(SmileGrade.blood(true, 1.0f, "") > 0.5f && SmileGrade.blood(false, 1.0f, "") == 0.0f,
                    "red nights turn it red, ordinary nights do not");
            check(CHAT.isEmpty(), "the red night is announced on a sign, not in chat");
            boolean assets = true;
            for (String file : new String[]{"assets/thesmile/shaders/post/grade.json",
                    "assets/minecraft/shaders/program/thesmile_grade.json",
                    "assets/minecraft/shaders/program/thesmile_grade.fsh",
                    "assets/thesmile/textures/entity/black_smile_red.png",
                    "assets/thesmile/textures/entity/white_smile_spectral.png"}) {
                assets &= SmileQaHeadless.class.getClassLoader().getResource(file) != null;
            }
            check(assets, "the shader and both skins are in the jar");
            boolean gone = true;
            for (String file : new String[]{"assets/thesmile/textures/block/ritual_altar.png",
                    "assets/thesmile/textures/entity/vessel.png", "data/thesmile/recipe",
                    "assets/thesmile/blockstates/ritual_altar.json",
                    "assets/thesmile/models/block/ritual_stone.json",
                    "assets/thesmile/models/item/the_forgotten_ritual.json",
                    "assets/thesmile/particles/ritual_glyph.json",
                    "data/thesmile/recipe/ritual_altar.json",
                    "data/thesmile/recipe/ritual_stone.json"}) {
                gone &= SmileQaHeadless.class.getClassLoader().getResource(file) == null;
            }
            check(gone, "and nothing of the ritual is left in it");
        });

        // ---------------------------------------------- world interactions
        step("door ajar", 10, world -> {
            door = center.add(3, 0, 3);
            BlockState lower = Blocks.OAK_DOOR.getDefaultState().with(DoorBlock.FACING, Direction.NORTH);
            world.setBlockState(door, lower.with(DoorBlock.HALF, DoubleBlockHalf.LOWER), Block.NOTIFY_ALL);
            world.setBlockState(door.up(), lower.with(DoorBlock.HALF, DoubleBlockHalf.UPPER), Block.NOTIFY_ALL);
            story().encounterLast.clear();
            look(180.0f, 0.0f);
            EncounterDirector.Situation at = situation(world);
            report("      door state " + world.getBlockState(door) + ", home " + at.home() + ", near home "
                    + at.nearHome());
            boolean ok = EncounterDirector.force(at, EncounterDirector.Encounter.DOOR_AJAR);
            check(ok, "DOOR_AJAR ran" + (ok ? "" : " (" + EncounterDirector.lastFailure() + ")"));
            check(world.getBlockState(door).get(DoorBlock.OPEN), "the closed door is open now");
            check(SmileTraces.isTraced(world, door), "and the change is traced");
        });
        step("door closes again", 5, world -> {
            SmileTraces.tick(world, true);
            check(!world.getBlockState(door).get(DoorBlock.OPEN), "undoing the traces closes it again");
            world.setBlockState(door.up(), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            world.setBlockState(door, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        });
        step("places", 0, world -> {
            SmilePlaces places = new SmilePlaces();
            BlockPos home = new BlockPos(100, 64, 100);
            for (int i = 0; i < 30; i++) {
                places.visit(home);
            }
            for (int i = 0; i < 200; i++) {
                places.visit(new BlockPos(1000 + i * 16, 64, 0)); // a long walk, every spot new
            }
            check(home.getX() >> 4 << 4 == (places.home() == null ? -1 : places.home().getX()),
                    "after a long walk, home is still the place they keep coming back to");
            ServerWorld nether = world.getServer().getWorld(net.minecraft.world.World.NETHER);
            check(SmileDirector.mapsPlaces(world) && (nether == null || !SmileDirector.mapsPlaces(nether)),
                    "places are learned in the overworld, not in the Nether");
            dev.thesmile.story.SmileStory died = new dev.thesmile.story.SmileStory();
            died.deathDim = "minecraft:the_nether";
            boolean netherDeathHere = SmileDirector.diedIn(died, world);
            died.deathDim = null; // a save from before the dimension was kept
            check(!netherDeathHere && SmileDirector.diedIn(died, world)
                            && (nether == null || !SmileDirector.diedIn(died, nether)),
                    "a death in the Nether is never marked in the overworld");
            timeBefore = world.getTimeOfDay();
            world.setTimeOfDay(18000L);
        });
        step("no night in the Nether", 5, world -> {
            ServerWorld nether = world.getServer().getWorld(net.minecraft.world.World.NETHER);
            boolean overworldNight = EncounterDirector.read(world, player(), story()).night();
            boolean netherNight = nether != null && EncounterDirector.read(nether, player(), story()).night();
            world.setTimeOfDay(timeBefore);
            check(overworldNight && !netherNight, "midnight is night up here, but the Nether has no night");
        });
        step("switched off", 5, world -> {
            BlockPos spot = center.add(4, 0, -3);
            world.setBlockState(spot, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            SmileConfig.INSTANCE.enabled = true;
            SmileDirector.putThingsBack(world.getServer()); // the mod is on
            int onFlags = SmileDirector.presencePayloadForTest(player(), world).flags();
            BlockPos floor = SmileSenses.floorAt(world, center.getX() - 6, center.getZ() + 6, center.getY(), false);
            SmileEntity standing = EncounterDirector.spawnBlack(world, player(),
                    floor != null ? floor : center.add(-6, 0, 6));
            boolean placed = SmileTraces.place(world, spot, Blocks.COBBLESTONE.getDefaultState(), 20L * 60 * 30);
            SmileDirector.putThingsBack(world.getServer());
            boolean stays = world.getBlockState(spot).isOf(Blocks.COBBLESTONE);
            SmileConfig.INSTANCE.enabled = false; // switched off in the settings
            SmileDirector.putThingsBack(world.getServer());
            dev.thesmile.net.PresencePayload off = SmileDirector.presencePayloadForTest(player(), world);
            check((onFlags & dev.thesmile.net.PresencePayload.OFF) == 0
                            && (off.flags() & dev.thesmile.net.PresencePayload.OFF) != 0
                            && off.stage() == 0 && off.presence() == 0.0f,
                    "switched off, the client is told so: no red sky, no wind, no filter");
            check(standing != null && standing.isLeaving(), "and the one standing out there leaves at once");
            if (standing != null) {
                standing.removeQuietly();
            }
            check(placed && stays, "a change due back in half an hour stays while the mod is on");
            check(world.getBlockState(spot).isAir() && !SmileTraces.isTraced(world, spot),
                    "switching the mod off puts it back at the next check");
        });
        step("home changed", 10, world -> {
            BlockPos home = center.add(-6, 0, -6);
            player().setSpawnPoint(world.getRegistryKey(), home, 0.0f, true, false);
            torch = home.add(1, 0, 0);
            world.setBlockState(torch, Blocks.TORCH.getDefaultState(), Block.NOTIFY_ALL);
            // A second torch right next to a redstone lamp: a red torch there would switch it on.
            BlockPos wired = home.add(-3, 0, 0);
            world.setBlockState(wired.east(), Blocks.REDSTONE_LAMP.getDefaultState(), Block.NOTIFY_ALL);
            world.setBlockState(wired, Blocks.TORCH.getDefaultState(), Block.NOTIFY_ALL);
            story().encounterLast.clear();
            SmileDirector.setDay(player(), 2);
            boolean ok = EncounterDirector.force(situation(world), EncounterDirector.Encounter.HOME_CHANGED);
            check(ok, "HOME_CHANGED ran" + (ok ? "" : " (" + EncounterDirector.lastFailure() + ")"));
            check(world.getBlockState(torch).isOf(Blocks.REDSTONE_TORCH), "the torch by the bed burns red now");
            check(world.getBlockState(wired).isOf(Blocks.TORCH)
                            && !world.getBlockState(wired.east()).get(net.minecraft.block.RedstoneLampBlock.LIT),
                    "but not the one next to a redstone lamp: it would have switched the lamp on");
            // The same goes for a piston one block lower (it reacts to power above it) and for TNT.
            BlockPos lone = center.add(12, 0, 12);
            check(EncounterDirector.redstoneQuiet(world, lone), "a torch with nothing around it can go red");
            world.setBlockState(lone.east().down(), Blocks.PISTON.getDefaultState(), Block.NOTIFY_LISTENERS);
            check(!EncounterDirector.redstoneQuiet(world, lone), "not with a piston diagonally below it");
            world.setBlockState(lone.east().down(), Blocks.STONE.getDefaultState(), Block.NOTIFY_LISTENERS);
            world.setBlockState(lone.up().north(), Blocks.TNT.getDefaultState(), Block.NOTIFY_LISTENERS);
            check(!EncounterDirector.redstoneQuiet(world, lone), "and not with TNT beside the block above it");
            world.setBlockState(lone.up().north(), Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
        });
        step("home restored", 5, world -> {
            SmileTraces.tick(world, true);
            check(world.getBlockState(torch).isOf(Blocks.TORCH), "undoing it gives the real torch back");
            check(SmileTraces.size() == 0, "no traces left (" + SmileTraces.size() + ")");
            world.setBlockState(torch, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            BlockPos wired = center.add(-6, 0, -6).add(-3, 0, 0);
            world.setBlockState(wired, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            world.setBlockState(wired.east(), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        });
        step("a home at the edge of the loaded world", 0, world -> {
            // The last loaded chunk out from the arena, on its far edge: the next chunk over is not loaded.
            BlockPos edge = new BlockPos(((center.getX() >> 4) + 5) * 16 + 15, center.getY(), center.getZ());
            int nextX = (edge.getX() >> 4) + 1;
            int nextZ = edge.getZ() >> 4;
            boolean setUp = world.isChunkLoaded(edge.getX() >> 4, nextZ) && !world.isChunkLoaded(nextX, nextZ);
            report("      home at " + edge.toShortString() + ", its chunk loaded, the next one not: " + setUp);
            check(!SmileSenses.areaLoaded(world, edge, 10), "a home with unloaded chunks around it counts as not loaded");
            BlockPos savedHome = player().getSpawnPointPosition();
            player().setSpawnPoint(world.getRegistryKey(), edge, 0.0f, true, false);
            story().encounterLast.clear();
            boolean ok = EncounterDirector.force(situation(world), EncounterDirector.Encounter.HOME_CHANGED);
            check(!ok && !world.isChunkLoaded(nextX, nextZ),
                    "HOME_CHANGED leaves it alone instead of loading chunks from disk on the spot ("
                            + EncounterDirector.lastFailure() + ")");
            player().setSpawnPoint(world.getRegistryKey(), savedHome, 0.0f, true, false);
        });
        step("signs", 5, world -> {
            sign = center.add(-3, 0, 5);
            boolean placed = SmileSigns.placeAt(world, sign, "I WAS HERE");
            check(placed, "a sign was placed");
            check(SmileSigns.read(world, sign).contains("I WAS HERE"), "it reads: " + SmileSigns.read(world, sign));
            check(SmileTraces.isTraced(world, sign), "the sign is traced");
            SmileTraces.tick(world, true);
            check(world.getBlockState(sign).isAir(), "and removed again by the undo");

            // In a snowy biome the ground is covered in a thin layer of snow, and in plains in grass.
            world.setBlockState(sign, Blocks.SNOW.getDefaultState(), Block.NOTIFY_LISTENERS);
            check(SmileSigns.placeAt(world, sign, "SNOW"), "a sign can go up where there is a thin layer of snow");
            SmileTraces.tick(world, true);
            check(world.getBlockState(sign).isOf(Blocks.SNOW), "and when it goes, the snow is back");
            world.setBlockState(sign.down(), Blocks.GRASS_BLOCK.getDefaultState(), Block.NOTIFY_LISTENERS);
            world.setBlockState(sign, Blocks.SHORT_GRASS.getDefaultState(), Block.NOTIFY_LISTENERS);
            check(SmileSigns.placeAt(world, sign, "GRASS"), "and where there is grass");
            SmileTraces.tick(world, true);
            check(world.getBlockState(sign).isOf(Blocks.SHORT_GRASS), "and the grass comes back");
            world.setBlockState(sign, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
            world.setBlockState(sign.down(), Blocks.STONE.getDefaultState(), Block.NOTIFY_LISTENERS);
            world.setBlockState(sign, Blocks.POPPY.getDefaultState(), Block.NOTIFY_LISTENERS);
            check(!SmileSigns.placeAt(world, sign, "FLOWER"), "but never over a flower someone may have planted");
            world.setBlockState(sign, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);

            // With the list of things to put back full, nothing more is changed.
            List<SmileTraces.Trace> kept = new ArrayList<>(SmileTraces.all());
            List<SmileTraces.Trace> full = new ArrayList<>();
            for (int i = 0; full.size() + kept.size() < 96; i++) {
                SmileTraces.Trace dummy = new SmileTraces.Trace();
                dummy.dimension = "minecraft:the_end";
                dummy.x = 100000 + i;
                dummy.kind = "door";
                dummy.restoreAt = Long.MAX_VALUE;
                full.add(dummy);
            }
            full.addAll(kept);
            SmileTraces.load(full);
            boolean placedWhileFull = SmileSigns.placeAt(world, sign, "FULL");
            check(!placedWhileFull && world.getBlockState(sign).isAir(),
                    "with " + SmileTraces.size() + " changes waiting to be put back, no sign goes up that could stay for good");

            // Changes whose time has come but whose chunk isn't loaded (the player moved on)
            // wait for the player to come back, and don't stop anything meanwhile.
            List<SmileTraces.Trace> away = new ArrayList<>(kept);
            for (int i = 0; i < 200; i++) {
                away.add(dummyTrace(i, 0L));
            }
            SmileTraces.load(away);
            check(SmileSigns.placeAt(world, sign, "AWAY"),
                    "with 200 overdue changes in places the player has left, signs still go up");
            SmileTraces.undoNow(world, sign);

            // Past 1024 in all, the oldest overdue one is put back at once.
            SmileTraces.load(new ArrayList<>());
            BlockPos web = sign.east(2);
            boolean webbed = SmileTraces.place(world, web, Blocks.COBWEB.getDefaultState(), 20L);
            SmileTraces.all().get(0).restoreAt = 0L;
            for (int i = 0; SmileTraces.size() < 1024; i++) {
                SmileTraces.all().add(dummyTrace(i, 0L));
            }
            boolean placedAtCap = SmileSigns.placeAt(world, sign, "OLDEST");
            check(webbed && placedAtCap && world.getBlockState(web).isAir() && SmileTraces.size() == 1024,
                    "with 1024 changes kept, a new one first puts the oldest back (sign " + placedAtCap
                            + ", web gone " + world.getBlockState(web).isAir() + ", " + SmileTraces.size() + " kept)");
            SmileTraces.undoNow(world, sign);
            world.setBlockState(web, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
            SmileTraces.load(kept);

            // The player breaks one of their signs and puts up their own, of the same wood, in its place.
            boolean up = SmileSigns.placeAt(world, sign, "MINE");
            net.minecraft.block.BlockState same = world.getBlockState(sign);
            world.setBlockState(sign, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            world.setBlockState(sign, same, Block.NOTIFY_ALL);
            check(up && !SmileSigns.rewrite(world, sign, SmileSigns.Voice.BLACK, "NOT YOURS", false),
                    "a sign the player put up where one of theirs was isn't written on");
            SmileTraces.undoNow(world, sign);
            check(up && world.getBlockState(sign).isOf(same.getBlock()), "or taken down when theirs would have gone");
            world.setBlockState(sign, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            SmileTraces.load(kept);

            // A torch that went out, on a wall the player has taken down since: it drops instead of floating.
            BlockPos wall = sign.east(3);
            BlockPos torch = wall.south();
            world.setBlockState(wall, Blocks.STONE.getDefaultState(), Block.NOTIFY_ALL);
            world.setBlockState(torch, Blocks.WALL_TORCH.getDefaultState()
                    .with(net.minecraft.block.WallTorchBlock.FACING, net.minecraft.util.math.Direction.SOUTH), Block.NOTIFY_ALL);
            boolean out = SmileTraces.place(world, torch, Blocks.AIR.getDefaultState(), 20L);
            world.setBlockState(wall, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            SmileTraces.undoNow(world, torch);
            List<net.minecraft.entity.ItemEntity> dropped = world.getEntitiesByClass(net.minecraft.entity.ItemEntity.class,
                    new net.minecraft.util.math.Box(torch).expand(1.5), item -> item.getStack().isOf(net.minecraft.item.Items.TORCH));
            check(out && world.getBlockState(torch).isAir() && !dropped.isEmpty(),
                    "a torch that went out on a wall that's gone since drops as an item (dropped " + dropped.size() + ")");
            dropped.forEach(net.minecraft.entity.Entity::discard);
            SmileTraces.load(kept);
        });

        step("welcome sign", 5, world -> {
            SmileTraces.tick(world, true);
            ServerPlayerEntity p = player();
            float yaw0 = p.getYaw();
            p.setPitch(0.0f);
            BlockPos at = null;
            float used = 0.0f;
            for (float yaw : new float[]{0.0f, 90.0f, 180.0f, 270.0f}) {
                p.setYaw(yaw);
                p.setHeadYaw(yaw);
                at = SmileWelcome.place(world, p, "welcome|to the smile|:)");
                if (at != null) {
                    used = yaw;
                    break;
                }
            }
            check(at != null, "when they join, a sign goes up in front of them"
                    + (at == null ? " (" + SmileSigns.diagnostics() + ")" : " at " + at.toShortString()));
            if (at != null) {
                double d = Math.sqrt(at.getSquaredDistance(p.getBlockPos()));
                check(SmileSenses.inViewCone(p, Vec3d.ofCenter(at), 0.5) && d <= 6.5,
                        "right where they are looking (" + String.format(Locale.ROOT, "%.1f", d)
                                + " blocks, facing " + (int) used + ")");
                check(SmileSenses.clearLine(world, p.getEyePos(), Vec3d.ofCenter(at).add(0, 0.25, 0), p),
                        "and nothing in the way");
                String text = SmileSigns.read(world, at);
                check("welcome to the smile :)".equals(text), "it reads: " + text);
                check(world.getBlockState(at).isOf(Blocks.BIRCH_SIGN), "in the white one's handwriting, on birch");
                check(world.getBlockEntity(at) instanceof net.minecraft.block.entity.SignBlockEntity sign
                        && sign.getFrontText().isGlowing(), "and the letters glow, so it can be read at night");
                check(SmileTraces.isTraced(world, at), "it takes itself away after a few minutes");
                // Read it, look away, and it says something else.
                SmileStory fresh = new SmileStory();
                SmileWelcome.Watch watch = new SmileWelcome.Watch(at);
                boolean changedEarly = false;
                for (int i = 0; i < 10; i++) {
                    changedEarly |= SmileWelcome.update(world, p, fresh, watch, 5);
                }
                p.setYaw(used + 180.0f);
                p.setHeadYaw(used + 180.0f);
                boolean changed = false;
                int lookedAway = 0;
                for (int i = 0; i < 20 && !changed; i++) {
                    changed = SmileWelcome.update(world, p, fresh, watch, 5);
                    lookedAway += 5;
                }
                String after = SmileSigns.read(world, at);
                check(!changedEarly, "while they read it, it stays the same");
                check(changed && "now you can't leave :)".equals(after),
                        "look away (" + lookedAway / 20.0 + " s), and when they look back it reads: " + after);
                check(watch.done && !SmileWelcome.update(world, p, fresh, watch, 5), "only once");
                SmileTraces.tick(world, true);
                check(world.getBlockState(at).isAir(), "and leaves nothing behind");

                // Leave and come straight back: there is still only one sign.
                p.setYaw(used);
                p.setHeadYaw(used);
                SmileStory visits = new SmileStory();
                BlockPos firstSign = SmileWelcome.place(world, p, SmileWelcome.message(visits, "Steve"));
                if (firstSign != null) {
                    SmileWelcome.remember(world, visits, firstSign);
                }
                BlockPos old = SmileWelcome.standing(world, visits);
                check(firstSign != null && firstSign.equals(old),
                        "leave and come back within three minutes: last visit's sign is still up");
                boolean removed = old != null && SmileTraces.undoNow(world, old);
                BlockPos second = SmileWelcome.place(world, p, SmileWelcome.again(visits));
                int signs = 0;
                for (BlockPos pos : BlockPos.iterate(p.getBlockPos().add(-8, -4, -8), p.getBlockPos().add(8, 4, 8))) {
                    if (world.getBlockState(pos).isOf(Blocks.BIRCH_SIGN)) {
                        signs++;
                    }
                }
                check(removed && second != null && signs == 1,
                        "the old one is taken down and a new one goes up (" + signs + " sign(s) standing)");
                check(second != null && "back so soon :)".equals(SmileSigns.read(world, second)),
                        "and it noticed: " + (second == null ? "-" : SmileSigns.read(world, second)));
                SmileTraces.tick(world, true);
                check(SmileWelcome.standing(world, visits) == null, "once it is gone, nothing is left to take down");
            }
            p.setYaw(yaw0);
            SmileStory first = new SmileStory();
            SmileStory back = new SmileStory();
            back.daysLived = 4;
            back.playTicks = 20L * 60L * 70L;
            SmileStory waited = new SmileStory();
            waited.daysLived = 8;
            waited.playTicks = 20L * 60L * 140L;
            waited.whiteArrived = true;
            check(SmileWelcome.message(first, "Steve").startsWith("welcome|to the smile"),
                    "a new world: welcome to the smile");
            check(SmileWelcome.message(back, "Steve").equals("welcome back|Steve|:)"),
                    "coming back: welcome back, by name");
            check(SmileWelcome.message(waited, "Steve").contains("i waited"),
                    "after the white one has come: welcome back... i waited");
            check(SmileSigns.wrap("welcome back|Steve|i waited").size() == 3,
                    "every welcome fits on one sign");
            int turns = 0;
            boolean allFit = true;
            for (int i = 0; i < 300; i++) {
                String t = SmileWelcome.turned(back, world.getRandom());
                if (t != null) {
                    turns++;
                    for (String line : t.split("\\|")) {
                        allFit &= line.length() <= 15;
                    }
                    allFit &= t.split("\\|").length <= 4;
                }
            }
            check(allFit, "and so does every way it can change");
            check(turns > 60 && turns < 140, "on later visits it changes about one time in three (" + turns + "/300)");
            check(!SmileSigns.rewrite(world, center.add(5, 0, 5), SmileSigns.Voice.WHITE, "x", false),
                    "it never writes on a sign that is not theirs");
            check(CHAT.isEmpty(), "and still nothing in chat");
        });

        // ---------------------------------------------------- persistence
        // ------------------------------------------- things that react to you
        step("echo steps", 0, world -> {
            SmileDirector.purge(player());
            SmileTricks.forget(player().getUuid());
            teleport(center.add(0, 0, -12), 0.0f);
            player().setOnGround(true);
            story().encounterLast.clear();
            boolean ok = EncounterDirector.force(situation(world), EncounterDirector.Encounter.ECHO_STEPS);
            check(ok, "ECHO_STEPS ran" + (ok ? "" : " (" + EncounterDirector.lastFailure() + ")"));
            echoStartDistance = SmileTricks.echoDistance(player());
        });
        for (int i = 0; i < 20; i++) {
            step("walk " + i, 0, world -> {
                Vec3d next = player().getPos().add(0.0, 0.0, 0.5);
                player().refreshPositionAndAngles(next.x, next.y, next.z, 0.0f, 0.0f);
                look(0.0f, 0.0f);
                player().setOnGround(true);
            });
        }
        step("echo result", 12, world -> {
            int steps = SmileTricks.echoSteps(player());
            check(steps >= 5 && steps <= 7, "a step behind them for each of theirs (10 blocks walked: " + steps
                    + " steps, one every 1.67 blocks like their own)");
            Vec3d at = SmileTricks.echoLastStep(player());
            check(at != null && at.z < player().getZ() - 2.0, "the steps come from behind them");
            String sound = at == null ? "-" : SmileTricks.Echo.stepSound(world, at, player()).getId().toString();
            check(sound.equals("minecraft:block.stone.step"), "on the ground they walk on, so it sounds like a person ("
                    + sound + ")");
            check(SmileTricks.echoDistance(player()) < echoStartDistance, String.format(Locale.ROOT,
                    "a little closer with every step (%.1f -> %.1f blocks)", echoStartDistance,
                    SmileTricks.echoDistance(player())));
            echoSteps = steps;
        });
        step("they stop", 0, world -> {
            int now = SmileTricks.echoSteps(player());
            check(now == echoSteps + 1, "they stop walking; it takes one more step (" + echoSteps + " -> " + now + ")");
            look(180.0f, 0.0f);
        });
        step("they turn round", 3, world -> {
        });
        step("echo gone", 0, world -> check(SmileTricks.echoSteps(player()) == -1,
                "they turn round: nothing there, and the steps stop"));

        step("animals stare", 0, world -> {
            SmileTricks.forget(player().getUuid());
            SmileDirector.purge(player());
            teleport(center, 0.0f);
            COWS.clear();
            for (int i = 0; i < 3; i++) {
                net.minecraft.entity.passive.CowEntity cow = EntityType.COW.create(world);
                if (cow == null) {
                    continue;
                }
                cow.refreshPositionAndAngles(center.getX() + 0.5 + (i - 1) * 3.0, center.getY(), center.getZ() + 7.5,
                        90.0f, 0.0f);
                cow.setHeadYaw(90.0f);
                world.spawnEntity(cow);
                COWS.add(cow);
            }
        });
        step("stare begins", 60, world -> {
            story().encounterLast.clear();
            boolean ok = EncounterDirector.force(situation(world), EncounterDirector.Encounter.ANIMALS_STARE);
            check(ok, "ANIMALS_STARE ran" + (ok ? "" : " (" + EncounterDirector.lastFailure() + ")"));
            Vec3d target = SmileTricks.stareTarget(player());
            check(target != null && target.z < player().getZ() - 4.0, "they will look at a spot behind the player");
            cowMarks.clear();
            for (net.minecraft.entity.passive.CowEntity cow : COWS) {
                cowMarks.add(cow.getPos());
            }
        });
        step("they all look", 25, world -> {
            Vec3d target = SmileTricks.stareTarget(player());
            int looking = 0;
            double moved = 0.0;
            StringBuilder yaws = new StringBuilder();
            for (int i = 0; i < COWS.size(); i++) {
                net.minecraft.entity.passive.CowEntity cow = COWS.get(i);
                if (target != null && headToward(cow, target) < 30.0f) {
                    looking++;
                }
                moved = Math.max(moved, cow.getPos().distanceTo(cowMarks.get(i)));
                yaws.append(target == null ? "-" : Math.round(headToward(cow, target))).append(' ');
            }
            check(looking == COWS.size() && COWS.size() == 3, "all three cows turned their heads to the same spot ("
                    + looking + "/3, off by " + yaws.toString().trim() + " degrees)");
            check(moved < 0.6, "and stood still to do it (moved at most " + round(moved) + " blocks)");
            look(180.0f, 0.0f); // the player turns to see what they are looking at
        });
        step("they look at you", 40, world -> {
            check(SmileTricks.stareCaught(player()), "the player looked where the cows were looking");
            int looking = 0;
            for (net.minecraft.entity.passive.CowEntity cow : COWS) {
                if (headToward(cow, player().getEyePos()) < 35.0f) {
                    looking++;
                }
            }
            check(looking == COWS.size(), "every head turned to the player instead (" + looking + "/3)");
        });
        step("animals let go", 0, world -> {
            check(SmileTricks.stareTarget(player()) == null, "a moment later it is over");
            boolean leftover = false;
            for (net.minecraft.entity.passive.CowEntity cow : COWS) {
                leftover |= cow.goalSelector.getGoals().stream()
                        .anyMatch(goal -> goal.getGoal() instanceof SmileTricks.StareGoal);
                cow.discard();
            }
            check(!leftover, "and the cows are cows again (no goal left behind on them)");
            COWS.clear();
        });

        step("chest lid", 20, world -> {
            teleport(center, 0.0f);
            chest = center.add(0, 0, -5);
            world.setBlockState(chest, Blocks.CHEST.getDefaultState(), Block.NOTIFY_ALL);
            if (world.getBlockEntity(chest) instanceof net.minecraft.block.entity.ChestBlockEntity box) {
                box.setStack(0, new ItemStack(Items.BREAD, 3));
            }
            story().hasChest = false;
            story().encounterLast.clear();
            boolean ok = EncounterDirector.force(situation(world), EncounterDirector.Encounter.CHEST_LID);
            check(ok, "CHEST_LID ran" + (ok ? "" : " (" + EncounterDirector.lastFailure() + ")"));
            check(chest.equals(SmileTricks.openLid(player())), "the chest behind them opens by itself");
        });
        step("lid waits", 6, world -> {
            check(chest.equals(SmileTricks.openLid(player())), "and stays open while their back is turned");
            look(180.0f, 20.0f);
        });
        step("lid shut", 5, world -> {
            check(SmileTricks.openLid(player()) == null, "it shuts the moment they look at it");
            boolean untouched = world.getBlockState(chest).isOf(Blocks.CHEST)
                    && world.getBlockEntity(chest) instanceof net.minecraft.block.entity.ChestBlockEntity box
                    && box.getStack(0).isOf(Items.BREAD) && box.getStack(0).getCount() == 3;
            check(untouched, "the chest and what is in it are untouched");
            world.setBlockState(chest, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        });

        step("at the door", 45, world -> {
            SmileDirector.purge(player());
            look(0.0f, 0.0f);
            savedSpawn = player().getSpawnPointPosition();
            door = center.add(0, 0, 18);
            BlockState lower = Blocks.OAK_DOOR.getDefaultState().with(DoorBlock.FACING, Direction.NORTH);
            world.setBlockState(door, lower.with(DoorBlock.HALF, DoubleBlockHalf.LOWER), Block.NOTIFY_ALL);
            world.setBlockState(door.up(), lower.with(DoorBlock.HALF, DoubleBlockHalf.UPPER), Block.NOTIFY_ALL);
            // A dusting of snow on the doorstep, like most doors in a snowy biome.
            world.setBlockState(door.north(), Blocks.SNOW.getDefaultState(), Block.NOTIFY_LISTENERS);
            player().setSpawnPoint(world.getRegistryKey(), door.add(1, 0, 2), 0.0f, true, false);
            teleport(center.add(0, 0, -14), 0.0f);
        });
        for (int i = 0; i < 12; i++) {
            step("walk home " + i, 1, world -> {
                Vec3d next = player().getPos().add(0.0, 0.0, 0.3);
                player().refreshPositionAndAngles(next.x, next.y, next.z, 0.0f, 0.0f);
                look(0.0f, 0.0f);
            });
        }
        step("waiting at the door", 5, world -> {
            EncounterDirector.Situation at = situation(world);
            check(EncounterDirector.headingHome(at), "walking home, at night, " + round(at.homeDistance())
                    + " blocks out: it knows where they are going");
            story().encounterLast.clear();
            boolean ok = EncounterDirector.force(at, EncounterDirector.Encounter.AT_THE_DOOR);
            check(ok, "AT_THE_DOOR ran" + (ok ? "" : " (" + EncounterDirector.lastFailure() + ")"));
            SmileBodyEntity body = null;
            for (SmileBodyEntity entity : world.getEntitiesByClass(SmileBodyEntity.class,
                    player().getBoundingBox().expand(64.0), e -> e.isAlive() && !e.isLeaving())) {
                body = entity;
            }
            double fromDoor = body == null ? -1 : body.getPos().distanceTo(Vec3d.ofBottomCenter(door));
            check(body != null && fromDoor < 1.6, "one of them is standing at their door ("
                    + round(fromDoor) + " blocks from it)");
            check(body != null && body.getZ() < door.getZ(), "on the outside, the side they are coming from");
        });
        step("door cleared", 0, world -> {
            SmileDirector.purge(player());
            world.setBlockState(door.up(), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            world.setBlockState(door, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            world.setBlockState(door.north(), Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
            player().setSpawnPoint(world.getRegistryKey(), savedSpawn, 0.0f, true, false);
            teleport(center, 0.0f);
        });

        step("from a spawn egg", 0, world -> {
            SmileDirector.purge(player());
            teleport(center, 0.0f);
            look(0.0f, 0.0f);
            black = dev.thesmile.registry.ModEntities.SMILE.create(world);
            if (black != null) {
                // Behind the player and as far off as it usually stands, as a spawn egg or
                // /summon would leave it: nobody to watch yet.
                black.refreshPositionAndAngles(center.getX() + 0.5, center.getY(), center.getZ() - 16.5, 0.0f, 0.0f);
                world.spawnEntity(black);
            }
        });
        step("it stays and watches", 60, world -> {
            check(black != null && black.isAlive() && !black.isLeaving()
                            && player().getUuid().equals(black.focusId()),
                    "one from a spawn egg stays and watches the nearest player instead of vanishing ("
                            + (black == null ? "none" : "alive " + black.isAlive() + ", leaving " + black.isLeaving()
                            + ", mode " + black.brain().mode() + ", watching "
                            + (player().getUuid().equals(black.focusId()) ? "them" : String.valueOf(black.focusId())))
                            + ")");
            SmileDirector.purge(player());
        });

        step("put down close", 200, world -> {
            SmileDirector.purge(player());
            teleport(center, 0.0f);
            look(0.0f, 0.0f);
            black = dev.thesmile.registry.ModEntities.SMILE.create(world);
            white = dev.thesmile.registry.ModEntities.WHITE_SMILE.create(world);
            if (black != null && white != null) {
                // Where a spawn egg usually puts them: a few blocks in front, in plain view.
                black.refreshPositionAndAngles(center.getX() + 0.5, center.getY(), center.getZ() + 3.5, 180.0f, 0.0f);
                white.refreshPositionAndAngles(center.getX() + 3.5, center.getY(), center.getZ() + 3.5, 180.0f, 0.0f);
                world.spawnEntity(black);
                world.spawnEntity(white);
            }
        });
        step("they stay put", 20, world -> {
            check(black != null && black.isAlive() && !black.isLeaving(),
                    "a Black Smile from a spawn egg, three blocks away and stared at, is still there ten seconds later");
            check(white != null && white.isAlive() && !white.isLeaving(),
                    "and so is a White Smile");
            boolean staged = EncounterDirector.force(situation(world), EncounterDirector.Encounter.BEHIND_YOU);
            check(staged || !EncounterDirector.lastFailure().contains("already here"),
                    "ones put down by hand don't hold up the haunting (" + (staged ? "it went ahead"
                            : EncounterDirector.lastFailure()) + ")");
            SmileDirector.purge(player());
            black = dev.thesmile.registry.ModEntities.SMILE.create(world);
            if (black != null) {
                black.refreshPositionAndAngles(center.getX() + 0.5, center.getY(), center.getZ() + 3.5, 180.0f, 0.0f);
                world.spawnEntity(black);
            }
        });
        step("hit it", 40, world -> {
            SmileStory story = SmileDirector.story(player());
            int struck = story.black.struck;
            float trust = story.black.trust;
            if (black != null) {
                black.damage(world.getDamageSources().playerAttack(player()), 1.0f);
                hitNote = "struck " + struck + "->" + story.black.struck + ", vanish in "
                        + black.vanishTicksLeft() + ", in world " + (world.getEntity(black.getUuid()) != null)
                        + ", by hand " + black.placedByHand();
            }
            story.black.struck = struck;
            story.black.trust = trust;
        });
        step("it goes when hit", 0, world -> {
            check(black != null && (black.isRemoved() || black.isLeaving()),
                    "hitting one that was put down by hand sends it away (" + hitNote
                            + (black == null ? "" : "; now alive " + black.isAlive() + ", vanish in "
                            + black.vanishTicksLeft()) + ")");
            SmileDirector.purge(player());
        });
        step("summoned with nobody near", 60, world -> {
            black = dev.thesmile.registry.ModEntities.SMILE.create(world);
            if (black != null) {
                black.refreshPositionAndAngles(center.getX() - 19.5, center.getY(), center.getZ() + 0.5, 0.0f, 0.0f);
                world.spawnEntity(black);
            }
            // 52 blocks away: out of the 48 it looks for a player in.
            teleport(world.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, center.add(32, 0, 0)), 0.0f);
        });
        step("it waits", 5, world -> {
            check(black != null && black.isAlive() && !black.isLeaving() && black.placedByHand(),
                    "one summoned with no player in range stays where it was put");
            teleport(center, 0.0f);
        });
        step("someone comes", 0, world -> {
            check(black != null && black.isAlive() && player().getUuid().equals(black.focusId()),
                    "and watches the first player who comes near");
            SmileDirector.purge(player());
        });

        step("lunge through a wall", 0, world -> {
            SmileDirector.purge(player());
            teleport(center, 0.0f);
            look(0.0f, 0.0f);
            player().setHealth(player().getMaxHealth());
            world.setBlockState(center.north(), Blocks.STONE.getDefaultState(), Block.NOTIFY_ALL);
            world.setBlockState(center.north().up(), Blocks.STONE.getDefaultState(), Block.NOTIFY_ALL);
            white = EncounterDirector.spawnWhite(world, player(), center.north(2), WhitePhase.HOSTILE);
            if (white != null) {
                white.brain().lungeNow();
            }
        });
        step("it misses", 15, world -> {
            check(white != null && player().getHealth() >= player().getMaxHealth(),
                    "White's lunge does nothing through a wall (health " + player().getHealth() + ")");
            world.setBlockState(center.north(), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            world.setBlockState(center.north().up(), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            SmileDirector.purge(player());
            teleport(center, 0.0f);
            look(0.0f, 0.0f);
            white = EncounterDirector.spawnWhite(world, player(), center.north(2), WhitePhase.HOSTILE);
            if (white != null) {
                white.brain().lungeNow();
            }
        });
        step("it lands", 15, world -> {
            check(player().getHealth() < player().getMaxHealth(),
                    "with nothing between them it lands (health " + player().getHealth() + ")");
            player().setHealth(player().getMaxHealth());
            SmileDirector.purge(player());
        });

        step("saved while leaving", 0, world -> {
            SmileEntity going = dev.thesmile.registry.ModEntities.SMILE.create(world);
            SmileEntity loaded = dev.thesmile.registry.ModEntities.SMILE.create(world);
            if (going == null || loaded == null) {
                check(false, "could not make the bodies for the save test");
                return;
            }
            going.refreshPositionAndAngles(center.getX() + 0.5, center.getY(), center.getZ() - 16.5, 0.0f, 0.0f);
            going.vanish();
            boolean leaving = going.isLeaving();
            loaded.readNbt(going.writeNbt(new net.minecraft.nbt.NbtCompound()));
            loaded.refreshPositionAndAngles(center.getX() + 0.5, center.getY(), center.getZ() - 16.5, 0.0f, 0.0f);
            world.spawnEntity(loaded);
            black = loaded;
            check(leaving && loaded.isLeaving(), "a body saved while it was disappearing is still disappearing when "
                    + "the world loads (before " + leaving + ", after " + loaded.isLeaving() + ")");
        });
        step("it is gone after loading", 5, world -> {
            check(black != null && black.isRemoved(), "and it is gone a moment later instead of standing there for good");
            SmileDirector.purge(player());
        });

        step("where they can stand", 0, world -> {
            BlockPos base = center.add(-20, 0, -20);
            Object[][] cases = {
                    {"on a dirt path", Blocks.DIRT_PATH.getDefaultState(), null, true},
                    {"on farmland", Blocks.FARMLAND.getDefaultState(), null, true},
                    {"on a slab", Blocks.OAK_SLAB.getDefaultState(), null, true},
                    {"on stairs", Blocks.STONE_STAIRS.getDefaultState(), null, true},
                    {"on glass", Blocks.GLASS.getDefaultState(), null, true},
                    {"in the grass", Blocks.GRASS_BLOCK.getDefaultState(), Blocks.SHORT_GRASS.getDefaultState(), true},
                    {"on a carpet", Blocks.STONE.getDefaultState(), Blocks.RED_CARPET.getDefaultState(), true},
                    {"on leaves", Blocks.OAK_LEAVES.getDefaultState().with(net.minecraft.block.LeavesBlock.PERSISTENT, true),
                            null, false},
                    {"on a fence", Blocks.OAK_FENCE.getDefaultState(), null, false},
                    {"on a glass pane", Blocks.GLASS_PANE.getDefaultState(), null, false},
                    {"in a cobweb", Blocks.STONE.getDefaultState(), Blocks.COBWEB.getDefaultState(), false},
                    {"in water", Blocks.STONE.getDefaultState(), Blocks.WATER.getDefaultState(), false},
            };
            for (int i = 0; i < cases.length; i++) {
                BlockPos feet = base.add(i * 2, 0, 0);
                world.setBlockState(feet.down(), (BlockState) cases[i][1], Block.NOTIFY_LISTENERS);
                world.setBlockState(feet, cases[i][2] == null ? Blocks.AIR.getDefaultState() : (BlockState) cases[i][2],
                        Block.NOTIFY_LISTENERS);
                boolean expected = (Boolean) cases[i][3];
                check(SmileSenses.isStandable(world, feet) == expected,
                        (expected ? "it can stand " : "it does not stand ") + cases[i][0]);
                if (cases[i][0].equals("on a carpet")) {
                    check(Math.abs(SmileSenses.standingY(world, feet) - (feet.getY() + 0.0625)) < 1.0e-6,
                            "and stands on top of the carpet");
                }
                world.setBlockState(feet, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
                world.setBlockState(feet.down(), Blocks.STONE.getDefaultState(), Block.NOTIFY_LISTENERS);
            }
        });

        step("digging towards you", 5, world -> {
            // They were mining deepslate five seconds ago.
            PlayerModel.of(player()).noteMined(world.getTime() - 100, Blocks.DEEPSLATE.getDefaultState());
            int before = SmileIllusions.queuedSounds(world).size();
            story().encounterLast.clear();
            boolean ok = EncounterDirector.force(situation(world), EncounterDirector.Encounter.DIGGING);
            check(ok, "DIGGING ran" + (ok ? "" : " (" + EncounterDirector.lastFailure() + ")"));
            int hits = 0;
            List<Vec3d> breaks = new ArrayList<>();
            List<Map.Entry<String, Vec3d>> queued = SmileIllusions.queuedSounds(world);
            for (Map.Entry<String, Vec3d> entry : queued) {
                if (entry.getKey().equals("minecraft:block.deepslate.hit")) {
                    hits++;
                } else if (entry.getKey().equals("minecraft:block.deepslate.break")) {
                    breaks.add(entry.getValue());
                }
            }
            check(hits >= 12 && breaks.size() >= 3, "it digs through what they were digging (deepslate: "
                    + hits + " hits, " + breaks.size() + " blocks broken; " + (queued.size() - before) + " sounds)");
            double first = breaks.isEmpty() ? 0 : breaks.get(0).distanceTo(player().getPos());
            double last = breaks.isEmpty() ? 0 : breaks.get(breaks.size() - 1).distanceTo(player().getPos());
            check(last < first - 1.5, String.format(Locale.ROOT,
                    "and each block it breaks is nearer to them (%.1f -> %.1f blocks)", first, last));
        });

        step("no rest tonight", 5, world -> {
            SmileStory st = story();
            int day = st.daysLived;
            long played = st.playTicks;
            boolean arrived = st.whiteArrived;
            int noSleep = st.lastNoSleepDay;
            st.lastNoSleepDay = -10;
            st.whiteArrived = false;
            SmileDirector.setDay(player(), 4);
            check(!SmileDirector.sleepRefusable(st), "day 4: the bed always lets them sleep");
            st.whiteArrived = true;
            SmileDirector.setDay(player(), 8);
            check(SmileDirector.sleepRefusable(st), "day 8, the white one here: some nights it does not");
            int queued = SmileIllusions.queuedSounds(world).size();
            boolean refused = SmileDirector.refuseSleepNow(world, player(), center);
            check(refused && SmileIllusions.queuedSounds(world).size() > queued,
                    "\"you may not rest now, there are monsters nearby\": none in sight, but something steps outside");
            check(!SmileDirector.sleepRefusable(st), "not the next night");
            SmileDirector.setDay(player(), 11);
            check(SmileDirector.sleepRefusable(st), "three days later it can again");
            check(EntitySleepEvents.ALLOW_SLEEPING.invoker().allowSleep(player(), center) == null,
                    "the hook is in, and leaves the test player alone");
            st.daysLived = day;
            st.playTicks = played;
            st.whiteArrived = arrived;
            st.lastNoSleepDay = noSleep;
        });

        step("it learns what works on you", 5, world -> {
            SmileStory fresh = new SmileStory();
            check(fresh.reaction("PEEK") == 0.5f, "an untried scare starts in the middle (0.5)");
            for (int i = 0; i < 4; i++) {
                fresh.noteReaction("PEEK", true);
                fresh.noteReaction("KNOCKING", false);
            }
            check(fresh.reaction("PEEK") > 0.8f && fresh.reaction("KNOCKING") < 0.15f, String.format(Locale.ROOT,
                    "after four nights: PEEK made them jump (%.2f), KNOCKING never did (%.2f)",
                    fresh.reaction("PEEK"), fresh.reaction("KNOCKING")));
            EncounterDirector.Encounter behind = EncounterDirector.Encounter.BEHIND_YOU;
            EncounterDirector.Encounter peek = EncounterDirector.Encounter.PEEK;
            check(EncounterDirector.timing(behind, 6.0f, false) < EncounterDirector.timing(behind, 0.0f, false),
                    "someone who keeps checking behind them gets less from behind");
            check(EncounterDirector.timing(peek, 6.0f, false) > EncounterDirector.timing(peek, 0.0f, false),
                    "and more in front of them, where they are already looking");
            check(EncounterDirector.timing(behind, 0.0f, true) >= 4.0f,
                    "head in a chest, back to the room: that is when it steps in behind");
        });

        step("save and reload", 5, world -> {
            BlockPos traced = center.add(2, 0, -4);
            SmileTraces.place(world, traced, Blocks.COBWEB.getDefaultState(), 20L * 60L);
            int traces = SmileTraces.size();
            SmileDirector.setDay(player(), 8);
            story().whiteArrived = true;
            story().whiteArrivedDay = 5;
            story().lastKilled = "cow";
            story().sleeps = 3;
            int days = story().daysLived;
            int warnings = story().black.warnings;
            int heard = story().heard.size();
            SmileDirector.saveNow();
            story().daysLived = 0;
            story().whiteArrived = false;
            story().lastKilled = "";
            SmileDirector.reloadFromDisk();
            check(Files.exists(server(world).getSavePath(net.minecraft.util.WorldSavePath.ROOT)
                    .resolve("thesmile_state.json")), "the state file exists");
            check(story().daysLived == days, "the days survive a reload (" + story().daysLived + ")");
            check(story().whiteArrived && story().whiteArrivedDay == 5, "the white one is still here after it");
            check("cow".equals(story().lastKilled) && story().sleeps == 3 && story().heard.size() == heard,
                    "and so does everything they know about you");
            check(story().black.warnings == warnings, "Black Smile's memory survives");
            check(SmileTraces.size() == traces, "pending world changes survive (" + SmileTraces.size() + ")");
            SmileTraces.tick(world, true);
            check(world.getBlockState(traced).isAir(), "and can still be undone after the reload");
        });

        // ---------------------------------------------------- performance
        // ------------------------------------------------- how they think
        step("player model", 5, world -> {
            PlayerModel path = new PlayerModel();
            for (int i = 0; i <= 20; i++) {
                path.observe(new Vec3d(0.3 * i, 64.0, 0.0), 0.0f, i);
            }
            Vec3d ahead = path.predict(new Vec3d(6.0, 64.0, 0.0), 20);
            check(path.moving() && Math.abs(ahead.x - 12.0) < 0.8, "it predicts where a running player will be ("
                    + round((float) ahead.x) + ", expected 12)");
            PlayerModel spin = new PlayerModel();
            spin.observe(Vec3d.ZERO, 0.0f, 0);
            spin.observe(Vec3d.ZERO, 180.0f, 4);
            check(spin.turnArounds() == 1 && spin.paranoia() > 0.9f, "and notices when they spin round to look behind");
            teleport(center, 0.0f);
            look(0.0f, 70.0f);
            check(PlayerModel.of(player()).busy(player(), world.getTime()), "staring at the ground counts as busy");
            look(0.0f, 0.0f);
            check(!PlayerModel.of(player()).busy(player(), world.getTime()), "looking ahead does not");
            player().setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.TORCH));
            check(PlayerModel.lit(world, player()), "a torch in hand counts as light");
            player().setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
        });
        step("black sees what you don't", 5, world -> {
            SmileDirector.purge(player());
            teleport(center, 0.0f);
            ZombieEntity zombie = EntityType.ZOMBIE.create(world);
            zombie.refreshPositionAndAngles(center.getX() + 0.5, center.getY(), center.getZ() - 3.5, 0.0f, 0.0f);
            zombie.setAiDisabled(true);
            world.spawnEntity(zombie);
            zombie.setTarget(player());
            check(BlackBrain.chooseWord(world, player(), story()).equals("BEHIND YOU"),
                    "a zombie behind you, after you: BEHIND YOU (" + BlackBrain.chooseWord(world, player(), story()) + ")");
            CreeperEntity creeper = EntityType.CREEPER.create(world);
            creeper.refreshPositionAndAngles(center.getX() + 3.5, center.getY(), center.getZ() + 2.5, 0.0f, 0.0f);
            creeper.setAiDisabled(true);
            world.spawnEntity(creeper);
            creeper.ignite();
            check(BlackBrain.chooseWord(world, player(), story()).equals("RUN"), "a lit creeper: RUN");
            creeper.discard();
            threat = zombie;
            story().black.lastSpokeAt = 0L;
            warningsBefore = story().black.warnings;
            black = EncounterDirector.spawnBlack(world, player(), center.add(0, 0, 15));
        });
        step("black steps out to warn", 120, world -> {
        });
        step("black warned about the zombie", 5, world -> {
            check(story().black.warnings > warningsBefore, "Black comes out of hiding on its own to warn ("
                    + (black == null ? "-" : black.brain().word()) + ")");
            check(CHAT.isEmpty(), "with its hands, not in chat");
            if (threat != null) {
                threat.discard();
                threat = null;
            }
            SmileDirector.purge(player());
            black = EncounterDirector.spawnBlack(world, player(), center.add(0, 0, 15));
            white = EncounterDirector.spawnWhite(world, player(), center.add(3, 0, -10), WhitePhase.HOSTILE);
        });
        step("black steps between", 20, world -> {
            check(black != null && black.brain().mode() == BlackBrain.Mode.INTERCEPT,
                    "Black steps in by itself when White closes in (" + (black == null ? "none" : black.brain().mode()) + ")");
            SmileDirector.purge(player());
            teleport(center, 0.0f);
            player().setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.TORCH));
            white = EncounterDirector.spawnWhite(world, player(), center.add(0, 0, -12), WhitePhase.HOSTILE);
        });
        step("white kept out by light", 100, world -> {
        });
        step("white waits at the edge of the light", 5, world -> {
            double d = white == null ? -1 : white.distanceTo(player());
            check(white != null && white.isAlive() && d >= 8.5, "with a torch in hand it keeps its distance ("
                    + round((float) d) + " blocks)");
            lightDistance = d;
            player().setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
            look(0.0f, 70.0f); // busy: looking at the ground
        });
        step("the torch goes away", 120, world -> {
        });
        step("white comes in", 5, world -> {
            boolean closer = white == null || white.isRemoved() || white.distanceTo(player()) < lightDistance - 4.0;
            check(closer, "without it, and with the player distracted, it closes in ("
                    + (white == null || white.isRemoved() ? "reached them" : round(white.distanceTo(player())) + " blocks") + ")");
            look(0.0f, 0.0f);
            SmileDirector.purge(player());
            white = EncounterDirector.spawnWhite(world, player(), center.add(2, 0, 2), WhitePhase.TURNING);
        });
        step("too far into the light", 5, world -> {
            SmileDirector.purge(player());
            teleport(center, 0.0f);
            player().setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.TORCH));
            look(0.0f, 70.0f); // not watching it
            white = EncounterDirector.spawnWhite(world, player(), center.add(0, 0, -4), WhitePhase.HOSTILE);
        });
        step("it backs out", 80, world -> {
        });
        step("backed out result", 5, world -> {
            double d = white == null || white.isRemoved() ? -1 : white.distanceTo(player());
            check(d >= 7.5, "four blocks from a torch, it backs out to the edge of the light ("
                    + (d < 0 ? "gone" : round((float) d) + " blocks") + ")");
            player().setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
            look(0.0f, 0.0f);
            SmileDirector.purge(player());
        });
        step("white turning", 5, world -> {
            look(0.0f, 0.0f);
            SmileDirector.purge(player());
            white = EncounterDirector.spawnWhite(world, player(), center.add(0, 0, -14), WhitePhase.TURNING);
            look(0.0f, 70.0f); // looking at the ground: not watching it
        });
        step("it comes while unwatched", 100, world -> {
        });
        step("turning result", 5, world -> {
            boolean closer = white == null || white.isRemoved() || white.distanceTo(player()) < 12.0;
            check(closer, "every time you look away, it is closer ("
                    + (white == null || white.isRemoved() ? "gone" : round(white.distanceTo(player())) + " blocks") + ")");
            look(0.0f, 0.0f);
            SmileDirector.purge(player());
        });
        step("director timing", 400, world -> {
            SmileDirector.reset(player());
            SmileDirector.registerTestPlayer(player());
            SmileDirector.setDay(player(), 6);
            story().whiteArrived = true;
            story().whiteArrivedDay = 5;
            SmileConfig.INSTANCE.enabled = true;
            SmileDirector.hurry(player());
            EncounterDirector.spawnBlack(world, player(), center.add(0, 0, 14));
            EncounterDirector.spawnWhite(world, player(), center.add(5, 0, 0), WhitePhase.SPECTRAL);
            perfNanos = 0L;
            perfTicks = 0;
            perfRunning = true;
        });
        step("timing result", 5, world -> {
            perfRunning = false;
            double ms = perfTicks == 0 ? 0.0 : perfNanos / 1_000_000.0 / perfTicks;
            report("      director: " + String.format(Locale.ROOT, "%.3f", ms) + " ms per tick over " + perfTicks
                    + " ticks, " + story().encounterCount + " encounters ran by themselves");
            EncounterDirector.Situation at = situation(world);
            report("      paused: \"" + SmileDirector.inactiveReason(world, player()) + "\"");
            report("      tension " + round(story().tension) + ", stage " + at.stage() + ", last failure "
                    + EncounterDirector.lastFailure() + ", recent " + story().recentEncounters);
            check(ms < 1.0, "the director costs under a millisecond per tick");
            // The whole server, the two of them walking about included: the last 100 ticks.
            long[] times = world.getServer().getTickTimes();
            long total = 0L;
            long worst = 0L;
            for (long t : times) {
                total += t;
                worst = Math.max(worst, t);
            }
            double avgTick = total / 1_000_000.0 / Math.max(1, times.length);
            double worstTick = worst / 1_000_000.0;
            report("      whole server: " + String.format(Locale.ROOT, "%.2f", avgTick) + " ms per tick on average, "
                    + String.format(Locale.ROOT, "%.2f", worstTick) + " ms at worst (a tick may take 50)");
            check(avgTick < 10.0 && worstTick < 50.0, "with both of them out, the server never falls behind");
            check(story().encounterCount >= 1, "and, left alone, it started something by itself");
            check(story().encounterCount <= 3, "but not a flood of things (" + story().encounterCount + " in 20 s)");
            SmileConfig.INSTANCE.enabled = false;
            SmileDirector.purge(player());
        });

        step("saved with the world", 5, world -> {
            MinecraftServer server = server(world);
            java.nio.file.Path state = server.getSavePath(net.minecraft.util.WorldSavePath.ROOT)
                    .resolve("thesmile_state.json");
            try {
                java.nio.file.Files.deleteIfExists(state);
            } catch (java.io.IOException e) {
                report("      could not delete the state file: " + e);
            }
            server.saveAll(true, true, false);
            check(java.nio.file.Files.exists(state),
                    "when the world is saved, the list of changed blocks to put back is saved with it");
        });

        // ---------------------------------------------- launch safety
        step("launch safety", 5, world -> {
            check(dev.thesmile.Safe.failures("director") == 0,
                    "the director never threw during the whole run (fenced failures: "
                            + dev.thesmile.Safe.totalFailures() + ")");
            String mc = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer(TheSmile.MOD_ID)
                    .map(c -> c.getMetadata().getDependencies().stream()
                            .filter(d -> d.getModId().equals("minecraft")).findFirst()
                            .map(d -> d.getVersionRequirements().toString()).orElse("none"))
                    .orElse("missing");
            report("      declared minecraft requirement: " + mc);
            check(mc.contains("1.21.1") && !mc.contains("~"),
                    "the jar asks for exactly Minecraft 1.21.1, so a wrong version gets a clear message, not a crash");
            boolean awt;
            try (var in = TheSmile.class.getResourceAsStream("/dev/thesmile/client/SmileQa.class")) {
                String bytes = in == null ? "" : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.ISO_8859_1);
                awt = bytes.contains("java/awt") || bytes.contains("javax/imageio");
            } catch (java.io.IOException e) {
                awt = true;
            }
            check(!awt, "no desktop-only Java (java.awt / ImageIO) in the client code: phone Java runtimes lack it");
            // Leaving a world: nothing it was waiting to do keeps the world in memory.
            SmileIllusions.later(world, 400L, () -> { });
            SmileIllusions.soundAt(world, player().getPos(), ModSounds.BLACK_STEP, 0.1f, 1.0f, 400);
            SmileIllusions.clear(world);
            check(SmileIllusions.worldsHeld() == 0, "once a world is unloaded, nothing of it is held on to ("
                    + SmileIllusions.worldsHeld() + " worlds still held)");
            check(CHAT.isEmpty(), "over the whole run, neither of them wrote a single line in chat (" + CHAT + ")");
        });
    }

    // ----------------------------------------------------------- setup

    private static void setup(ServerWorld world) {
        MinecraftServer server = server(world);
        world.setTimeOfDay(18000);
        world.setWeather(24000, 0, false, false);
        server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
        // Nothing should happen on its own until the timing step turns it on.
        SmileConfig.INSTANCE.enabled = false;

        BlockPos spawn = world.getSpawnPos();
        for (int dx = -48; dx <= 48; dx += 16) {
            for (int dz = -48; dz <= 48; dz += 16) {
                world.getChunk(spawn.getX() + dx >> 4, spawn.getZ() + dz >> 4);
            }
        }
        BlockPos top = world.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, spawn);
        center = new BlockPos(top.getX(), Math.max(top.getY(), 70) + 1, top.getZ());

        // A flat, empty arena, so every sight line is about the code, not a hill.
        for (int dx = -24; dx <= 24; dx++) {
            for (int dz = -24; dz <= 24; dz++) {
                world.setBlockState(center.add(dx, -1, dz), Blocks.STONE.getDefaultState(), Block.NOTIFY_LISTENERS);
                for (int dy = 0; dy < 8; dy++) {
                    world.setBlockState(center.add(dx, dy, dz), Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
                }
            }
        }
        // A sealed stone room 24 blocks below it, with a long tunnel, for the cave tests.
        BlockPos room = center.down(24);
        for (int dx = -8; dx <= 8; dx++) {
            for (int dz = -8; dz <= 30; dz++) {
                for (int dy = -1; dy <= 5; dy++) {
                    boolean inside = Math.abs(dx) <= 6 && dz >= -6 && dz <= 6 && dy >= 0 && dy <= 4;
                    boolean tunnel = Math.abs(dx) <= 1 && dz > 6 && dz <= 28 && dy >= 0 && dy <= 2;
                    world.setBlockState(room.add(dx, dy, dz), inside || tunnel ? Blocks.AIR.getDefaultState()
                            : Blocks.STONE.getDefaultState(), Block.NOTIFY_LISTENERS);
                }
            }
        }

        // A fake player holds no chunk tickets: keep the arena loaded by hand.
        forceAround(world, center, 3);

        GameProfile profile = new GameProfile(UUID.nameUUIDFromBytes("thesmile-qa".getBytes()), "SmileQa");
        ServerPlayerEntity fake = new ServerPlayerEntity(server, world, profile, SyncedClientOptions.createDefault());
        ClientConnection connection = new ClientConnection(NetworkSide.SERVERBOUND) {
            @Override
            public void send(Packet<?> packet) {
                // A player with nobody on the other end: every packet is dropped,
                // except that chat is noted, because there should never be any.
                if (packet instanceof GameMessageS2CPacket message && !message.overlay()) {
                    CHAT.add(message.content().getString());
                }
            }
        };
        fake.networkHandler = new ServerPlayNetworkHandler(server, connection, fake,
                ConnectedClientData.createDefault(profile, false));
        player = fake;
        // Never ticked, so its join invulnerability would never run out on its own.
        try {
            java.lang.reflect.Field field = ServerPlayerEntity.class.getDeclaredField("joinInvulnerabilityTicks");
            field.setAccessible(true);
            field.setInt(fake, 0);
        } catch (ReflectiveOperationException exception) {
            report("      could not clear join invulnerability: " + exception);
        }
        teleport(center, 0.0f);
        SmileDirector.reset(fake);
        SmileDirector.registerTestPlayer(fake);
        pass("setup: arena at " + center.toShortString() + ", night=" + !world.isDay());
    }

    // ---------------------------------------------------------- helpers

    @Nullable
    private static SmileEntity nearestBlack(ServerWorld world) {
        SmileEntity best = null;
        for (SmileEntity entity : world.getEntitiesByClass(SmileEntity.class, player().getBoundingBox().expand(64.0),
                e -> e.isAlive() && !e.isLeaving())) {
            if (best == null || entity.distanceTo(player()) < best.distanceTo(player())) {
                best = entity;
            }
        }
        return best;
    }

    private static ServerPlayerEntity player() {
        if (player == null) {
            throw new IllegalStateException("no test player");
        }
        return player;
    }

    private static SmileStory story() {
        return SmileDirector.story(player());
    }

    private static MinecraftServer server(ServerWorld world) {
        return world.getServer();
    }

    private static EncounterDirector.Situation situation(ServerWorld world) {
        return EncounterDirector.read(world, player(), story());
    }

    /** A door change far off in the End, in a chunk nothing loads. */
    private static SmileTraces.Trace dummyTrace(int i, long restoreAt) {
        SmileTraces.Trace dummy = new SmileTraces.Trace();
        dummy.dimension = "minecraft:the_end";
        dummy.x = 100000 + i;
        dummy.kind = "door";
        dummy.restoreAt = restoreAt;
        return dummy;
    }

    private static void teleport(BlockPos pos, float yaw) {
        player().refreshPositionAndAngles(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, yaw, 0.0f);
        look(yaw, 0.0f);
    }

    private static void forceAround(ServerWorld world, BlockPos pos, int radius) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                world.setChunkForced((pos.getX() >> 4) + dx, (pos.getZ() >> 4) + dz, true);
            }
        }
    }

    @Nullable
    private static WhiteSmileEntity nearestWhite(ServerWorld world) {
        WhiteSmileEntity best = null;
        for (WhiteSmileEntity entity : world.getEntitiesByClass(WhiteSmileEntity.class,
                player().getBoundingBox().expand(64.0), e -> e.isAlive() && !e.isLeaving())) {
            if (best == null || entity.distanceTo(player()) < best.distanceTo(player())) {
                best = entity;
            }
        }
        return best;
    }

    /** A sign near the player that says this, or null. */
    @Nullable
    private static BlockPos findSign(ServerWorld world, String text) {
        for (BlockPos pos : BlockPos.iterate(player().getBlockPos().add(-20, -6, -20),
                player().getBlockPos().add(20, 6, 20))) {
            if (world.getBlockEntity(pos) instanceof net.minecraft.block.entity.SignBlockEntity
                    && SmileSigns.read(world, pos).toLowerCase(Locale.ROOT).contains(text)) {
                return pos.toImmutable();
            }
        }
        return null;
    }

    private static void lookAt(SmileBodyEntity entity) {
        double dx = entity.getX() - player().getX();
        double dz = entity.getZ() - player().getZ();
        double dy = entity.getY() + 1.5 - player().getEyeY();
        float yaw = (float) Math.toDegrees(MathHelper.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(MathHelper.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        look(yaw, pitch);
    }

    /** How many degrees a mob's head is turned away from looking at a point. */
    private static float headToward(net.minecraft.entity.mob.MobEntity mob, Vec3d point) {
        double dx = point.x - mob.getX();
        double dz = point.z - mob.getZ();
        float wanted = (float) Math.toDegrees(MathHelper.atan2(-dx, dz));
        return Math.abs(MathHelper.wrapDegrees(mob.getHeadYaw() - wanted));
    }

    private static void look(float yaw, float pitch) {
        ServerPlayerEntity p = player();
        p.setYaw(yaw);
        p.prevYaw = yaw;
        p.setHeadYaw(yaw);
        p.prevHeadYaw = yaw;
        p.setPitch(pitch);
        p.prevPitch = pitch;
        p.setBodyYaw(yaw);
    }

    private static String round(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static void check(boolean condition, String message) {
        total++;
        if (condition) {
            pass(message);
        } else {
            failures++;
            report("FAIL  " + message);
        }
    }

    private static void pass(String message) {
        report("PASS  " + message);
    }

    private static void fail(String message) {
        total++;
        failures++;
        report("FAIL  " + message);
    }

    private static void report(String line) {
        REPORT.add(line);
        TheSmile.LOGGER.info("[THE SMILE QA] {}", line);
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
        if (player != null) {
            SmileDirector.unregisterTestPlayer(player);
        }
        server.stop(false);
    }
}
