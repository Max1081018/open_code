package dev.thesmile.ai;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.thesmile.Safe;
import dev.thesmile.SmileConfig;
import dev.thesmile.TheSmile;
import dev.thesmile.ai.SmileSigns.Voice;
import dev.thesmile.entity.SmileBodyEntity;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.entity.WhitePhase;
import dev.thesmile.entity.WhiteSmileEntity;
import dev.thesmile.net.CinematicPayload;
import dev.thesmile.net.PresencePayload;
import dev.thesmile.registry.ModSounds;
import dev.thesmile.story.SmileStory;
import net.fabricmc.fabric.api.entity.event.v1.EntitySleepEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.item.BlockItem;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The director: runs the haunting and both entities for every player.
 * <p>
 * There is nothing to summon. From the first time a player joins, Black Smile
 * is already in the world, and the white one is coming. Per player the
 * director keeps a {@link SmileStory} (saved) and a {@link Session}
 * (transient). Once a second it counts the days the player has lived here,
 * watches what they do (what they kill, where they die, when they sleep, what
 * they type), leaves the occasional sign, stages the white one's arrival on a
 * night after the fifth day, and lets the {@link EncounterDirector} decide
 * whether anything else happens. Four times a second it tells the client how
 * close a presence is.
 * <p>
 * Everything is saved to {@code thesmile_state.json} in the world folder, and
 * every time stored there is world time, so it means the same after a restart.
 */
public final class SmileDirector {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Map<UUID, SmileStory> STORIES = new HashMap<>();
    private static final Map<UUID, SmilePlaces> PLACES = new HashMap<>();
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    /** Players that are not in the player list (the headless test). */
    private static final Map<UUID, ServerPlayerEntity> TEST_PLAYERS = new HashMap<>();

    private static int tickCounter;
    @Nullable
    private static MinecraftServer server;

    private SmileDirector() {
    }

    /** What only matters while the player is online. */
    static final class Session {
        long joinedAt;
        int glitchTicks;
        float presence;
        long nextHunt;
        long nextIntercept;
        /** The welcome sign has been put up (or given up on) for this visit. */
        boolean welcomed;
        /** The welcome sign, while it stands and has not changed yet. */
        @Nullable
        SmileWelcome.Watch welcome;
        /** Whether a welcome sign from the last visit was still up (checked once per visit). */
        boolean checkedOldWelcome;
        boolean cameBack;
        /** The last encounter, while it is still being seen whether the player reacted to it. */
        String watching = "";
        long watchingSince;
        boolean reacted;
    }

    public static void init() {
        ServerLifecycleEvents.SERVER_STARTED.register(started -> {
            server = started;
            load(started);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(SmileDirector::save);
        // Save whenever the world is saved (autosave, pausing, /save-all). If the game is
        // killed afterwards, as phones do to apps in the background, a block changed in the
        // saved world is still on the list of things to put back.
        try {
            ServerLifecycleEvents.BEFORE_SAVE.register((saving, flush, force) -> {
                if (saving == server) {
                    save(saving, !flush);
                }
            });
        } catch (LinkageError olderFabricApi) {
            TheSmile.LOGGER.info("[THE SMILE] This Fabric API has no save event; saving once a minute only.");
        }
        // Back on the title screen, nothing of the world just left stays in memory.
        ServerLifecycleEvents.SERVER_STOPPED.register(stopped -> {
            if (server == stopped) {
                server = null;
            }
            SESSIONS.clear();
            TEST_PLAYERS.clear();
        });
        ServerTickEvents.END_SERVER_TICK.register(ticking -> Safe.run("director", () -> onServerTick(ticking)));

        ServerWorldEvents.UNLOAD.register((minecraftServer, world) -> SmileIllusions.clear(world));

        ServerPlayConnectionEvents.JOIN.register((handler, sender, minecraftServer) -> {
            ServerPlayerEntity player = handler.getPlayer();
            Session session = session(player);
            session.joinedAt = player.getEntityWorld().getTime();
            session.nextHunt = session.joinedAt + 20L * 60L * 2L;
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, minecraftServer) -> {
            SESSIONS.remove(handler.getPlayer().getUuid());
            PlayerModel.forget(handler.getPlayer().getUuid());
            SmileTricks.forget(handler.getPlayer().getUuid());
        });

        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, blockEntity) -> {
            if (player instanceof ServerPlayerEntity serverPlayer && world instanceof ServerWorld serverWorld) {
                if (mapsPlaces(serverWorld)) {
                    places(serverPlayer).mine(pos);
                }
                PlayerModel.of(serverPlayer).noteMined(serverWorld.getTime(), state);
            }
        });

        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            Safe.run("use block", () -> noteUse(player, world, hand, hitResult));
            return ActionResult.PASS;
        });

        // They read chat. They do not answer in it.
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> Safe.run("chat", () -> {
            if (sender.getEntityWorld() instanceof ServerWorld world) {
                String text = message.getContent().getString();
                if (!text.isEmpty() && !text.startsWith("/")) {
                    SmileWriting.heard(world, sender, story(sender), text);
                }
            }
        }));

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> Safe.run("death", () -> {
            if (entity instanceof ServerPlayerEntity dead) {
                SmileStory story = story(dead);
                story.deaths++;
                story.deathX = dead.getBlockX();
                story.deathY = dead.getBlockY();
                story.deathZ = dead.getBlockZ();
                story.deathDim = dead.getEntityWorld().getRegistryKey().getValue().toString();
                story.deathMarked = false;
                return;
            }
            if (source.getAttacker() instanceof ServerPlayerEntity player) {
                SmileStory story = story(player);
                story.kills++;
                story.lastKilled = killedName(entity.getType());
            }
        }));

        // Late on, some nights, the bed says there are monsters nearby. There are none you can see.
        EntitySleepEvents.ALLOW_SLEEPING.register((sleeper, sleepingPos) -> {
            boolean[] refused = {false};
            Safe.run("bed refusal", () -> refused[0] = sleeper instanceof ServerPlayerEntity player
                    && player.getEntityWorld() instanceof ServerWorld world && refuseSleep(world, player, sleepingPos));
            return refused[0] ? net.minecraft.entity.player.PlayerEntity.SleepFailureReason.NOT_SAFE : null;
        });

        EntitySleepEvents.STOP_SLEEPING.register((entity, bed) -> Safe.run("bed", () -> {
            if (entity instanceof ServerPlayerEntity player && player.getEntityWorld() instanceof ServerWorld world) {
                woke(world, player, bed);
            }
        }));
    }

    /** A right click on a block: the chest they keep things in, or a block placed where they build. */
    private static void noteUse(net.minecraft.entity.player.PlayerEntity player, net.minecraft.world.World world,
                                Hand hand, net.minecraft.util.hit.BlockHitResult hitResult) {
        if (hand != Hand.MAIN_HAND || !(player instanceof ServerPlayerEntity serverPlayer)
                || !(world instanceof ServerWorld serverWorld) || !mapsPlaces(serverWorld)) {
            return;
        }
        BlockPos used = hitResult.getBlockPos();
        if (world.getBlockState(used).getBlock() instanceof net.minecraft.block.ChestBlock && !player.isSneaking()) {
            // The chest they keep things in. It is the one that opens by itself later.
            SmileStory story = story(serverPlayer);
            story.hasChest = true;
            story.chestX = used.getX();
            story.chestY = used.getY();
            story.chestZ = used.getZ();
        } else if (player.getStackInHand(hand).getItem() instanceof BlockItem) {
            places(serverPlayer).build(used.offset(hitResult.getSide()));
        }
    }

    private static String killedName(EntityType<?> type) {
        String path = Registries.ENTITY_TYPE.getId(type).getPath();
        return path.replace('_', ' ').toLowerCase(Locale.ROOT);
    }

    // -------------------------------------------------------------- per tick

    /** Whether the mod was on at the last check, so switching it off is noticed once. */
    private static boolean wasEnabled = true;

    private static void onServerTick(MinecraftServer minecraftServer) {
        tickCounter++;
        if (tickCounter % 1200 == 0) {
            save(minecraftServer, true);
        }
        if (tickCounter % 100 == 0) {
            putThingsBack(minecraftServer);
        }
        for (ServerWorld world : minecraftServer.getWorlds()) {
            SmileIllusions.tick(world);
        }
        for (ServerPlayerEntity player : minecraftServer.getPlayerManager().getPlayerList()) {
            if (player.getEntityWorld() instanceof ServerWorld world) {
                tickPlayer(player, world);
            }
        }
    }

    /**
     * Every five seconds: whatever is due goes back. If the mod was switched off
     * in the settings since the last check, everything goes back at once.
     */
    public static void putThingsBack(MinecraftServer minecraftServer) {
        boolean everything = wasEnabled && !SmileConfig.INSTANCE.enabled;
        wasEnabled = SmileConfig.INSTANCE.enabled;
        for (ServerWorld world : minecraftServer.getWorlds()) {
            SmileTraces.tick(world, everything);
            if (everything) {
                // And whoever was standing out there goes too.
                for (SmileBodyEntity body : world.getEntitiesByType(
                        net.minecraft.util.TypeFilter.instanceOf(SmileBodyEntity.class), Entity::isAlive)) {
                    body.vanish();
                }
            }
        }
    }

    /** Runs one player's simulation; the headless test calls this for its fake player. */
    public static void tickFor(ServerPlayerEntity player, ServerWorld world) {
        tickPlayer(player, world);
    }

    private static void tickPlayer(ServerPlayerEntity player, ServerWorld world) {
        SmileStory story = story(player);
        Session session = session(player);
        long now = world.getTime();
        story.playTicks++;
        PlayerModel.of(player).observe(player, now);
        Safe.run("tricks", () -> SmileTricks.tick(world, player));
        if (session.glitchTicks > 0) {
            session.glitchTicks--;
        }
        if (!session.welcomed) {
            welcome(world, player, story, session, now);
        } else if (session.welcome != null && now % 5 == 0) {
            SmileWelcome.update(world, player, story, session.welcome, 5);
            if (session.welcome.done) {
                session.welcome = null;
            }
        }

        if ((tickCounter + (player.getId() & 15)) % 20 == 0) {
            countDays(world, story);
            if (player.getBlockY() < story.deepest) {
                story.deepest = player.getBlockY();
            }
            if (mapsPlaces(world)) {
                places(player).visit(player.getBlockPos());
            }
            if (active(world, player, session, now)) {
                SmileWriting.tickReply(world, player, story);
                if (RedNight.active(world, player, story)) {
                    RedNight.announce(world, player, story);
                }
                beats(world, player, story, session, now);
                judgeReaction(player, story, session, now);
                EncounterDirector.Situation situation = EncounterDirector.read(world, player, story);
                if (EncounterDirector.pace(situation)) {
                    EncounterDirector.Encounter encounter = EncounterDirector.run(situation);
                    if (encounter != null) {
                        glitch(player, 2);
                        watchReaction(session, story, encounter.name(), now);
                        if (SmileConfig.INSTANCE.debug) {
                            TheSmile.LOGGER.info("[THE SMILE] encounter {} for {}", encounter,
                                    player.getName().getString());
                        }
                    }
                }
            }
            if (SmileConfig.INSTANCE.debug) {
                player.sendMessage(net.minecraft.text.Text.literal("[SMILE] " + describe(player)), true);
            }
        }

        if (tickCounter % 5 == 0 && player.networkHandler != null && !TEST_PLAYERS.containsKey(player.getUuid())) {
            ServerPlayNetworking.send(player, presencePayload(player, world, story, session));
        }
    }

    /**
     * What the client is told four times a second. With the mod switched off it
     * is told nothing is there and the story has not started, so the wind, the
     * red sky and the dark edges all stop too, not only the encounters.
     */
    static PresencePayload presencePayload(ServerPlayerEntity player, ServerWorld world, SmileStory story,
                                           Session session) {
        // (The screenshot test switches the director off so nothing unscripted gets in the frame,
        // but its shots need the screen effects.)
        if (!SmileConfig.INSTANCE.enabled && !SmileQaClient.running()) {
            session.presence = 0.0f;
            return new PresencePayload(0.0f, 0, false, 0, PresencePayload.OFF);
        }
        float presence = computePresence(player, world, story);
        session.presence = presence;
        return new PresencePayload(presence, session.glitchTicks, presence > 0.42f, HorrorStage.of(story).level(),
                flags(world, player, story));
    }

    /** The payload for a player, for the tests. */
    public static PresencePayload presencePayloadForTest(ServerPlayerEntity player, ServerWorld world) {
        return presencePayload(player, world, story(player), session(player));
    }

    /** Starts watching whether this encounter gets a reaction out of the player. */
    private static void watchReaction(Session session, SmileStory story, String encounter, long now) {
        if (!session.watching.isEmpty()) {
            story.noteReaction(session.watching, session.reacted);
        }
        session.watching = encounter;
        session.watchingSince = now;
        session.reacted = false;
    }

    /**
     * Did it work? Spinning round, breaking into a run, or freezing where they
     * stood in the twelve seconds after something happened all count. What works
     * on this player is what they get more of.
     */
    private static void judgeReaction(ServerPlayerEntity player, SmileStory story, Session session, long now) {
        if (session.watching.isEmpty()) {
            return;
        }
        PlayerModel model = PlayerModel.of(player);
        long since = now - session.watchingSince;
        if (since > 10 && (model.lastTurnAt() > session.watchingSince || player.isSprinting()
                || since > 60 && model.stillFor(now) > 50 && model.stillFor(now) < since)) {
            session.reacted = true;
        }
        if (since > 240) {
            story.noteReaction(session.watching, session.reacted);
            session.watching = "";
        }
    }

    /**
     * Once the white one is close (CLOSER or later), about one bedtime in three,
     * never two nights running: "You may not rest now, there are monsters
     * nearby". There are none. Something steps outside. The next try works.
     */
    static boolean refuseSleep(ServerWorld world, ServerPlayerEntity player, BlockPos bed) {
        if (!SmileConfig.INSTANCE.enabled || TEST_PLAYERS.containsKey(player.getUuid())) {
            return false;
        }
        SmileStory story = story(player);
        if (!sleepRefusable(story) || world.getRandom().nextInt(3) != 0 || !inactiveReason(world, player).isEmpty()) {
            return false;
        }
        return refuseSleepNow(world, player, bed);
    }

    /** Late enough, and not in the last three days. Public for the tests. */
    public static boolean sleepRefusable(SmileStory story) {
        return HorrorStage.of(story).atLeast(HorrorStage.CLOSER) && story.daysLived - story.lastNoSleepDay >= 3;
    }

    /** The refusal itself, without the dice. Public for the tests. */
    public static boolean refuseSleepNow(ServerWorld world, ServerPlayerEntity player, BlockPos bed) {
        SmileStory story = story(player);
        story.lastNoSleepDay = story.daysLived;
        Vec3d outside = SmileSenses.behind(player, 5.0, 0.0, world.getRandom());
        SmileIllusions.soundAt(world, outside, story.whiteArrived ? ModSounds.WHITE_STEP : ModSounds.BLACK_STEP,
                0.45f, 0.9f, 30);
        SmileIllusions.soundAt(world, outside, story.whiteArrived ? ModSounds.WHITE_STEP : ModSounds.BLACK_STEP,
                0.4f, 0.88f, 44);
        story.noteEncounter("NO_SLEEP", world.getTime());
        return true;
    }

    /** A few seconds after joining: a sign in front of them, so they know it is running. */
    private static void welcome(ServerWorld world, ServerPlayerEntity player, SmileStory story, Session session,
                                long now) {
        long since = now - session.joinedAt;
        if (!SmileConfig.INSTANCE.enabled || !SmileConfig.INSTANCE.welcomeSign
                || TEST_PLAYERS.containsKey(player.getUuid()) || since > SmileWelcome.GIVE_UP || since < 0) {
            session.welcomed = true;
            return;
        }
        if (since < SmileWelcome.DELAY || since % 10 != 0 || !player.isAlive() || player.isSpectator()
                || !player.isOnGround()) {
            return;
        }
        if (!session.checkedOldWelcome) {
            // Back within a few minutes: the last sign is still up. Take it away so
            // there is only ever one, and let the new one notice.
            session.checkedOldWelcome = true;
            BlockPos old = SmileWelcome.standing(world, story);
            session.cameBack = old != null && SmileTraces.undoNow(world, old);
        }
        String message = session.cameBack ? SmileWelcome.again(story)
                : SmileWelcome.message(story, player.getName().getString());
        BlockPos at = SmileWelcome.place(world, player, message);
        if (at != null) {
            session.welcomed = true;
            session.welcome = new SmileWelcome.Watch(at);
            SmileWelcome.remember(world, story, at);
            TheSmile.LOGGER.info("[THE SMILE] Welcome sign for {} at {}.", player.getName().getString(),
                    at.toShortString());
        }
    }

    /** A new day is a day lived, however it came (sleeping counts; skipping with /time counts once). */
    static void countDays(ServerWorld world, SmileStory story) {
        long day = world.getTimeOfDay() / 24000L;
        if (story.lastDay < 0) {
            story.lastDay = day;
        } else if (day != story.lastDay) {
            story.lastDay = day;
            story.daysLived++;
        }
    }

    /** May anything happen to this player at all right now? */
    private static boolean active(ServerWorld world, ServerPlayerEntity player, Session session, long now) {
        return inactiveReason(world, player).isEmpty();
    }

    /** Why nothing may happen to this player right now, or "" if something may. */
    public static String inactiveReason(ServerWorld world, ServerPlayerEntity player) {
        if (!SmileConfig.INSTANCE.enabled) {
            return "disabled in the config";
        }
        if (!player.isAlive() || player.isSpectator()) {
            return "the player is dead or spectating";
        }
        if (world.getDifficulty() == Difficulty.PEACEFUL) {
            return "peaceful difficulty";
        }
        long left = SmileConfig.INSTANCE.graceSeconds * 20L - (world.getTime() - session(player).joinedAt);
        if (left > 0) {
            return "grace period after joining, " + (left / 20) + " s left";
        }
        return "";
    }

    private static int flags(ServerWorld world, ServerPlayerEntity player, SmileStory story) {
        int flags = 0;
        BlockPos pos = player.getBlockPos();
        if (SmileSenses.isUnderground(world, pos)) {
            flags |= PresencePayload.UNDERGROUND;
        }
        if (SmileSenses.isDark(world, pos)) {
            flags |= PresencePayload.DARK;
        }
        if (!world.getEntitiesByClass(WhiteSmileEntity.class, player.getBoundingBox().expand(20.0),
                Entity::isAlive).isEmpty()) {
            flags |= PresencePayload.WHITE_NEAR;
        }
        if (!world.getEntitiesByClass(SmileEntity.class, player.getBoundingBox().expand(32.0),
                Entity::isAlive).isEmpty()) {
            flags |= PresencePayload.BLACK_NEAR;
        }
        if (RedNight.active(world, player, story)) {
            flags |= PresencePayload.RED_NIGHT;
        }
        return flags;
    }

    // ----------------------------------------------------------- the white one

    /** What the white one looks like at this point. */
    public static WhitePhase whitePhaseFor(SmileStory story) {
        HorrorStage stage = HorrorStage.of(story);
        if (stage.atLeast(HorrorStage.STALKING)) {
            return WhitePhase.HOSTILE;
        }
        if (stage.atLeast(HorrorStage.CLOSER)) {
            return WhitePhase.TURNING;
        }
        return WhitePhase.SPECTRAL;
    }

    /**
     * What has to happen, rather than what might: the warning the evening
     * before the white one comes, its first appearance, a sign where the
     * player died, Black Smile cutting the white one off, and the hunting at
     * the end.
     */
    private static void beats(ServerWorld world, ServerPlayerEntity player, SmileStory story,
                              Session session, long now) {
        HorrorStage stage = HorrorStage.of(story);
        boolean night = RedNight.night(world.getTimeOfDay() % 24000L);
        long timeOfDay = world.getTimeOfDay() % 24000L;

        // The evening before it is due, Black Smile tries to tell you.
        if (!story.forewarned && stage.atLeast(HorrorStage.WARNINGS) && !story.whiteArrived
                && story.daysLived + 1 >= HorrorStage.ARRIVAL.day() / Math.max(0.25f, SmileConfig.INSTANCE.intensity)
                && timeOfDay > 10500 && timeOfDay < 14000) {
            BlockPos home = homeOf(player);
            BlockPos at = null;
            if (home != null && home.getSquaredDistance(player.getBlockPos()) > 20 * 20) {
                at = SmileWriting.leaveAt(world, home, player.getPos(), story, Voice.BLACK, "IT IS COMING");
            }
            if (at == null) {
                at = SmileWriting.leave(world, player, story, Voice.BLACK, "IT IS COMING", 12);
            }
            story.forewarned = at != null;
        }

        // Its first time: far away, at night, standing still. Some night after the
        // fifth day, a few minutes into the dark (about four on average), never at dusk.
        // Under the night sky: not in the Nether, where the clock still says night.
        if (stage.atLeast(HorrorStage.ARRIVAL) && !story.whiteArrived && night && timeOfDay > 14500
                && world.getDimension().hasSkyLight() && world.getRandom().nextInt(240) == 0) {
            arrive(world, player, story);
        }

        // Where you died, it leaves a mark for when you come back.
        if (!story.deathMarked && diedIn(story, world) && stage.atLeast(HorrorStage.ENVIRONMENT)) {
            BlockPos death = new BlockPos(story.deathX, story.deathY, story.deathZ);
            double d = Math.sqrt(death.getSquaredDistance(player.getBlockPos()));
            if (d > 10.0 && d < 40.0) {
                SmileWriting.leaveAt(world, death, player.getPos(), story,
                        story.whiteArrived && world.getRandom().nextBoolean() ? Voice.WHITE : Voice.BLACK,
                        story.whiteArrived ? "does it hurt to die" : "YOU DIED HERE");
                story.deathMarked = true;
            } else if (d > 200.0) {
                story.deathMarked = true; // they never went back
            }
        }

        // Black Smile gets between them once the white one is close.
        if (now >= session.nextIntercept && stage.atLeast(HorrorStage.CLOSER)) {
            for (WhiteSmileEntity white : world.getEntitiesByClass(WhiteSmileEntity.class,
                    player.getBoundingBox().expand(9.0), Entity::isAlive)) {
                if (white.isLeaving() || world.getRandom().nextInt(3) != 0) {
                    continue;
                }
                session.nextIntercept = now + 20L * 60L * 3L;
                BlockPos spot = SmileSenses.floorAt(world,
                        MathHelper.floor((white.getX() + player.getX()) / 2.0 + 1.0),
                        MathHelper.floor((white.getZ() + player.getZ()) / 2.0), player.getBlockY(), true);
                if (spot != null) {
                    SmileEntity black = EncounterDirector.spawnBlack(world, player, spot);
                    if (black != null) {
                        black.brain().setMode(BlackBrain.Mode.INTERCEPT);
                    }
                }
                break;
            }
        }

        // At the end, the white one hunts at night and in the dark.
        if (stage.atLeast(HorrorStage.STALKING) && now >= session.nextHunt
                && (night || SmileSenses.isDark(world, player.getBlockPos()))
                && !bodyNear(world, player, WhiteSmileEntity.class, 48.0)) {
            session.nextHunt = now + 20L * 60L * (stage == HorrorStage.DANGER ? 4 : 7)
                    + world.getRandom().nextInt(20 * 60 * 3);
            BlockPos spot = SmileSenses.findHiddenSpot(world, player, null, 20.0, 34.0);
            if (spot != null) {
                EncounterDirector.spawnWhite(world, player, spot, WhitePhase.HOSTILE);
            }
        }
    }

    /**
     * Whether the last death was in this world. The same numbers in the Nether
     * are somewhere else entirely. A death from an old save, kept without its
     * dimension, counts as an overworld one. Public for the tests.
     */
    public static boolean diedIn(SmileStory story, ServerWorld world) {
        return story.deathDim == null ? world.getRegistryKey() == net.minecraft.world.World.OVERWORLD
                : story.deathDim.equals(world.getRegistryKey().getValue().toString());
    }

    /**
     * The player got out of bed. Some mornings, something was there while they
     * slept: a sign by the bed, or one of them standing over it.
     */
    static void woke(ServerWorld world, ServerPlayerEntity player, BlockPos bed) {
        SmileStory story = story(player);
        long timeOfDay = world.getTimeOfDay() % 24000L;
        if (timeOfDay > 2000L) {
            return; // got up in the night, or never fell asleep
        }
        story.sleeps++;
        story.lastSleptAt = world.getTime();
        HorrorStage stage = HorrorStage.of(story);
        if (!stage.atLeast(HorrorStage.ENVIRONMENT) || story.daysLived - story.lastBedsideDay < 2
                || world.getRandom().nextInt(100) >= 45 || !inactiveReason(world, player).isEmpty()) {
            return;
        }
        story.lastBedsideDay = story.daysLived;
        bedside(world, player, bed, stage);
    }

    /**
     * The white one is seen for the first time. From now on it is in the world
     * for this player. Returns false (and nothing changes) if it had nowhere to
     * stand. Public for the tests.
     */
    public static boolean arrive(ServerWorld world, ServerPlayerEntity player, SmileStory story) {
        if (story.whiteArrived || !EncounterDirector.whiteArrival(EncounterDirector.read(world, player, story))) {
            return false;
        }
        story.whiteArrived = true;
        story.whiteArrivedDay = story.daysLived;
        return true;
    }

    /** What is at the bed in the morning. Public for the tests. */
    public static boolean bedside(ServerWorld world, ServerPlayerEntity player, BlockPos bed, HorrorStage stage) {
        SmileStory story = story(player);
        boolean standing = stage.atLeast(HorrorStage.WARNINGS) && world.getRandom().nextInt(3) != 0;
        if (standing) {
            // Beside the bed, just behind where the player is looking when they get up.
            BlockPos spot = null;
            for (BlockPos pos : BlockPos.iterateOutwards(bed, 3, 1, 3)) {
                if (pos.getSquaredDistance(player.getBlockPos()) >= 4 && SmileSenses.isStandable(world, pos)
                        && !SmileSenses.inViewCone(player, Vec3d.ofCenter(pos), 0.3)) {
                    spot = pos.toImmutable();
                    break;
                }
            }
            if (spot != null) {
                SmileBodyEntity body;
                if (story.whiteArrived) {
                    body = EncounterDirector.spawnWhite(world, player, spot, whitePhaseFor(story));
                    if (body instanceof WhiteSmileEntity white) {
                        white.brain().setVisitor(true);
                        white.brain().setBedside(true);
                    }
                } else {
                    SmileEntity black = EncounterDirector.spawnBlack(world, player, spot);
                    if (black != null) {
                        black.brain().setMode(BlackBrain.Mode.BEDSIDE);
                    }
                    body = black;
                }
                if (body != null) {
                    body.faceTowards(Vec3d.ofCenter(bed));
                    body.vanishAfter(20 * 20);
                    story.noteEncounter("BEDSIDE", world.getTime());
                    return true;
                }
            }
        }
        String line = story.whiteArrived
                ? (story.sleeps >= 3 ? "you sleep a lot" : "good morning")
                : "I WATCHED YOU SLEEP";
        return SmileWriting.leaveAt(world, bed, player.getPos(), story,
                story.whiteArrived ? Voice.WHITE : Voice.BLACK, line) != null;
    }

    private static boolean bodyNear(ServerWorld world, ServerPlayerEntity player,
                                    Class<? extends SmileBodyEntity> type, double range) {
        return !world.getEntitiesByClass(type, player.getBoundingBox().expand(range), Entity::isAlive).isEmpty();
    }

    // --------------------------------------------------------------- queries

    public static SmileStory story(ServerPlayerEntity player) {
        return STORIES.computeIfAbsent(player.getUuid(), id -> new SmileStory());
    }

    /** Forgets everything about this player: the haunting starts again from day 0. */
    public static void reset(ServerPlayerEntity player) {
        STORIES.put(player.getUuid(), new SmileStory());
        PLACES.remove(player.getUuid());
        SESSIONS.remove(player.getUuid());
    }

    public static SmilePlaces places(ServerPlayerEntity player) {
        return PLACES.computeIfAbsent(player.getUuid(), id -> new SmilePlaces());
    }

    private static Session session(ServerPlayerEntity player) {
        return SESSIONS.computeIfAbsent(player.getUuid(), id -> {
            Session session = new Session();
            session.joinedAt = player.getEntityWorld().getTime();
            return session;
        });
    }

    /**
     * Where the player lives: the bed they sleep in, else the place the white
     * one found, else the corner of the world they keep coming back to.
     */
    @Nullable
    public static BlockPos homeOf(ServerPlayerEntity player) {
        BlockPos bed = player.getSpawnPointPosition();
        if (bed != null && player.getSpawnPointDimension() == player.getEntityWorld().getRegistryKey()) {
            return bed;
        }
        if (!(player.getEntityWorld() instanceof ServerWorld world) || !mapsPlaces(world)) {
            return null;
        }
        SmileStory story = story(player);
        if (story.white.knowsHome) {
            return new BlockPos(story.white.homeX, story.white.homeY, story.white.homeZ);
        }
        BlockPos cell = places(player).home();
        return cell == null ? null : cell.add(8, 8, 8);
    }

    /**
     * The places a player keeps going back to are only learned and used in the
     * overworld: Nether coordinates are a different map, and a home learned there
     * would put things in the wrong spot back here.
     */
    public static boolean mapsPlaces(ServerWorld world) {
        return world.getRegistryKey() == net.minecraft.world.World.OVERWORLD;
    }

    @Nullable
    public static ServerPlayerEntity offlineTestPlayer(UUID id) {
        return TEST_PLAYERS.get(id);
    }

    /**
     * The nearest living, non-spectator player within range of an entity (the
     * tests' offline player counts too). Null if there is none.
     */
    @Nullable
    public static ServerPlayerEntity nearestPlayer(ServerWorld world, Entity entity, double range) {
        if (world.getClosestPlayer(entity, range) instanceof ServerPlayerEntity nearest) {
            return nearest;
        }
        ServerPlayerEntity best = null;
        for (ServerPlayerEntity test : TEST_PLAYERS.values()) {
            if (test.getEntityWorld() == world && test.isAlive() && !test.isSpectator()
                    && test.squaredDistanceTo(entity) <= range * range
                    && (best == null || test.squaredDistanceTo(entity) < best.squaredDistanceTo(entity))) {
                best = test;
            }
        }
        return best;
    }

    public static void registerTestPlayer(ServerPlayerEntity player) {
        TEST_PLAYERS.put(player.getUuid(), player);
        session(player).joinedAt = player.getEntityWorld().getTime() - 20L * 3600L;
    }

    public static void unregisterTestPlayer(ServerPlayerEntity player) {
        TEST_PLAYERS.remove(player.getUuid());
    }

    public static float presence(ServerPlayerEntity player) {
        return session(player).presence;
    }

    public static void glitch(ServerPlayerEntity player, int ticks) {
        Session session = session(player);
        session.glitchTicks = Math.max(session.glitchTicks, ticks);
    }

    /** A screen effect on this player's client only. */
    public static void cinematic(ServerPlayerEntity player, String kind, int ticks, float strength) {
        if (player.networkHandler != null && !TEST_PLAYERS.containsKey(player.getUuid())) {
            ServerPlayNetworking.send(player, new CinematicPayload(kind, ticks, strength));
        }
    }

    /** Lets the next encounter happen immediately (tests). */
    public static void hurry(ServerPlayerEntity player) {
        SmileStory story = story(player);
        story.tension = 1.0f;
        // Far enough back that the quiet gap is over even in a world only minutes old.
        story.lastEncounterAt = player.getServerWorld().getTime() - 1_000_000L;
        story.lastSignAt = story.lastEncounterAt;
        Session session = session(player);
        session.joinedAt = 0L;
        session.nextHunt = 0L;
        session.nextIntercept = 0L;
    }

    /** Puts a player at a given day (tests): enough days and play time for it. */
    public static void setDay(ServerPlayerEntity player, int day) {
        SmileStory story = story(player);
        story.daysLived = day;
        HorrorStage reached = HorrorStage.UNCERTAINTY;
        for (HorrorStage stage : HorrorStage.values()) {
            if (day >= stage.day()) {
                reached = stage;
            }
        }
        story.playTicks = Math.max(story.playTicks, reached.minutes() * 1200L);
    }

    public static String describe(ServerPlayerEntity player) {
        SmileStory story = story(player);
        String text = "day " + story.daysLived + ", stage " + HorrorStage.of(story) + " ("
                + HorrorStage.of(story).level() + "), played " + story.playTicks / 1200L + " min, white "
                + (story.whiteArrived ? "here since day " + story.whiteArrivedDay : "not yet")
                + ", tension " + Math.round(story.tension * 100.0f) + "%, encounters " + story.encounterCount
                + ", presence " + Math.round(session(player).presence * 100.0f) + "%";
        if (player.getEntityWorld() instanceof ServerWorld world) {
            String reason = inactiveReason(world, player);
            if (!reason.isEmpty()) {
                text += ", paused: " + reason;
            }
        }
        return text;
    }

    /** Removes both of them around a player, without any theatre. */
    public static int purge(ServerPlayerEntity player) {
        if (!(player.getEntityWorld() instanceof ServerWorld world)) {
            return 0;
        }
        int count = 0;
        for (SmileBodyEntity body : world.getEntitiesByClass(SmileBodyEntity.class,
                player.getBoundingBox().expand(192.0), Entity::isAlive)) {
            body.removeQuietly();
            count++;
        }
        return count;
    }

    /** The work done every five ticks for a real player (presence and flags), for the timing test. */
    public static int presenceWorkForTest(ServerPlayerEntity player, ServerWorld world) {
        SmileStory story = story(player);
        return Float.floatToIntBits(computePresence(player, world, story)) ^ flags(world, player, story);
    }

    private static float computePresence(ServerPlayerEntity player, ServerWorld world, SmileStory story) {
        float presence = 0.0f;
        for (SmileBodyEntity body : world.getEntitiesByClass(SmileBodyEntity.class,
                player.getBoundingBox().expand(64.0), Entity::isAlive)) {
            double distance = Math.sqrt(body.squaredDistanceTo(player));
            float closeness = (float) Math.max(0.0, 1.0 - distance / 56.0);
            if (SmileSenses.isObservedBy(player, body)) {
                closeness = Math.max(closeness, 0.6f + 0.4f * (float) Math.max(0.0, 1.0 - distance / 40.0));
            }
            presence = Math.max(presence, closeness);
        }
        presence = Math.max(presence, story.tension * 0.3f);
        return MathHelper.clamp(presence, 0.0f, 1.0f);
    }

    // ----------------------------------------------------------- persistence

    public static void saveNow() {
        if (server != null) {
            save(server);
        }
    }

    public static void reloadFromDisk() {
        if (server != null) {
            load(server);
        }
    }

    private static Path statePath(MinecraftServer minecraftServer) {
        return minecraftServer.getSavePath(WorldSavePath.ROOT).resolve("thesmile_state.json");
    }

    /** Writes the state file away from the game thread, one write at a time, in order. */
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "THE SMILE save");
        thread.setDaemon(true);
        return thread;
    });

    /** Saves now and waits for it: used when the server stops and by the tests. */
    private static void save(MinecraftServer minecraftServer) {
        save(minecraftServer, false);
    }

    /**
     * The state is turned into text on the game thread (it is cheap, and it must
     * not change halfway through); the disk write, which can stall on a phone's
     * storage, happens on a background thread unless the caller has to wait.
     */
    private static void save(MinecraftServer minecraftServer, boolean background) {
        String json;
        Path path;
        try {
            State state = new State();
            for (Map.Entry<UUID, SmileStory> entry : STORIES.entrySet()) {
                PlayerState stored = new PlayerState();
                stored.id = entry.getKey().toString();
                stored.story = entry.getValue();
                SmilePlaces places = PLACES.get(entry.getKey());
                if (places != null) {
                    stored.visits = places.visitList();
                    stored.mining = places.miningList();
                    stored.building = places.buildingList();
                }
                state.players.add(stored);
            }
            state.traces = new ArrayList<>(SmileTraces.all());
            json = GSON.toJson(state);
            path = statePath(minecraftServer);
        } catch (Exception exception) {
            TheSmile.LOGGER.warn("[THE SMILE] Could not save the story.", exception);
            return;
        }
        if (background) {
            WRITER.execute(() -> write(path, json));
            return;
        }
        try {
            // Let a background write that is still going finish first, so it cannot land on top of this one.
            WRITER.submit(() -> { }).get(5L, TimeUnit.SECONDS);
        } catch (Exception ignored) {
            // carry on and write anyway
        }
        write(path, json);
    }

    private static void write(Path path, String json) {
        try {
            Files.createDirectories(path.getParent());
            Path temp = path.resolveSibling("thesmile_state.json.tmp");
            Files.writeString(temp, json);
            Files.move(temp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception exception) {
            TheSmile.LOGGER.warn("[THE SMILE] Could not save the story.", exception);
        }
    }

    private static void load(MinecraftServer minecraftServer) {
        STORIES.clear();
        PLACES.clear();
        SmileTraces.load(null);
        try {
            Path path = statePath(minecraftServer);
            if (!Files.exists(path)) {
                return;
            }
            State state = GSON.fromJson(Files.readString(path), State.class);
            if (state == null) {
                return;
            }
            if (state.players != null) {
                for (PlayerState stored : state.players) {
                    UUID id = UUID.fromString(stored.id);
                    SmileStory story = stored.story == null ? new SmileStory() : stored.story.repair();
                    if (state.version < 5) {
                        migrate(story);
                    }
                    STORIES.put(id, story);
                    SmilePlaces places = new SmilePlaces();
                    places.load(stored.visits, stored.mining, stored.building);
                    PLACES.put(id, places);
                }
            }
            SmileTraces.load(state.traces);
        } catch (Exception exception) {
            TheSmile.LOGGER.warn("[THE SMILE] Could not read the story; starting fresh.", exception);
        }
    }

    /**
     * Saves from before version 5 belonged to the old ritual story. Their
     * history is kept, and their play time becomes days, so a world that was
     * already deep into it does not start again from nothing.
     */
    private static void migrate(SmileStory story) {
        story.daysLived = (int) Math.min(30L, story.playTicks / 24000L);
        story.lastEncounterAt = 0L;
        story.lastSignAt = 0L;
    }

    private static final class State {
        int version = 5;
        List<PlayerState> players = new ArrayList<>();
        List<SmileTraces.Trace> traces = new ArrayList<>();
    }

    private static final class PlayerState {
        String id;
        List<int[]> visits;
        List<int[]> mining;
        List<int[]> building;
        SmileStory story;
    }
}
