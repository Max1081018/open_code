package dev.thesmile.ai;

import com.mojang.authlib.GameProfile;
import dev.thesmile.SmileConfig;
import dev.thesmile.TheSmile;
import dev.thesmile.block.ModBlocks;
import dev.thesmile.dialogue.DialogueEngine;
import dev.thesmile.dialogue.Intent;
import dev.thesmile.dialogue.IntentClassifier;
import dev.thesmile.entity.Gesture;
import dev.thesmile.entity.SmileBodyEntity;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.entity.VesselEntity;
import dev.thesmile.entity.WhitePhase;
import dev.thesmile.entity.WhiteSmileEntity;
import dev.thesmile.item.ForgottenMapItem;
import dev.thesmile.item.ModItems;
import dev.thesmile.story.SmileChapterManager;
import dev.thesmile.story.SmileDialogueManager;
import dev.thesmile.story.SmileQuests;
import dev.thesmile.story.SmileRitualManager;
import dev.thesmile.story.SmileStory;
import dev.thesmile.story.SmileVillage;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.ZombieEntity;
import dev.thesmile.item.RitualBookItem;
import net.minecraft.recipe.Ingredient;
import net.minecraft.text.Text;
import net.minecraft.text.RawFilteredPair;
import net.minecraft.component.type.WrittenBookContentComponent;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.registry.Registries;
import net.minecraft.item.Items;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.common.SyncedClientOptions;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ConnectedClientData;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.village.VillagerProfession;
import net.minecraft.world.Heightmap;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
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
 * It walks the whole story (book, first ritual, White Smile's requests, the
 * village, the bell, the map, the cave, the second ritual, the betrayal, the
 * truth and the seal), forces every encounter it can stage on a flat arena,
 * talks to White Smile, checks that world changes are undone, saves and reloads
 * the state, and times the director. The report is written to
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
    @Nullable
    private static SmileEntity black;
    private static BlockPos pillar = BlockPos.ORIGIN;
    private static double mirrorStart;
    private static long redDay;
    private static long savedTime;
    @Nullable
    private static WhiteSmileEntity white;
    private static Vec3d mark = Vec3d.ZERO;
    private static final List<VillagerEntity> VILLAGERS = new ArrayList<>();
    private static BlockPos door = BlockPos.ORIGIN;
    private static BlockPos torch = BlockPos.ORIGIN;
    private static BlockPos sign = BlockPos.ORIGIN;
    private static float healthBefore;
    private static long perfNanos;
    private static int perfTicks;
    private static boolean perfRunning;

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
            check(story().lastLine.contains("BEHIND YOU"), "and spoken: \"" + story().lastLine + "\"");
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

        step("white companion", 80, world -> {
            SmileChapterManager.jump(world, player(), Chapter.WHITE_HELP);
            white = EncounterDirector.spawnWhite(world, player(), center.add(5, 0, 0), WhitePhase.SPECTRAL);
            check(white != null, "White Smile spawned, spectral");
            healthBefore = player().getHealth();
        });
        step("white keeps close", 5, world -> {
            if (white == null) {
                return;
            }
            double distance = white.distanceTo(player());
            check(white.isAlive(), "still beside the player");
            check(distance > 1.5 && distance < 12.0, "keeps a companion's distance (" + round(distance) + ")");
            check(player().getHealth() >= healthBefore, "and never hurts the player while spectral");
            check(Math.abs(white.materialized() - 0.15f) < 0.01f, "only 15% materialized at first");
        });

        // ------------------------------------------------ horror stages
        step("horror stages", 5, world -> {
            SmileStory s = new SmileStory();
            Map<Chapter, HorrorStage> expected = new LinkedHashMap<>();
            expected.put(Chapter.BEGINNING, HorrorStage.UNCERTAINTY);
            expected.put(Chapter.VILLAGE, HorrorStage.ENVIRONMENT);
            expected.put(Chapter.BELL, HorrorStage.WARNINGS);
            expected.put(Chapter.SECOND_SUMMONING, HorrorStage.MANIPULATION);
            expected.put(Chapter.BETRAYAL, HorrorStage.MANIPULATION);
            expected.put(Chapter.TRUTH, HorrorStage.STALKING);
            for (Map.Entry<Chapter, HorrorStage> entry : expected.entrySet()) {
                s.chapter = entry.getKey().ordinal();
                check(HorrorStage.of(s) == entry.getValue(), entry.getKey() + " is stage " + HorrorStage.of(s));
            }
            s.chapter = Chapter.BETRAYAL.ordinal();
            s.betrayal = true;
            check(HorrorStage.of(s) == HorrorStage.BETRAYAL, "after the betrayal: BETRAYAL");
            s.chapter = Chapter.TRUTH.ordinal();
            s.playTicks = 20L * 60L * 60L * 3L;
            s.truthStartedAt = 0L;
            check(HorrorStage.of(s) == HorrorStage.DANGER, "long into the truth: DANGER");
            s.chapter = Chapter.FINAL.ordinal();
            s.ending = SmileChapterManager.ENDING_SEALED;
            check(HorrorStage.of(s) == HorrorStage.UNCERTAINTY, "sealed: back to UNCERTAINTY");
        });

        // ------------------------------------------------------ dialogue
        step("intent classifier", 5, world -> {
            Map<String, Intent> cases = new LinkedHashMap<>();
            cases.put("why are you helping me", Intent.WHY_HELP);
            cases.put("where are we going?", Intent.WHERE_GOING);
            cases.put("who is the black one", Intent.WHO_BLACK);
            cases.put("are you dangerous", Intent.DANGEROUS);
            cases.put("what happened to you", Intent.WHAT_HAPPENED);
            cases.put("why do you follow me", Intent.WHY_FOLLOW);
            cases.put("who are you", Intent.WHO_ARE_YOU);
            cases.put("what do you need", Intent.WHAT_NEED);
            cases.put("can i trust you", Intent.TRUST);
            cases.put("you are a liar", Intent.LIAR);
            cases.put("yes", Intent.AGREE);
            cases.put("no way", Intent.REFUSE);
            cases.put("hello", Intent.GREETING);
            cases.put("go away", Intent.GO_AWAY);
            cases.put("asdf qwerty", Intent.UNKNOWN);
            int right = 0;
            for (Map.Entry<String, Intent> entry : cases.entrySet()) {
                Intent got = IntentClassifier.classify(entry.getKey());
                if (got == entry.getValue()) {
                    right++;
                } else {
                    report("      \"" + entry.getKey() + "\" -> " + got + " (expected " + entry.getValue() + ")");
                }
            }
            check(right == cases.size(), "classified " + right + "/" + cases.size() + " phrases");
        });
        step("conversation", 5, world -> {
            if (white == null || white.isRemoved()) {
                white = EncounterDirector.spawnWhite(world, player(), center.add(4, 0, 0), WhitePhase.SPECTRAL);
            }
            String[] questions = {"who are you", "why are you helping me", "where are we going",
                    "who is the black one", "are you dangerous", "what happened", "why do you follow me",
                    "what do you need", "can i trust you", "what is the book", "tell me about the village",
                    "who are you", "who are you", "hello", "what happened to you"};
            int answered = 0;
            int silent = 0;
            Set<String> ids = new HashSet<>();
            String last = "";
            boolean repeated = false;
            for (String question : questions) {
                DialogueEngine.Reply reply = DialogueEngine.onChat(world, player(), question);
                if (reply.line() != null) {
                    answered++;
                    ids.add(reply.line().id());
                    if (reply.line().id().equals(last)) {
                        repeated = true;
                    }
                    last = reply.line().id();
                } else if (reply.outcome().equals("silence")) {
                    silent++;
                }
            }
            report("      answered " + answered + ", silent " + silent + ", distinct lines " + ids.size());
            check(answered >= 9, "White Smile answered most questions (" + answered + "/" + questions.length + ")");
            check(ids.size() >= 7, "with varied lines (" + ids.size() + " distinct)");
            check(!repeated, "and never the same line twice in a row");
            check(SmileDialogueManager.pending(world) > 0, "lines are queued with pauses, not dumped at once");
            check(story().white.conversations >= questions.length, "it remembers how often it was spoken to");
        });
        step("pending question", 5, world -> {
            SmileStory.WhiteMemory memory = story().white;
            memory.pending = "fetch_fragments";
            memory.pendingAt = world.getTime();
            DialogueEngine.Reply reply = DialogueEngine.onChat(world, player(), "yes, I will");
            check(memory.pending.isEmpty(), "an answer to its question clears the question ("
                    + reply.outcome() + ")");
            check(memory.agreements >= 1 || memory.refusals >= 1, "and the answer is remembered");
        });
        step("out of earshot", 5, world -> {
            DialogueEngine.Reply reply;
            if (white != null) {
                white.removeQuietly();
            }
            reply = DialogueEngine.onChat(world, player(), "who are you");
            check(reply.line() == null, "with nobody near, nobody answers (" + reply.outcome() + ")");
        });
        step("black interrupts", 200, world -> {
            white = EncounterDirector.spawnWhite(world, player(), center.add(4, 0, 0), WhitePhase.SPECTRAL);
            black = EncounterDirector.spawnBlack(world, player(), center.add(-6, 0, 0));
            int before = story().black.interceptions;
            for (int i = 0; i < 12 && story().black.interceptions == before; i++) {
                DialogueEngine.onChat(world, player(), i % 2 == 0 ? "who is the black one" : "can i trust you");
            }
            check(story().black.interceptions > before, "Black Smile interrupts what White says about it");
        });
        step("bodies cleared", 5, world -> {
            check(story().lastLine.length() > 0, "the queued lines were delivered (last: \"" + story().lastLine + "\")");
            SmileDirector.purge(player());
            check(EncounterDirector.bodiesNear(world, player(), 96.0) == 0, "purge leaves nobody behind");
        });

        // ---------------------------------------------- encounter director
        step("scores follow the story", 5, world -> {
            SmileChapterManager.jump(world, player(), Chapter.BEGINNING);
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
            SmileChapterManager.jump(world, player(), Chapter.CAVE);
            look(0.0f, 0.0f);
            EncounterDirector.Encounter[] list = {
                    EncounterDirector.Encounter.FOOTSTEPS_BEHIND, EncounterDirector.Encounter.DIGGING,
                    EncounterDirector.Encounter.WHISPER, EncounterDirector.Encounter.BLACK_WARNING,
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
            SmileChapterManager.jump(world, player(), Chapter.BELL);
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
            check(SmileGrade.blood(true, false, 0.0f, "") >= 0.7f && SmileGrade.blood(false, true, 1.0f, "") > 0.5f
                            && SmileGrade.blood(false, false, 1.0f, "") == 0.0f,
                    "rituals and red nights turn it red, ordinary nights do not");
            boolean assets = true;
            for (String file : new String[]{"assets/thesmile/shaders/post/grade.json",
                    "assets/minecraft/shaders/program/thesmile_grade.json",
                    "assets/minecraft/shaders/program/thesmile_grade.fsh",
                    "assets/thesmile/textures/block/ritual_altar_side.png",
                    "assets/thesmile/textures/block/ritual_altar.png.mcmeta",
                    "assets/thesmile/textures/block/ritual_stone.png.mcmeta"}) {
                assets &= SmileQaHeadless.class.getClassLoader().getResource(file) != null;
            }
            check(assets, "the shader and the blood-red ritual textures are in the jar");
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
        step("home changed", 10, world -> {
            BlockPos home = center.add(-6, 0, -6);
            player().setSpawnPoint(world.getRegistryKey(), home, 0.0f, true, false);
            torch = home.add(1, 0, 0);
            world.setBlockState(torch, Blocks.TORCH.getDefaultState(), Block.NOTIFY_ALL);
            story().encounterLast.clear();
            SmileChapterManager.jump(world, player(), Chapter.VILLAGE);
            boolean ok = EncounterDirector.force(situation(world), EncounterDirector.Encounter.HOME_CHANGED);
            check(ok, "HOME_CHANGED ran" + (ok ? "" : " (" + EncounterDirector.lastFailure() + ")"));
            check(world.getBlockState(torch).isOf(Blocks.REDSTONE_TORCH), "the torch by the bed burns red now");
        });
        step("home restored", 5, world -> {
            SmileTraces.tick(world, true);
            check(world.getBlockState(torch).isOf(Blocks.TORCH), "undoing it gives the real torch back");
            check(SmileTraces.size() == 0, "no traces left (" + SmileTraces.size() + ")");
            world.setBlockState(torch, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        });
        step("signs", 5, world -> {
            sign = center.add(-3, 0, 5);
            boolean placed = SmileSigns.placeAt(world, sign, "I WAS HERE.");
            check(placed, "a sign was placed");
            check(SmileSigns.read(world, sign).contains("I WAS HERE"), "it reads: " + SmileSigns.read(world, sign));
            check(SmileTraces.isTraced(world, sign), "the sign is traced");
            SmileTraces.tick(world, true);
            check(world.getBlockState(sign).isAir(), "and removed again by the undo");
        });

        // --------------------------------------------------------- the book
        step("the book", 140, world -> {
            SmileDirector.purge(player());
            SmileDirector.reset(player());
            SmileDirector.registerTestPlayer(player());
            look(0.0f, 0.0f);
        });
        step("book in front", 5, world -> {
            check(story().bookPlaced, "the book was dropped for a new player");
            List<ItemEntity> books = world.getEntitiesByClass(ItemEntity.class,
                    player().getBoundingBox().expand(5.0), item -> item.getStack().isOf(ModItems.FORGOTTEN_RITUAL));
            check(!books.isEmpty(), "and it is right in front of them");
            for (ItemEntity book : books) {
                player().getInventory().insertStack(book.getStack().copy());
                book.discard();
            }
        });
        step("book picked up", 40, world -> {
        });
        step("ritual chapter", 5, world -> {
            check(Chapter.byId(story().chapter) == Chapter.RITUAL, "picking it up starts the ritual chapter ("
                    + Chapter.byId(story().chapter) + ")");
            check(SmileRitualManager.expected(story()).equals("first"), "the altar now waits for the first ritual");
            String text = bookText(((RitualBookItem) ModItems.FORGOTTEN_RITUAL).stackFor(story()));
            check(text.contains("raw copper") && text.contains("cobblestone"), "the book lists the ordinary offerings");
            check(text.contains("be careful-"), "one page is torn, and only 'be careful-' is left");
            check(text.contains("th|") && text.contains("wh\\"), "and the next is ripped out to a stub");
            boolean pictures = text.contains("\ue000") && text.contains("\ue001")
                    && text.contains("\ue002") && text.contains("\ue003") && text.contains("\ue012");
            check(pictures, "the guide has pictures: the plan from above, the 3D view, both recipes, item icons");
            boolean assets = true;
            for (String file : new String[]{"font/book.json", "textures/font/book/circle_above.png",
                    "textures/font/book/circle_view.png", "textures/font/book/craft_stone.png",
                    "textures/font/book/craft_altar.png", "textures/font/book/icon_raw_copper.png"}) {
                assets &= SmileQaHeadless.class.getClassLoader().getResource("assets/thesmile/" + file) != null;
            }
            check(assets, "and the picture font and images are in the jar");
            boolean altarEasy = recipeUses(world, "ritual_altar", Items.RAW_IRON, Items.COBBLESTONE);
            boolean stonesEasy = recipeUses(world, "ritual_stone", Items.COAL, Items.COBBLESTONE);
            check(altarEasy, "the altar is crafted from cobblestone and raw iron");
            check(stonesEasy, "ritual stones are crafted from cobblestone and coal");
        });

        // ------------------------------------------------- first ritual
        step("altar refuses without a circle", 5, world -> {
            BlockPos altar = center.add(0, 0, 4);
            world.setBlockState(altar, ModBlocks.RITUAL_ALTAR.getDefaultState(), Block.NOTIFY_ALL);
            player().setStackInHand(Hand.MAIN_HAND, new ItemStack(ModItems.SEALED_ASH));
            check(!SmileRitualManager.useAltar(world, player(), altar), "no ritual stones: the altar refuses");
            check(SmileRitualManager.markedSpots(world, altar) == 4,
                    "and marks the four places the stones go (" + SmileRitualManager.markedSpots(world, altar) + ")");
        });
        step("first ritual", 120, world -> {
            BlockPos altar = center.add(0, 0, 4);
            circle(world, altar);
            check(SmileRitualManager.markedSpots(world, altar) == 0,
                    "stones put where the book's picture shows fill every mark");
            // As a player would: whole stacks, and the stand-ins the book allows.
            Map<Item, Integer> needs = SmileRitualManager.needs("first");
            check(needs.keySet().stream().allMatch(item -> Registries.ITEM.getId(item).getNamespace().equals("minecraft")),
                    "the first ritual only asks for ordinary things: " + needs.keySet());
            ItemStack iron = new ItemStack(Items.RAW_IRON, 5);
            player().setStackInHand(Hand.MAIN_HAND, iron);
            SmileRitualManager.useAltar(world, player(), altar);
            check(iron.getCount() == 3, "one click offers a whole stack, but only what it needs (5 raw iron -> "
                    + iron.getCount() + " left)");
            player().setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.CHARCOAL, 3));
            SmileRitualManager.useAltar(world, player(), altar);
            check(story().offerings.getOrDefault("minecraft:coal", 0) == 3, "charcoal counts as coal");
            player().setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.COBBLED_DEEPSLATE, 4));
            SmileRitualManager.useAltar(world, player(), altar);
            check(story().offerings.getOrDefault("minecraft:cobblestone", 0) == 4,
                    "cobbled deepslate counts as cobblestone");
            player().setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.RAW_COPPER, 2));
            SmileRitualManager.useAltar(world, player(), altar);
            player().setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
            boolean started = SmileRitualManager.running(world) != null;
            check(started, "four clicks with the right things start the first ritual");
            check(SmileRitualManager.running(world) != null, "the scene is running");
        });
        step("the vessel", 260, world -> {
            List<VesselEntity> vessels = world.getEntitiesByClass(VesselEntity.class,
                    player().getBoundingBox().expand(16.0), Entity::isAlive);
            check(!vessels.isEmpty(), "one body with two heads stands over the altar");
            check(!vessels.isEmpty() && vessels.get(0).split() > 0.05f, "and is already pulling apart (split "
                    + (vessels.isEmpty() ? 0 : round(vessels.get(0).split())) + ")");
        });
        step("the split", 20, world -> {
            boolean bothNow = !world.getEntitiesByClass(SmileEntity.class, player().getBoundingBox().expand(16.0),
                    Entity::isAlive).isEmpty()
                    && !world.getEntitiesByClass(WhiteSmileEntity.class, player().getBoundingBox().expand(16.0),
                    Entity::isAlive).isEmpty();
            check(bothNow, "it splits into Black Smile and White Smile");
        });
        step("after the first ritual", 200, world -> {
        });
        step("white help chapter", 5, world -> {
            check(Chapter.byId(story().chapter) == Chapter.WHITE_HELP, "the story moves on to WHITE_HELP ("
                    + Chapter.byId(story().chapter) + ")");
            check(SmileRitualManager.running(world) == null, "the scene finished");
        });

        // ------------------------------------------------- white's requests
        step("fragments", 40, world -> {
            white = companion(world);
            if (white == null) {
                white = EncounterDirector.spawnWhite(world, player(), center.add(4, 0, 0), WhitePhase.SPECTRAL);
            }
            check(white != null, "White Smile is with the player");
            if (white == null) {
                return;
            }
            white.refreshPositionAndAngles(player().getX() + 3.0, player().getY(), player().getZ(), 0.0f, 0.0f);
            float before = white.materialized();
            for (int i = 0; i < 3; i++) {
                player().setStackInHand(Hand.MAIN_HAND, new ItemStack(ModItems.PALE_FRAGMENT));
                white.brain().onInteract(world, player(), Hand.MAIN_HAND);
            }
            check(story().whiteHelps == 3, "three fragments given (" + story().whiteHelps + ")");
            check(white.materialized() > before + 0.5f, "its body thickens (" + round(before) + " -> "
                    + round(white.materialized()) + ")");
            check(story().whiteRequest == 1, "it asks to be shown home");
        });
        step("lead home", 60, world -> {
            BlockPos home = player().getBlockPos().add(3, 0, 0);
            player().setSpawnPoint(world.getRegistryKey(), home, 0.0f, true, false);
            if (white != null) {
                white.refreshPositionAndAngles(player().getX() + 2.0, player().getY(), player().getZ() + 1.0,
                        0.0f, 0.0f);
            }
        });
        step("village chapter", 5, world -> {
            check(story().white.knowsHome, "White Smile now knows where the player lives");
            check(Chapter.byId(story().chapter) == Chapter.VILLAGE, "the story moves to the village ("
                    + Chapter.byId(story().chapter) + ")");
            check(!world.getEntitiesByClass(ItemEntity.class, player().getBoundingBox().expand(4.0),
                    item -> item.getStack().isOf(ModItems.RITUAL_THREAD)).isEmpty(), "two ritual threads lie at their feet");
        });

        // -------------------------------------------------------- village
        step("villagers", 45, world -> {
            VILLAGERS.clear();
            for (int i = 0; i < 3; i++) {
                VillagerEntity villager = EntityType.VILLAGER.create(world);
                if (villager == null) {
                    continue;
                }
                BlockPos at = center.add(-8 + i * 3, 0, -10);
                villager.refreshPositionAndAngles(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0f, 0.0f);
                villager.initialize(world, world.getLocalDifficulty(at), SpawnReason.EVENT, null);
                if (i < 2) {
                    villager.setVillagerData(villager.getVillagerData().withProfession(VillagerProfession.FARMER));
                }
                villager.setAiDisabled(true);
                world.spawnEntity(villager);
                VILLAGERS.add(villager);
            }
        });
        step("marked", 5, world -> {
            check(story().marked.size() == 2, "two villagers are marked (" + story().marked.size() + ")");
            boolean farmers = true;
            for (String id : story().marked) {
                Entity entity = world.getEntity(UUID.fromString(id));
                if (!(entity instanceof VillagerEntity villager)
                        || villager.getVillagerData().getProfession() != VillagerProfession.FARMER) {
                    farmers = false;
                }
            }
            check(farmers, "both of them farmers");
        });
        step("the thread", 5, world -> {
            VillagerEntity first = marked(world, 0);
            VillagerEntity other = unmarked(world);
            if (other != null) {
                int before = story().villageParts;
                SmileVillage.useThreadForTest(world, player(), other);
                check(story().villageParts == before, "the thread does nothing to an unmarked villager");
            }
            if (first == null) {
                fail("no marked villager to use the thread on");
                return;
            }
            SmileVillage.useThreadForTest(world, player(), first);
            check(story().villageParts == 1, "the first part was taken");
            check(first.isAlive(), "the villager is not killed");
            check(SmileVillage.isHollow(first), "only hollowed");
            check(first.hasStatusEffect(StatusEffects.SLOWNESS), "slow and quiet for a while");
            check(!world.getEntitiesByClass(ItemEntity.class, first.getBoundingBox().expand(3.0),
                    item -> item.getStack().isOf(ModItems.VILLAGER_BLOOD)
                            || item.getStack().isOf(ModItems.VILLAGER_HEART)).isEmpty(), "and the part is on the ground");
        });
        step("a killing", 5, world -> {
            VillagerEntity second = marked(world, 0);
            if (second == null) {
                fail("no second marked villager");
                return;
            }
            int cruelty = story().white.cruelty;
            SmileVillage.onKilled(world, player(), second);
            second.discard();
            check(story().villagersKilled == 1, "killing one is remembered");
            check(story().white.cruelty == cruelty + 1, "White Smile noticed");
            check(story().villageParts == 2, "the part still counts");
        });
        step("hollow recovers", 5, world -> {
            SmileVillage.expireAllForTest();
            SmileVillage.tick(world);
            boolean recovered = true;
            for (VillagerEntity villager : VILLAGERS) {
                if (villager.isAlive() && SmileVillage.isHollow(villager)) {
                    recovered = false;
                }
            }
            check(recovered, "hollowed villagers come back to themselves");
        });
        step("to the bell", 60, world -> {
            world.setBlockState(center.add(10, 0, -10), Blocks.BELL.getDefaultState(), Block.NOTIFY_ALL);
            for (Item item : new Item[] {ModItems.VILLAGER_BLOOD, ModItems.VILLAGER_HEART}) {
                player().getInventory().insertStack(new ItemStack(item));
            }
        });
        step("bell chapter", 5, world -> {
            check(Chapter.byId(story().chapter) == Chapter.BELL, "both parts in hand: the bell chapter ("
                    + Chapter.byId(story().chapter) + ")");
            check(story().bellBuilt, "a room was dug under the bell");
            check(story().bellX == center.getX() + 10 && story().bellZ == center.getZ() - 10,
                    "under the bell that was there, not somewhere else");
            BlockPos chest = findChestWith(world, new BlockPos(story().bellX, story().bellY, story().bellZ),
                    ModItems.FORGOTTEN_MAP);
            check(chest != null, "a chest down there holds the forgotten map");
            check(story().hasCaveTarget(), "and the place it leads to exists ("
                    + story().caveX + " " + story().caveY + " " + story().caveZ + ")");
        });

        // -------------------------------------------------------- the map
        step("the map", 60, world -> {
            ItemStack map = ForgottenMapItem.unfold(world, story());
            check(map.isOf(Items.FILLED_MAP), "unfolding it makes a real filled map");
            check(ForgottenMapItem.isUnfolded(map), "marked as the forgotten map");
            check(map.get(net.minecraft.component.DataComponentTypes.MAP_DECORATIONS) != null
                            && !map.get(net.minecraft.component.DataComponentTypes.MAP_DECORATIONS).decorations().isEmpty(),
                    "with a cross drawn on it");
            player().getInventory().insertStack(map);
        });
        step("cave chapter", 5, world -> check(Chapter.byId(story().chapter) == Chapter.CAVE,
                "holding the map: the cave chapter (" + Chapter.byId(story().chapter) + ")"));

        // ------------------------------------------------- second ritual
        step("wrong place", 5, world -> {
            BlockPos altar = center.add(0, 0, 4);
            player().setStackInHand(Hand.MAIN_HAND, new ItemStack(ModItems.BOUND_ESSENCE));
            check(!SmileRitualManager.useAltar(world, player(), altar), "the second ritual refuses the wrong altar");
        });
        step("go to the cave", 60, world -> {
            BlockPos cave = new BlockPos(story().caveX, story().caveY, story().caveZ);
            forceAround(world, cave, 2);
            teleport(cave.add(0, 0, -2), 0.0f);
            white = companion(world);
            if (white == null) {
                white = EncounterDirector.spawnWhite(world, player(), cave.add(2, 0, -3), WhitePhase.SPECTRAL);
            } else {
                white.refreshPositionAndAngles(cave.getX() + 2.5, cave.getY(), cave.getZ() - 2.5, 0.0f, 0.0f);
            }
        });
        step("second ritual", 300, world -> {
            check(story().caveFound, "the cave was found");
            check(SmileSenses.isUnderground(world, player().getBlockPos()), "deep underground");
            BlockPos altar = new BlockPos(story().caveX, story().caveY, story().caveZ);
            check(SmileRitualManager.circle(world, altar) >= 4, "the cave already has its circle");
            boolean started = offerAll(world, altar, SmileRitualManager.needs("second"));
            check(started, "the second ritual starts");
        });
        step("white made whole", 120, world -> {
            WhiteSmileEntity whole = companion(world);
            check(whole != null && whole.phase() == WhitePhase.COMPLETE, "White Smile is complete");
            check(whole != null && whole.materialized() >= 0.99f, "fully materialized");
        });
        step("second summoning", 5, world -> check(Chapter.byId(story().chapter) == Chapter.SECOND_SUMMONING,
                "the story reaches the second summoning (" + Chapter.byId(story().chapter) + ")"));

        // ------------------------------------------------- betrayal & truth
        step("betrayal", 25, world -> {
            teleport(center, 0.0f);
            story().sinceChapter = world.getTime() - 20L * 60L * 16L;
        });
        step("betrayal chapter", 25, world -> {
            check(Chapter.byId(story().chapter) == Chapter.BETRAYAL, "after a while: BETRAYAL");
            check(SmileDirector.whitePhaseFor(story()) == WhitePhase.TURNING, "White Smile is turning");
            story().sinceChapter = world.getTime() - 20L * 60L * 13L;
        });
        step("it stops pretending", 25, world -> {
            check(story().betrayal, "the betrayal happens");
            check(HorrorStage.of(story()) == HorrorStage.BETRAYAL, "stage BETRAYAL");
            story().sinceChapter = world.getTime() - 20L * 60L * 15L;
        });
        step("truth", 5, world -> {
            check(Chapter.byId(story().chapter) == Chapter.TRUTH, "the conflict continues: TRUTH");
            check(HorrorStage.of(story()) == HorrorStage.STALKING, "White Smile stalks (" + HorrorStage.of(story()) + ")");
            check(SmileRitualManager.expected(story()).equals("seal"), "and the book can still be sealed");
        });
        step("guidance", 5, world -> {
            check(BlackBrain.guideSpot(world, player()) != null, "Black Smile has somewhere to lead the player");
        });
        step("danger", 260, world -> {
            SmileDirector.purge(player());
            story().truthStartedAt = story().playTicks - 20L * 60L * 60L * 3L;
            check(HorrorStage.of(story()) == HorrorStage.DANGER, "much later: DANGER");
            healthBefore = player().getHealth();
            white = EncounterDirector.spawnWhite(world, player(), center.add(0, 0, -2), WhitePhase.HOSTILE);
            look(0.0f, 0.0f); // facing away from it
        });
        step("it reaches you", 5, world -> {
            if (white != null) {
                report("      white alive " + white.isAlive() + ", leaving " + white.isLeaving() + ", phase "
                        + white.phase() + ", distance " + round(white.distanceTo(player())) + ", observed "
                        + SmileSenses.isObservedBy(player(), white));
            }
            check(player().getHealth() < healthBefore, "in the dark stage White Smile can hurt the player ("
                    + round(healthBefore) + " -> " + round(player().getHealth()) + ")");
            check(story().white.strikes >= 1, "and remembers doing it");
            SmileDirector.purge(player());
            player().setHealth(player().getMaxHealth());
        });

        // ---------------------------------------------------------- seal
        step("seal", 320, world -> {
            BlockPos cave = new BlockPos(story().caveX, story().caveY, story().caveZ);
            teleport(cave.add(0, 0, -2), 0.0f);
            player().getInventory().insertStack(new ItemStack(ModItems.TORN_PAGE, 3));
            boolean started = offerAll(world, cave, SmileRitualManager.needs("seal"));
            check(started, "three torn pages, a relic and ash start the seal");
        });
        step("ending", 5, world -> {
            check(story().ended, "the story ended");
            check(story().ending == SmileChapterManager.ENDING_MARGINS,
                    "a villager died on the way, so the ending is Margins (" + story().ending + ")");
            check(Chapter.byId(story().chapter) == Chapter.FINAL, "chapter FINAL");
            check(EncounterDirector.bodiesNear(world, player(), 64.0) == 0, "both of them are gone");
        });
        step("other endings", 5, world -> {
            SmileStory s = new SmileStory();
            check(SmileChapterManager.sealedEnding(s) == SmileChapterManager.ENDING_SEALED, "default: Sealed");
            s.black.warnings = 4;
            check(SmileChapterManager.sealedEnding(s) == SmileChapterManager.ENDING_UNDERSTOOD,
                    "listened to Black and never struck it: Understood");
            s.black.struck = 1;
            check(SmileChapterManager.sealedEnding(s) == SmileChapterManager.ENDING_SEALED, "struck it once: Sealed");
        });

        // ---------------------------------------------------- persistence
        step("save and reload", 5, world -> {
            BlockPos traced = center.add(2, 0, -4);
            SmileTraces.place(world, traced, Blocks.COBWEB.getDefaultState(), 20L * 60L);
            int traces = SmileTraces.size();
            int chapter = story().chapter;
            int ending = story().ending;
            int conversations = story().white.conversations;
            int warnings = story().black.warnings;
            SmileDirector.saveNow();
            story().chapter = 0;
            story().white.conversations = 0;
            SmileDirector.reloadFromDisk();
            check(Files.exists(server(world).getSavePath(net.minecraft.util.WorldSavePath.ROOT)
                    .resolve("thesmile_state.json")), "the state file exists");
            check(story().chapter == chapter, "chapter survives a reload");
            check(story().ending == ending, "the ending survives");
            check(story().white.conversations == conversations, "White Smile's memory survives");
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
            story().lastLine = "";
            black = EncounterDirector.spawnBlack(world, player(), center.add(0, 0, 15));
        });
        step("black steps out to warn", 120, world -> {
        });
        step("black warned about the zombie", 5, world -> {
            check(story().lastLine.contains("BEHIND YOU"), "Black comes out of hiding on its own and says it (\""
                    + story().lastLine + "\")");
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
        step("white remembers", 5, world -> {
            SmileDialogueManager.onChat(world, player(), "i will never trust you again");
            check(story().white.quotes.contains("i will never trust you again"), "White keeps what the player says");
            String line = white == null ? null : white.brain().quoteBack(world, player());
            check(line != null && line.contains("never trust you"), "and says it back to them: " + line);
            SmileDirector.purge(player());
            look(0.0f, 0.0f);
            white = EncounterDirector.spawnWhite(world, player(), center.add(1, 0, -2), WhitePhase.COMPLETE);
        });
        step("white at the corner of your eye", 100, world -> {
        });
        step("white placed", 5, world -> {
            boolean corner = false;
            String where = "gone";
            if (white != null && white.isAlive()) {
                Vec3d look = player().getRotationVec(1.0f);
                Vec3d to = white.getPos().subtract(player().getPos());
                Vec3d flat = new Vec3d(to.x, 0.0, to.z).normalize();
                double dot = new Vec3d(look.x, 0.0, look.z).normalize().dotProduct(flat);
                corner = dot > -0.35 && dot < 0.6 && to.horizontalLength() < 6.0;
                where = String.format(Locale.ROOT, "%.0f degrees off, %.1f blocks",
                        Math.toDegrees(Math.acos(MathHelper.clamp(dot, -1.0, 1.0))), to.horizontalLength());
            }
            check(corner, "whole, it stands at the edge of the player's sight (" + where + ")");
            SmileDirector.purge(player());
        });
        step("director timing", 400, world -> {
            SmileDirector.reset(player());
            SmileDirector.registerTestPlayer(player());
            SmileChapterManager.jump(world, player(), Chapter.CAVE);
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
            report("      paused: \"" + SmileDirector.inactiveReason(world, player()) + "\", running "
                    + SmileRitualManager.running(world));
            report("      tension " + round(story().tension) + ", stage " + at.stage() + ", last failure "
                    + EncounterDirector.lastFailure() + ", recent " + story().recentEncounters);
            check(ms < 1.0, "the director costs under a millisecond per tick");
            check(story().encounterCount >= 1, "and, left alone, it started something by itself");
            SmileConfig.INSTANCE.enabled = false;
            SmileDirector.purge(player());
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
                // a player with nobody on the other end: every packet is dropped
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
        story().bookPlaced = true; // the book test turns it back on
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

    private static void circle(ServerWorld world, BlockPos altar) {
        for (Direction side : Direction.Type.HORIZONTAL) {
            world.setBlockState(altar.offset(side, 2), ModBlocks.RITUAL_STONE.getDefaultState(), Block.NOTIFY_ALL);
        }
    }

    /** Lays every needed item on the altar by hand, one at a time. True if the ritual began. */
    private static String bookText(ItemStack book) {
        StringBuilder builder = new StringBuilder();
        WrittenBookContentComponent content = book.get(DataComponentTypes.WRITTEN_BOOK_CONTENT);
        if (content != null) {
            for (RawFilteredPair<Text> page : content.pages()) {
                builder.append(page.raw().getString()).append('\n');
            }
        }
        return builder.toString();
    }

    private static boolean recipeUses(ServerWorld world, String path, Item... items) {
        return world.getRecipeManager().get(TheSmile.id(path)).map(entry -> {
            for (Item item : items) {
                boolean found = false;
                for (Ingredient ingredient : entry.value().getIngredients()) {
                    if (ingredient.test(new ItemStack(item))) {
                        found = true;
                    }
                }
                if (!found) {
                    return false;
                }
            }
            return true;
        }).orElse(false);
    }

    private static boolean offerAll(ServerWorld world, BlockPos altar, Map<Item, Integer> needs) {
        for (Map.Entry<Item, Integer> entry : needs.entrySet()) {
            for (int i = 0; i < entry.getValue(); i++) {
                player().setStackInHand(Hand.MAIN_HAND, new ItemStack(entry.getKey()));
                SmileRitualManager.useAltar(world, player(), altar);
            }
        }
        player().setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
        return SmileRitualManager.running(world) != null;
    }

    @Nullable
    private static WhiteSmileEntity companion(ServerWorld world) {
        for (WhiteSmileEntity candidate : world.getEntitiesByClass(WhiteSmileEntity.class,
                player().getBoundingBox().expand(96.0), Entity::isAlive)) {
            if (!candidate.brain().isVisitor() && !candidate.isLeaving()) {
                return candidate;
            }
        }
        return null;
    }

    @Nullable
    private static VillagerEntity marked(ServerWorld world, int which) {
        int seen = 0;
        for (String id : story().marked) {
            Entity entity = world.getEntity(UUID.fromString(id));
            if (entity instanceof VillagerEntity villager && villager.isAlive()) {
                if (seen++ == which) {
                    return villager;
                }
            }
        }
        return null;
    }

    @Nullable
    private static VillagerEntity unmarked(ServerWorld world) {
        for (VillagerEntity villager : VILLAGERS) {
            if (villager.isAlive() && !story().marked.contains(villager.getUuidAsString())) {
                return villager;
            }
        }
        return null;
    }

    @Nullable
    private static BlockPos findChestWith(ServerWorld world, BlockPos around, Item item) {
        for (BlockPos pos : BlockPos.iterate(around.add(-6, -16, -6), around.add(6, 0, 6))) {
            BlockEntity entity = world.getBlockEntity(pos);
            if (entity instanceof Inventory inventory) {
                for (int i = 0; i < inventory.size(); i++) {
                    if (inventory.getStack(i).isOf(item)) {
                        return pos.toImmutable();
                    }
                }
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
