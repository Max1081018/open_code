package dev.thesmile.ai;

import dev.thesmile.Safe;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.thesmile.SmileConfig;
import dev.thesmile.TheSmile;
import dev.thesmile.entity.SmileBodyEntity;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.entity.WhitePhase;
import dev.thesmile.entity.WhiteSmileEntity;
import dev.thesmile.item.ModItems;
import dev.thesmile.net.CinematicPayload;
import dev.thesmile.net.PresencePayload;
import dev.thesmile.story.SmileChapterManager;
import dev.thesmile.story.SmileDialogueManager;
import dev.thesmile.story.SmileQuests;
import dev.thesmile.story.SmileRitualManager;
import dev.thesmile.story.SmileStory;
import dev.thesmile.story.SmileStructures;
import dev.thesmile.story.SmileVillage;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.item.BlockItem;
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
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The director: runs the story, the pacing and both entities for every player.
 * <p>
 * Per player it keeps a {@link SmileStory} (saved) and a {@link Session}
 * (transient). Once a second it advances the story and quests, keeps White
 * Smile's companion body around in the chapters it belongs to, runs the story
 * beats that are not random (Black Smile guiding the player to a torn page,
 * stepping between the player and White Smile, the stalking in the last
 * chapter), and lets the {@link EncounterDirector} decide whether something
 * happens. Four times a second it tells the client how close a presence is.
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
        long nextWhite;
        long nextBeat;
        long nextIntercept;
        @Nullable
        BlockPos death;
    }

    public static void init() {
        ServerLifecycleEvents.SERVER_STARTED.register(started -> {
            server = started;
            load(started);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(SmileDirector::save);
        ServerTickEvents.END_SERVER_TICK.register(ticking -> Safe.run("director", () -> onServerTick(ticking)));

        ServerWorldEvents.UNLOAD.register((minecraftServer, world) -> {
            SmileIllusions.clear(world);
            SmileDialogueManager.clear(world);
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, minecraftServer) -> {
            ServerPlayerEntity player = handler.getPlayer();
            Session session = session(player);
            session.joinedAt = player.getEntityWorld().getTime();
            session.nextBeat = session.joinedAt + 1200L;
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, minecraftServer) -> {
            SESSIONS.remove(handler.getPlayer().getUuid());
            PlayerModel.forget(handler.getPlayer().getUuid());
        });

        // The book is never lost; see SmileQuests.recoverBook.
        ServerPlayerEvents.COPY_FROM.register((oldPlayer, newPlayer, alive) -> {
            if (newPlayer.getEntityWorld() instanceof ServerWorld world) {
                Session session = session(newPlayer);
                SmileQuests.recoverBook(world, newPlayer, session.death);
                session.death = null;
            }
        });

        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, blockEntity) -> {
            if (player instanceof ServerPlayerEntity serverPlayer && world instanceof ServerWorld serverWorld) {
                places(serverPlayer).mine(pos);
                PlayerModel.of(serverPlayer).noteMined(serverWorld.getTime());
                SmileQuests.onBlockBroken(serverWorld, serverPlayer, pos, state);
            }
        });

        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            if (!world.isClient() && hand == Hand.MAIN_HAND && player instanceof ServerPlayerEntity serverPlayer
                    && player.getStackInHand(hand).getItem() instanceof BlockItem) {
                places(serverPlayer).build(hitResult.getBlockPos().offset(hitResult.getSide()));
            }
            return ActionResult.PASS;
        });

        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> {
            if (sender.getEntityWorld() instanceof ServerWorld world) {
                String text = message.getContent().getString();
                if (!text.isEmpty() && !text.startsWith("/")) {
                    SmileDialogueManager.onChat(world, sender, text);
                }
            }
        });

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayerEntity dead) {
                session(dead).death = dead.getBlockPos();
                return;
            }
            if (source.getAttacker() instanceof ServerPlayerEntity player
                    && entity.getEntityWorld() instanceof ServerWorld world) {
                SmileQuests.onMobKilled(world, player, entity);
            }
        });
    }

    // -------------------------------------------------------------- per tick

    private static void onServerTick(MinecraftServer minecraftServer) {
        tickCounter++;
        if (tickCounter % 1200 == 0) {
            save(minecraftServer);
        }
        if (tickCounter % 100 == 0) {
            for (ServerWorld world : minecraftServer.getWorlds()) {
                SmileTraces.tick(world, false);
                SmileVillage.tick(world);
            }
        }
        for (ServerWorld world : minecraftServer.getWorlds()) {
            SmileIllusions.tick(world);
            SmileDialogueManager.tick(world);
            SmileRitualManager.tick(world);
        }
        for (ServerPlayerEntity player : minecraftServer.getPlayerManager().getPlayerList()) {
            if (player.getEntityWorld() instanceof ServerWorld world) {
                tickPlayer(player, world);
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
        if (session.glitchTicks > 0) {
            session.glitchTicks--;
        }

        if (!story.bookPlaced && now - session.joinedAt > 80 && player.isAlive()) {
            story.bookPlaced = SmileStructures.placeBook(world, player);
        }

        if ((tickCounter + (player.getId() & 15)) % 20 == 0) {
            places(player).visit(player.getBlockPos());
            SmileQuests.tick(world, player, story);
            SmileChapterManager.tick(world, player, story);
            if (active(world, player, session, now)) {
                if (RedNight.active(world, player, story)) {
                    RedNight.announce(world, player, story);
                }
                maintainWhite(world, player, story, session, now);
                storyBeats(world, player, story, session, now);
                EncounterDirector.Situation situation = EncounterDirector.read(world, player, story);
                if (EncounterDirector.pace(situation)) {
                    EncounterDirector.Encounter encounter = EncounterDirector.run(situation);
                    if (encounter != null) {
                        glitch(player, 2);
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
            float presence = computePresence(player, world, story);
            session.presence = presence;
            ServerPlayNetworking.send(player, new PresencePayload(presence, session.glitchTicks, presence > 0.42f,
                    HorrorStage.of(story).level(), flags(world, player, story)));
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
        if (SmileRitualManager.running(world) != null) {
            return "a ritual scene is running";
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
        if (SmileRitualManager.running(world) != null) {
            flags |= PresencePayload.RITUAL;
        }
        if (RedNight.active(world, player, story)) {
            flags |= PresencePayload.RED_NIGHT;
        }
        return flags;
    }

    // ----------------------------------------------------------- white smile

    public static WhitePhase whitePhaseFor(SmileStory story) {
        Chapter chapter = Chapter.byId(story.chapter);
        if (chapter.atLeast(Chapter.TRUTH) || story.betrayal) {
            return WhitePhase.HOSTILE;
        }
        if (chapter == Chapter.BETRAYAL) {
            return WhitePhase.TURNING;
        }
        if (chapter == Chapter.SECOND_SUMMONING) {
            return WhitePhase.COMPLETE;
        }
        return WhitePhase.SPECTRAL;
    }

    /** In the chapters where it walks beside the player, it is never simply gone for long. */
    private static void maintainWhite(ServerWorld world, ServerPlayerEntity player, SmileStory story,
                                      Session session, long now) {
        Chapter chapter = Chapter.byId(story.chapter);
        if (!chapter.atLeast(Chapter.WHITE_HELP) || chapter.atLeast(Chapter.TRUTH) || story.betrayal) {
            return;
        }
        WhitePhase phase = whitePhaseFor(story);
        for (WhiteSmileEntity white : world.getEntitiesByClass(WhiteSmileEntity.class,
                player.getBoundingBox().expand(64.0), Entity::isAlive)) {
            if (!white.brain().isVisitor()) {
                if (white.phase() != phase && phase.stage() > white.phase().stage()) {
                    white.setPhase(phase);
                }
                return;
            }
        }
        if (now < session.nextWhite) {
            return;
        }
        session.nextWhite = now + 400 + world.getRandom().nextInt(500);
        BlockPos spot = SmileSenses.findHiddenSpot(world, player, null, 7.0, 15.0);
        if (spot != null) {
            EncounterDirector.spawnWhite(world, player, spot, phase);
        }
    }

    /** What has to happen for the story to continue, rather than what might happen. */
    private static void storyBeats(ServerWorld world, ServerPlayerEntity player, SmileStory story,
                                   Session session, long now) {
        Chapter chapter = Chapter.byId(story.chapter);

        // Black Smile gets between them, once the white one is no longer harmless.
        if (now >= session.nextIntercept && chapter.atLeast(Chapter.SECOND_SUMMONING) && chapter != Chapter.FINAL) {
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

        if (now < session.nextBeat) {
            return;
        }
        session.nextBeat = now + 20L * 60L * (3 + world.getRandom().nextInt(4));

        boolean hunted = chapter == Chapter.TRUTH || (chapter == Chapter.FINAL && story.ending == 3);
        if (chapter == Chapter.TRUTH) {
            // Black Smile leads the player to the pages that were torn out.
            int owned = player.getInventory().count(ModItems.TORN_PAGE);
            if (story.pagesFound + owned < 3 && !bodyNear(world, player, SmileEntity.class, 64.0)) {
                Vec3d target = BlackBrain.guideSpot(world, player);
                BlockPos from = SmileSenses.findVisibleSpot(world, player, 8.0, 12.0);
                if (target != null && from != null) {
                    SmileEntity black = EncounterDirector.spawnBlack(world, player, from);
                    if (black != null) {
                        black.brain().guide(target, true);
                        return;
                    }
                }
            }
        }
        if (hunted) {
            // And White Smile hunts, more often in the dark.
            if (!bodyNear(world, player, WhiteSmileEntity.class, 48.0)
                    && (SmileSenses.isDark(world, player.getBlockPos()) || !world.isDay()
                    || world.getRandom().nextInt(3) == 0)) {
                BlockPos spot = SmileSenses.findHiddenSpot(world, player, null, 20.0, 34.0);
                if (spot != null) {
                    EncounterDirector.spawnWhite(world, player, spot, WhitePhase.HOSTILE);
                }
            }
        }
    }

    private static boolean bodyNear(ServerWorld world, ServerPlayerEntity player,
                                    Class<? extends SmileBodyEntity> type, double range) {
        return !world.getEntitiesByClass(type, player.getBoundingBox().expand(range), Entity::isAlive).isEmpty();
    }

    // --------------------------------------------------------------- queries

    public static SmileStory story(ServerPlayerEntity player) {
        return STORIES.computeIfAbsent(player.getUuid(), id -> new SmileStory());
    }

    /** Forgets everything about this player: the story starts again from the beginning. */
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
     * Where the player lives: the bed they sleep in, else the place White Smile
     * was shown, else the corner of the world they keep coming back to.
     */
    @Nullable
    public static BlockPos homeOf(ServerPlayerEntity player) {
        BlockPos bed = player.getSpawnPointPosition();
        if (bed != null && player.getSpawnPointDimension() == player.getEntityWorld().getRegistryKey()) {
            return bed;
        }
        SmileStory story = story(player);
        if (story.white.knowsHome) {
            return new BlockPos(story.white.homeX, story.white.homeY, story.white.homeZ);
        }
        BlockPos cell = places(player).home();
        return cell == null ? null : cell.add(8, 8, 8);
    }

    @Nullable
    public static ServerPlayerEntity offlineTestPlayer(UUID id) {
        return TEST_PLAYERS.get(id);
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

    /** Lets the next encounter happen immediately (commands and tests). */
    public static void hurry(ServerPlayerEntity player) {
        SmileStory story = story(player);
        story.tension = 1.0f;
        // Far enough back that the quiet gap is over even in a world only minutes old.
        story.lastEncounterAt = player.getServerWorld().getTime() - 1_000_000L;
        Session session = session(player);
        session.joinedAt = 0L;
        session.nextBeat = 0L;
        session.nextWhite = 0L;
    }

    public static String describe(ServerPlayerEntity player) {
        SmileStory story = story(player);
        String text = "chapter " + Chapter.byId(story.chapter) + ", stage " + HorrorStage.of(story).level()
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

    /**
     * Clears whatever encounter was going on so a ritual scene has the stage to
     * itself. The companion White Smile is kept for the second ritual.
     */
    public static void purgeEncounters(ServerPlayerEntity player, boolean keepCompanion) {
        if (!(player.getEntityWorld() instanceof ServerWorld world)) {
            return;
        }
        for (SmileBodyEntity body : world.getEntitiesByClass(SmileBodyEntity.class,
                player.getBoundingBox().expand(96.0), Entity::isAlive)) {
            if (keepCompanion && body instanceof WhiteSmileEntity white && !white.brain().isVisitor()) {
                continue;
            }
            body.removeQuietly();
        }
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

    private static float computePresence(ServerPlayerEntity player, ServerWorld world, SmileStory story) {
        float presence = 0.0f;
        for (SmileBodyEntity body : world.getEntitiesByClass(SmileBodyEntity.class,
                player.getBoundingBox().expand(64.0), Entity::isAlive)) {
            if (body instanceof WhiteSmileEntity white && white.phase().stage() < WhitePhase.TURNING.stage()) {
                continue; // a friendly companion is not a presence
            }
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

    private static void save(MinecraftServer minecraftServer) {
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
            state.village = SmileVillage.save();
            Path path = statePath(minecraftServer);
            Files.createDirectories(path.getParent());
            Path temp = path.resolveSibling("thesmile_state.json.tmp");
            Files.writeString(temp, GSON.toJson(state));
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
                    if (state.version < 4) {
                        migrate(story);
                    }
                    STORIES.put(id, story);
                    SmilePlaces places = new SmilePlaces();
                    places.load(stored.visits, stored.mining, stored.building);
                    PLACES.put(id, places);
                }
            }
            SmileTraces.load(state.traces);
            SmileVillage.load(state.village);
        } catch (Exception exception) {
            TheSmile.LOGGER.warn("[THE SMILE] Could not read the story; starting fresh.", exception);
        }
    }

    /** Version 3 saves stored server-uptime timestamps and had no TRUTH chapter. */
    private static void migrate(SmileStory story) {
        if (story.chapter >= Chapter.TRUTH.ordinal()) {
            story.chapter = Chapter.FINAL.ordinal();
        }
        story.lastEncounterAt = 0L;
        story.lastWarningAt = 0L;
        story.lastTalkAt = 0L;
    }

    private static final class State {
        int version = 4;
        List<PlayerState> players = new ArrayList<>();
        List<SmileTraces.Trace> traces = new ArrayList<>();
        SmileVillage.Saved village;
    }

    private static final class PlayerState {
        String id;
        List<int[]> visits;
        List<int[]> mining;
        List<int[]> building;
        SmileStory story;
    }
}
