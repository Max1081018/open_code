package dev.thesmile.ai;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.thesmile.SmileConfig;
import dev.thesmile.TheSmile;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.entity.WhitePhase;
import dev.thesmile.entity.WhiteSmileEntity;
import dev.thesmile.story.SmileChapterManager;
import dev.thesmile.story.SmileDialogueManager;
import dev.thesmile.story.SmileQuests;
import dev.thesmile.story.SmileRitualManager;
import dev.thesmile.story.SmileStory;
import dev.thesmile.story.SmileStructures;
import dev.thesmile.net.PresencePayload;
import dev.thesmile.registry.ModEntities;
import dev.thesmile.registry.ModSounds;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.block.BlockState;
import net.minecraft.item.BlockItem;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.Difficulty;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The director.
 * <p>
 * One intelligence per world is not enough: the world also needs pacing, or the
 * mod becomes a mob that shows up constantly. The director decides how uneasy a
 * player is, when the world is allowed to be quiet, when an encounter may begin,
 * and how much of any of this the client is told.
 * <p>
 * Attention climbs in darkness and underground and falls in daylight, which is why
 * a lit base genuinely feels safer without ever being perfectly safe. It is
 * persisted to disk, so the pacing survives restarting the world.
 */
public final class SmileDirector {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Map<UUID, Mind> MINDS = new HashMap<>();

    private static int tickCounter;
    private static MinecraftServer server;

    private SmileDirector() {
    }

    /** Everything the director tracks for one player. */
    static final class Mind {
        float attention;
        long quietUntil;
        long lastEncounter;
        long joinedAt;
        long nextRoll;
        int glitchTicks;
        float presence;
        int encounters;
        /** Where this player goes, mines and builds, persisted with the world. */
        final SmilePlaces places = new SmilePlaces();
        long nextVisitSample;
        long nextEvent;
        /** The story this player is actually in, persisted with the world. */
        SmileStory story = new SmileStory();
        long nextWhite;
        long nextWarning;
        /** Where the player last died, so the book can be taken back out of the
         *  pile before the next player entity is created. */
        int deathX;
        int deathY;
        int deathZ;
        boolean hasDeathSpot;
    }

    public static void init() {
        ServerLifecycleEvents.SERVER_STARTED.register(started -> {
            server = started;
            load(started);
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(SmileDirector::save);

        ServerTickEvents.END_SERVER_TICK.register(SmileDirector::onServerTick);

        ServerWorldEvents.UNLOAD.register((minecraftServer, world) -> {
            SmileIllusions.clear(world);
            SmileDialogueManager.clear(world);
            SmileRitualManager.clear(world);
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, minecraftServer) -> {
            ServerPlayerEntity player = handler.getPlayer();
            Mind mind = mind(player);
            mind.joinedAt = minecraftServer.getTicks();
            mind.nextRoll = mind.joinedAt + 400L + player.getRandom().nextInt(600);
        });

        ServerPlayConnectionEvents.DISCONNECT.register((handler, minecraftServer) ->
                MINDS.remove(handler.getPlayer().getUuid()));

        // The book is not a thing you can lose. Whatever happens to the player,
        // it comes back with them, and the copy that was dropped where they
        // died is removed so there is never a duplicate.
        ServerPlayerEvents.COPY_FROM.register((oldPlayer, newPlayer, alive) -> {
            if (!(newPlayer.getEntityWorld() instanceof ServerWorld world)) {
                return;
            }
            Mind mind = mind(newPlayer);
            BlockPos death = mind.hasDeathSpot
                    ? new BlockPos(mind.deathX, mind.deathY, mind.deathZ)
                    : null;
            mind.hasDeathSpot = false;
            SmileQuests.recoverBook(world, newPlayer, death);
        });

        // What the player works on is part of what it knows about them. Breaking is
        // unambiguous; a right click only counts as building when a block is held.
        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, blockEntity) -> {
            if (!world.isClient() && player instanceof ServerPlayerEntity serverPlayer
                    && world instanceof ServerWorld serverWorld) {
                mind(serverPlayer).places.mine(pos);
                SmileQuests.onBlockBroken(serverWorld, serverPlayer, pos, state);
            }
        });

        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            if (!world.isClient() && hand == Hand.MAIN_HAND
                    && player instanceof ServerPlayerEntity serverPlayer
                    && player.getStackInHand(hand).getItem() instanceof BlockItem) {
                BlockPos target = hitResult.getBlockPos().offset(hitResult.getSide());
                mind(serverPlayer).places.build(target);
            }
            return ActionResult.PASS;
        });

        // Talking to White Smile is typing in normal chat. It answers when it
        // wants to, which is not every time.
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> {
            if (sender.getEntityWorld() instanceof ServerWorld world) {
                String text = message.getContent().getString();
                if (!text.isEmpty() && !text.startsWith("/")) {
                    SmileDialogueManager.onChat(world, sender, text);
                }
            }
        });

        // Villagers, skeletons and zombies are the only sources of the
        // ingredients, and only when the story is actually at that point.
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayerEntity deadPlayer) {
                Mind mind = mind(deadPlayer);
                BlockPos spot = deadPlayer.getBlockPos();
                mind.deathX = spot.getX();
                mind.deathY = spot.getY();
                mind.deathZ = spot.getZ();
                mind.hasDeathSpot = true;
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
        if (tickCounter % 600 == 0) {
            save(minecraftServer);
        }

        for (ServerPlayerEntity player : minecraftServer.getPlayerManager().getPlayerList()) {
            tickPlayer(minecraftServer, player);
        }
    }

    private static void tickPlayer(MinecraftServer minecraftServer, ServerPlayerEntity player) {
        if (player.getEntityWorld() instanceof ServerWorld world) {
            tickWorld(minecraftServer, player, world);
        }
    }

    /**
     * Runs the per-player simulation for a player that is not in the player list,
     * which is what the headless test harness uses.
     */
    public static void tickFor(ServerPlayerEntity player, ServerWorld world) {
        MinecraftServer current = server;
        if (current != null) {
            tickWorld(current, player, world);
        }
    }

    private static void tickWorld(MinecraftServer minecraftServer, ServerPlayerEntity player, ServerWorld world) {
        Mind mind = mind(player);
        long now = minecraftServer.getTicks();

        // Unease builds in the dark and underground, and drains in the open.
        BlockPos pos = player.getBlockPos();
        boolean dark = SmileSenses.blockLight(world, pos) < 8;
        boolean night = !world.isDay();
        boolean deep = pos.getY() < 52;

        float gain = 0.0f;
        if (dark) {
            gain += 0.00018f;
        }
        if (night && dark) {
            gain += 0.00016f;
        }
        if (deep && dark) {
            gain += 0.00012f;
        }
        if (SmileSenses.isSheltered(world, pos)) {
            gain += 0.00003f;
        }
        float delta = gain - 0.00011f;
        mind.attention = MathHelper.clamp(
                mind.attention + delta * SmileConfig.INSTANCE.intensity, 0.0f, 1.0f);

        if (mind.glitchTicks > 0) {
            mind.glitchTicks--;
        }

        SmileIllusions.tick(world);

        // The story is a real sequence of events in the world, run from the
        // same per-player tick, because it is about this player and not about
        // the server. These are all cheap reads; the expensive work (building
        // structures) only happens at the exact moment a chapter turns over.
        if (!mind.story.bookPlaced && now - mind.joinedAt > 80) {
            mind.story.bookPlaced = SmileStructures.placeBook(world, player);
        }
        if (tickCounter % 20 == 0) {
            SmileRitualManager.tick(world);
            SmileDialogueManager.tick(world);
            SmileQuests.tick(world, player, mind.story);
            SmileChapterManager.tick(world, player, mind.story);
            maintainWhite(world, player, mind, now);
            maybeWarning(world, player, mind, now);
        }

        // Where the player spends their time, sampled rarely: this is what makes a
        // house feel watched and a mine feel worked months later.
        if (now >= mind.nextVisitSample) {
            mind.nextVisitSample = now + 60L;
            mind.places.visit(pos);
        }

        if (now >= mind.nextEvent) {
            mind.nextEvent = now + 400L + player.getRandom().nextInt(1100);
            if (!isQuiet(player) && mind.attention > 0.12f
                    && player.getRandom().nextFloat() * 100.0f < 40.0f * SmileConfig.INSTANCE.intensity) {
                SmileEvents.Kind kind = SmileEvents.roll(world, player, sightings(world, player),
                        mind.places, now, true);
                if (kind != null) {
                    glitch(player, 2);
                    mind.attention = MathHelper.clamp(mind.attention + 0.03f, 0.0f, 1.0f);
                }
            }
        }

        if (now >= mind.nextRoll) {
            mind.nextRoll = now + 600L + player.getRandom().nextInt(300);
            roll(minecraftServer, player, world, mind, now);
        }

        if (SmileConfig.INSTANCE.debug && tickCounter % 20 == 0) {
            player.sendMessage(net.minecraft.text.Text.literal("[SMILE] " + describe(player)), true);
        }

        if (tickCounter % 5 == 0) {
            float presence = computePresence(player, world);
            mind.presence = presence;
            if (player.networkHandler != null) {
                ServerPlayNetworking.send(player, new PresencePayload(presence, mind.glitchTicks,
                        presence > 0.42f));
            }
        }
    }

    // --------------------------------------------------------------- pacing

    private static void roll(MinecraftServer minecraftServer, ServerPlayerEntity player,
                             ServerWorld world, Mind mind, long now) {
        if (!SmileConfig.INSTANCE.enabled) {
            return;
        }
        if (player.isSpectator() || player.isCreative() || !player.isAlive()) {
            return;
        }
        if (world.getDifficulty() == Difficulty.PEACEFUL) {
            return;
        }
        if (now - mind.joinedAt < SmileConfig.INSTANCE.graceSeconds * 20L) {
            return;
        }
        if (isQuiet(player)) {
            return;
        }

        List<SmileEntity> nearby = world.getEntitiesByClass(SmileEntity.class,
                player.getBoundingBox().expand(80.0), Entity::isAlive);
        if (nearby.size() >= SmileConfig.INSTANCE.maxEntities) {
            return;
        }

        // Long stretches with nothing at all are part of the design, not a failure.
        if (mind.attention < 0.22f) {
            return;
        }
        BlockPos pos = player.getBlockPos();
        if (!SmileSenses.isNightOrDeep(world, pos) && !SmileSenses.isSheltered(world, pos)) {
            return;
        }

        // Some of what happens is not a body at all.
        if (player.getRandom().nextInt(100) < 30) {
            ghost(world, player, mind);
            return;
        }

        float chance = SmileConfig.INSTANCE.spawnChancePercent * SmileConfig.INSTANCE.intensity;
        if (player.getRandom().nextFloat() * 100.0f > chance) {
            return;
        }
        spawnFor(player);
    }

    /** Something unusual that is not, as far as the player can prove, THE SMILE. */
    public static void ghost(ServerWorld world, ServerPlayerEntity player, @Nullable Mind mind) {
        SmileEvents.Kind kind = SmileEvents.roll(world, player, sightings(world, player),
                mind == null ? null : mind.places, world.getTime(), true);
        if (kind == null) {
            int roll = player.getRandom().nextInt(4);
            if (roll == 0) {
                SmileIllusions.footsteps(world, player, 3 + player.getRandom().nextInt(4));
            } else if (roll == 1) {
                SmileIllusions.whisper(world, player);
            } else if (roll == 2) {
                SmileIllusions.interfere(world, player);
            } else {
                SmileIllusions.distant(world, player);
            }
        }
        glitch(player, 2 + player.getRandom().nextInt(3));
        if (mind != null) {
            mind.attention = MathHelper.clamp(mind.attention + 0.05f, 0.0f, 1.0f);
        } else {
            Mind stored = mind(player);
            stored.attention = MathHelper.clamp(stored.attention + 0.05f, 0.0f, 1.0f);
        }
    }

    // ------------------------------------------------------------------ state

    /** Everything the world has learned about where this player goes. */
    public static SmilePlaces places(ServerPlayerEntity player) {
        return mind(player).places;
    }

    /** How much this player has already been watched, across all of them. */
    public static int sightings(ServerWorld world, ServerPlayerEntity player) {
        int best = 0;
        for (SmileEntity smile : world.getEntitiesByClass(SmileEntity.class,
                player.getBoundingBox().expand(96.0), Entity::isAlive)) {
            best = Math.max(best, smile.memory().sightings());
        }
        return best;
    }

    public static float attention(ServerPlayerEntity player) {
        return mind(player).attention;
    }

    public static float presence(ServerPlayerEntity player) {
        return mind(player).presence;
    }

    public static void setAttention(ServerPlayerEntity player, float value) {
        mind(player).attention = MathHelper.clamp(value, 0.0f, 1.0f);
    }

    public static boolean isQuiet(ServerPlayerEntity player) {
        MinecraftServer current = server;
        long now = current == null ? 0L : current.getTicks();
        return now < mind(player).quietUntil;
    }

    public static void quietFor(ServerPlayerEntity player, int minutes) {
        MinecraftServer current = server;
        long now = current == null ? 0L : current.getTicks();
        mind(player).quietUntil = now + minutes * 1200L;
    }

    public static void glitch(ServerPlayerEntity player, int ticks) {
        Mind mind = mind(player);
        mind.glitchTicks = Math.max(mind.glitchTicks, ticks);
    }

    public static void noteSighting(ServerPlayerEntity player, float amount) {
        Mind mind = mind(player);
        mind.attention = MathHelper.clamp(mind.attention + amount, 0.0f, 1.0f);
    }

    public static void noteAttack(ServerPlayerEntity player) {
        Mind mind = mind(player);
        mind.attention = MathHelper.clamp(mind.attention + 0.32f, 0.0f, 1.0f);
        glitch(player, 6);
    }

    public static void noteHunt(ServerPlayerEntity player) {
        Mind mind = mind(player);
        mind.attention = Math.min(1.0f, mind.attention + 0.0016f);
    }

    public static void noteGrab(ServerPlayerEntity player) {
        Mind mind = mind(player);
        mind.lastEncounter = server == null ? 0L : server.getTicks();
        mind.encounters++;
        mind.attention = MathHelper.clamp(mind.attention * 0.55f, 0.0f, 1.0f);
        quietFor(player, SmileConfig.INSTANCE.quietMinutesAfterEncounter);
        glitch(player, 20);
    }

    public static void noteEncounterEnd(ServerPlayerEntity player) {
        Mind mind = mind(player);
        mind.lastEncounter = server == null ? 0L : server.getTicks();
        mind.encounters++;
        mind.attention = MathHelper.clamp(mind.attention * 0.7f, 0.0f, 1.0f);
        quietFor(player, SmileConfig.INSTANCE.quietMinutesAfterEncounter);
    }

    public static void reset(ServerPlayerEntity player) {
        Mind mind = mind(player);
        mind.attention = 0.0f;
        mind.quietUntil = 0L;
        mind.glitchTicks = 0;
        mind.encounters = 0;
    }

    public static String describe(ServerPlayerEntity player) {
        Mind mind = mind(player);
        long now = server == null ? 0L : server.getTicks();
        return "attention " + Math.round(mind.attention * 100.0f) + "%, encounters " + mind.encounters
                + ", quiet " + Math.max(0L, (mind.quietUntil - now) / 20L) + "s, presence "
                + Math.round(mind.presence * 100.0f) + "%";
    }

    // ------------------------------------------------------------------ spawn

    /** Places one of them somewhere the player cannot see. */
    public static boolean spawnFor(ServerPlayerEntity player) {
        if (!(player.getEntityWorld() instanceof ServerWorld world)) {
            return false;
        }
        SmileEntity smile = ModEntities.SMILE.create(world);
        if (smile == null) {
            return false;
        }
        BlockPos spot = SmileSenses.findHiddenSpot(world, player, smile, 26.0, 42.0);
        if (spot == null) {
            spot = SmileSenses.findHiddenSpot(world, player, smile, 16.0, 28.0);
        }
        if (spot == null) {
            return false;
        }

        smile.refreshPositionAndAngles(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5,
                world.getRandom().nextFloat() * 360.0f, 0.0f);
        smile.brain().setFocus(player);
        smile.setSmileState(SmileState.OBSERVE);
        world.spawnEntity(smile);

        world.playSound(null, player.getX(), player.getY(), player.getZ(),
                ModSounds.OBSERVE_START, SoundCategory.AMBIENT,
                0.5f * SmileConfig.INSTANCE.volume, 0.95f);
        return true;
    }

    @Nullable
    public static SmileEntity nearestSmile(ServerWorld world, ServerPlayerEntity player, double range) {
        SmileEntity best = null;
        double bestDistance = range;
        for (SmileEntity smile : world.getEntitiesByClass(SmileEntity.class,
                player.getBoundingBox().expand(range), Entity::isAlive)) {
            double distance = Math.sqrt(smile.squaredDistanceTo(player));
            if (distance < bestDistance) {
                bestDistance = distance;
                best = smile;
            }
        }
        return best;
    }

    // ---------------------------------------------------------------- story

    /** The story state for one player, created on first use. */
    public static SmileStory story(ServerPlayerEntity player) {
        Mind mind = mind(player);
        if (mind.story == null) {
            mind.story = new SmileStory();
        }
        return mind.story;
    }

    /** White Smile is no longer asking. Its own brain takes it from here. */
    public static void markBetrayal(ServerPlayerEntity player) {
        if (!(player.getEntityWorld() instanceof ServerWorld world)) {
            return;
        }
        for (WhiteSmileEntity white : world.getEntitiesByClass(WhiteSmileEntity.class,
                player.getBoundingBox().expand(128.0), Entity::isAlive)) {
            white.setPhase(WhitePhase.HOSTILE);
            white.brain().setFocus(player);
        }
        SmileDialogueManager.blackSay(world, player, "TOO LATE.", 20);
        glitch(player, 20);
    }

    /** Removes both of them at an ending, without making it a battle. */
    public static void purge(ServerPlayerEntity player) {
        if (!(player.getEntityWorld() instanceof ServerWorld world)) {
            return;
        }
        for (SmileEntity smile : world.getEntitiesByClass(SmileEntity.class,
                player.getBoundingBox().expand(160.0), Entity::isAlive)) {
            smile.discard();
        }
        for (WhiteSmileEntity white : world.getEntitiesByClass(WhiteSmileEntity.class,
                player.getBoundingBox().expand(160.0), Entity::isAlive)) {
            white.discard();
        }
    }

    /** White Smile is never allowed to simply be absent for the whole chapter. */
    private static void maintainWhite(ServerWorld world, ServerPlayerEntity player,
                                      Mind mind, long now) {
        Chapter chapter = Chapter.byId((byte) mind.story.chapter);
        if (!chapter.atLeast(Chapter.WHITE_HELP) || chapter == Chapter.FINAL
                || chapter == Chapter.SECOND_SUMMONING) {
            return;
        }
        if (!world.getEntitiesByClass(WhiteSmileEntity.class,
                player.getBoundingBox().expand(96.0), Entity::isAlive).isEmpty()) {
            return;
        }
        if (now < mind.nextWhite) {
            return;
        }
        mind.nextWhite = now + 600 + player.getRandom().nextInt(600);

        WhiteSmileEntity white = ModEntities.WHITE_SMILE.create(world);
        if (white == null) {
            return;
        }
        boolean hostile = mind.story.betrayal;
        BlockPos spot = SmileSenses.findHiddenSpot(world, player, white,
                hostile ? 18.0 : 7.0, hostile ? 34.0 : 15.0);
        if (spot == null) {
            return;
        }
        double dx = player.getX() - (spot.getX() + 0.5);
        double dz = player.getZ() - (spot.getZ() + 0.5);
        float yaw = (float) (Math.atan2(dz, dx) * 180.0 / Math.PI) - 90.0f;
        white.refreshPositionAndAngles(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, yaw, 0.0f);
        white.brain().setFocus(player);
        white.setPhase(hostile ? WhitePhase.HOSTILE : WhitePhase.SPECTRAL);
        world.spawnEntity(white);
    }

    /** Black Smile begins leaving warnings once the second ritual is done. */
    private static void maybeWarning(ServerWorld world, ServerPlayerEntity player,
                                     Mind mind, long now) {
        Chapter chapter = Chapter.byId((byte) mind.story.chapter);
        if (!chapter.atLeast(Chapter.SECOND_SUMMONING) || chapter == Chapter.FINAL) {
            return;
        }
        if (now < mind.nextWarning || isQuiet(player)) {
            return;
        }
        mind.nextWarning = now + 600L + player.getRandom().nextInt(1200);
        if (player.getRandom().nextInt(100) < 55) {
            SmileEvents.force(world, player, SmileEvents.Kind.WARNING);
        }
    }

    private static float computePresence(ServerPlayerEntity player, ServerWorld world) {
        float presence = 0.0f;
        for (SmileEntity smile : world.getEntitiesByClass(SmileEntity.class,
                player.getBoundingBox().expand(64.0), Entity::isAlive)) {
            double distance = Math.sqrt(smile.squaredDistanceTo(player));
            float closeness = (float) Math.max(0.0, 1.0 - distance / 56.0);
            if (SmileSenses.isObservedBy(player, smile)) {
                closeness = Math.max(closeness, 0.65f + 0.35f * (float) Math.max(0.0, 1.0 - distance / 40.0));
            }
            presence = Math.max(presence, closeness);
        }
        presence = Math.max(presence, mind(player).attention * 0.35f);
        return MathHelper.clamp(presence, 0.0f, 1.0f);
    }

    private static Mind mind(ServerPlayerEntity player) {
        return MINDS.computeIfAbsent(player.getUuid(), id -> new Mind());
    }

    // ------------------------------------------------------------ persistence

    /** Force a save now; used by commands and the QA harness. */
    public static void saveNow() {
        MinecraftServer current = server;
        if (current != null) {
            save(current);
        }
    }

    /** Re-read the save file, exactly as a server restart would. */
    public static void reloadFromDisk() {
        MinecraftServer current = server;
        if (current != null) {
            load(current);
        }
    }

    private static Path statePath(MinecraftServer minecraftServer) {
        return minecraftServer.getSavePath(WorldSavePath.ROOT).resolve("thesmile_state.json");
    }

    private static void save(MinecraftServer minecraftServer) {
        try {
            State state = new State();
            for (Map.Entry<UUID, Mind> entry : MINDS.entrySet()) {
                Mind mind = entry.getValue();
                PlayerState stored = new PlayerState(entry.getKey().toString(), mind.attention,
                        mind.quietUntil, mind.lastEncounter, mind.encounters);
                stored.visits = mind.places.visitList();
                stored.mining = mind.places.miningList();
                stored.building = mind.places.buildingList();
                stored.story = mind.story;
                state.players.add(stored);
            }
            Path path = statePath(minecraftServer);
            Files.createDirectories(path.getParent());
            Files.writeString(path, GSON.toJson(state));
        } catch (Exception exception) {
            TheSmile.LOGGER.warn("[THE SMILE] Could not save director state.", exception);
        }
    }

    private static void load(MinecraftServer minecraftServer) {
        MINDS.clear();
        try {
            Path path = statePath(minecraftServer);
            if (!Files.exists(path)) {
                return;
            }
            State state = GSON.fromJson(Files.readString(path), State.class);
            if (state == null || state.players == null) {
                return;
            }
            for (PlayerState stored : state.players) {
                Mind mind = new Mind();
                mind.attention = stored.attention;
                mind.quietUntil = stored.quiet;
                mind.lastEncounter = stored.lastEncounter;
                mind.encounters = stored.encounters;
                mind.places.load(stored.visits, stored.mining, stored.building);
                mind.story = stored.story == null ? new SmileStory() : stored.story;
                MINDS.put(UUID.fromString(stored.id), mind);
            }
        } catch (Exception exception) {
            TheSmile.LOGGER.warn("[THE SMILE] Could not read director state.", exception);
        }
    }

    private static final class State {
        int version = 3;
        List<PlayerState> players = new ArrayList<>();
    }

    private static final class PlayerState {
        String id;
        float attention;
        long quiet;
        long lastEncounter;
        int encounters;
        /** Place memory: x, y, z, count per known place. */
        List<int[]> visits;
        List<int[]> mining;
        List<int[]> building;
        SmileStory story;

        PlayerState() {
        }

        PlayerState(String id, float attention, long quiet, long lastEncounter, int encounters) {
            this.id = id;
            this.attention = attention;
            this.quiet = quiet;
            this.lastEncounter = lastEncounter;
            this.encounters = encounters;
        }
    }
}
