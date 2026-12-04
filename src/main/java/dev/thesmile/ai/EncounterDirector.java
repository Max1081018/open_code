package dev.thesmile.ai;

import dev.thesmile.SmileConfig;
import dev.thesmile.entity.FaceState;
import dev.thesmile.entity.SmileBodyEntity;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.entity.WhitePhase;
import dev.thesmile.entity.WhiteSmileEntity;
import dev.thesmile.registry.ModEntities;
import dev.thesmile.registry.ModSounds;
import dev.thesmile.story.SmileStory;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CandleBlock;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.WallTorchBlock;
import net.minecraft.entity.Entity;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvent;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Decides what happens, and when.
 * <p>
 * Every few seconds it reads the player's situation ({@link Situation}): where
 * they are, how dark it is, whether they are underground, indoors, alone, hurt,
 * how long since the last encounter, which chapter they are in and how far the
 * horror has escalated. Tension builds while the conditions are right. When it
 * is high enough and enough time has passed, every {@link Encounter} scores
 * itself against the situation, recently used ones are penalised, and one is
 * picked by weight. If it cannot actually be staged (no window, no tunnel, no
 * door) the next one is tried. The history is saved in the story, so the
 * pacing survives a restart and nothing repeats back to back.
 */
public final class EncounterDirector {
    /** Everything an encounter needs to know about the player right now. */
    public record Situation(ServerWorld world, ServerPlayerEntity player, SmileStory story, Chapter chapter,
                            HorrorStage stage, boolean underground, boolean sheltered, boolean dark,
                            boolean night, boolean alone, float health, @Nullable BlockPos home,
                            double homeDistance, long now, Random random) {
        boolean nearHome() {
            return this.home != null && this.homeDistance < 18.0;
        }
    }

    public enum Encounter {
        /** A dark shape between the trees, watching. */
        SILHOUETTE_TREES(HorrorStage.UNCERTAINTY, 6000, 10),
        /** Something standing just inside a cave mouth, or deeper in the cave. */
        CAVE_WATCHER(HorrorStage.DISTANT, 6000, 9),
        /** A figure outside the window, looking in. */
        WINDOW_FIGURE(HorrorStage.DISTANT, 9000, 8),
        /** A door that was closed is open a crack. */
        DOOR_AJAR(HorrorStage.UNCERTAINTY, 4800, 8),
        /** Footsteps that walk up behind and stop. */
        FOOTSTEPS_BEHIND(HorrorStage.UNCERTAINTY, 3600, 10),
        /** Digging, somewhere in the rock. */
        DIGGING(HorrorStage.UNCERTAINTY, 4800, 8),
        /** Standing at the far end of the tunnel the player is looking down. */
        TUNNEL_END(HorrorStage.DISTANT, 7200, 9),
        /** A sign at a place the player knows. */
        SIGN_AT_PLACE(HorrorStage.ENVIRONMENT, 12000, 7),
        /** Their home is not quite as they left it. */
        HOME_CHANGED(HorrorStage.ENVIRONMENT, 24000, 6),
        /** White Smile, outside the house, at night. */
        WHITE_OUTSIDE(HorrorStage.ENVIRONMENT, 12000, 7),
        /** Black Smile steps into view to warn. */
        BLACK_WARNING(HorrorStage.WARNINGS, 6000, 9),
        /** Something following at a distance that is gone when approached. */
        VANISHING_FOLLOWER(HorrorStage.DISTANT, 7200, 9),
        /** A whisper with nothing behind it. */
        WHISPER(HorrorStage.UNCERTAINTY, 2400, 6);

        private final HorrorStage minimum;
        private final long cooldown;
        private final int weight;

        Encounter(HorrorStage minimum, long cooldown, int weight) {
            this.minimum = minimum;
            this.cooldown = cooldown;
            this.weight = weight;
        }

        public HorrorStage minimum() {
            return this.minimum;
        }

        public long cooldown() {
            return this.cooldown;
        }
    }

    private static String lastFailure = "";

    private EncounterDirector() {
    }

    public static String lastFailure() {
        return lastFailure;
    }

    // ------------------------------------------------------------- situation

    public static Situation read(ServerWorld world, ServerPlayerEntity player, SmileStory story) {
        BlockPos pos = player.getBlockPos();
        BlockPos home = SmileDirector.homeOf(player);
        double homeDistance = home == null ? Double.MAX_VALUE : Math.sqrt(home.getSquaredDistance(pos));
        return new Situation(world, player, story, Chapter.byId(story.chapter), HorrorStage.of(story),
                SmileSenses.isUnderground(world, pos), SmileSenses.isSheltered(world, pos),
                SmileSenses.isDark(world, pos), !world.isDay(), SmileSenses.isAlone(world, player, 48.0),
                player.getHealth() / Math.max(1.0f, player.getMaxHealth()), home, homeDistance,
                world.getTime(), world.getRandom());
    }

    /**
     * Raises or drains tension for one player; called once a second. Returns
     * true when an encounter should be attempted now.
     */
    public static boolean pace(Situation situation) {
        SmileStory story = situation.story();
        float gain = 0.0f;
        if (situation.dark()) {
            gain += 0.004f;
        }
        if (situation.night()) {
            gain += 0.004f;
        }
        if (situation.underground()) {
            gain += 0.004f;
        }
        if (situation.alone()) {
            gain += 0.002f;
        }
        gain *= 0.6f + 0.15f * situation.stage().level();
        float drain = situation.dark() || situation.night() ? 0.0f : 0.0015f;
        story.tension = MathHelper.clamp(story.tension + (gain - drain) * SmileConfig.INSTANCE.intensity,
                0.0f, 1.0f);

        // The quiet after something happened grows shorter as the story escalates.
        // Six minutes is the default quiet; the setting scales the whole curve.
        double quiet = SmileConfig.INSTANCE.quietMinutesAfterEncounter / 6.0;
        long gap = (long) (20L * 60L * Math.max(1.5, 5.0 - 0.45 * situation.stage().level()) * quiet
                / Math.max(0.25f, SmileConfig.INSTANCE.intensity));
        if (situation.chapter() == Chapter.FINAL && story.ending != 3) {
            gap *= 5L; // an epilogue, not a sequel
        }
        if (situation.now() - story.lastEncounterAt < gap) {
            return false;
        }
        float threshold = 0.6f - 0.03f * situation.stage().level();
        return story.tension >= threshold;
    }

    // ---------------------------------------------------------------- choose

    /** Scores every encounter; zero means it cannot happen right now. */
    public static Map<Encounter, Float> score(Situation s) {
        Map<Encounter, Float> scores = new EnumMap<>(Encounter.class);
        List<String> recent = s.story().recentEncounters;
        String last = recent.isEmpty() ? "" : recent.get(recent.size() - 1);
        for (Encounter encounter : Encounter.values()) {
            float score = applicable(encounter, s);
            if (score <= 0.0f) {
                continue;
            }
            Long at = s.story().encounterLast.get(encounter.name());
            if (at != null && s.now() - at < encounter.cooldown()) {
                continue;
            }
            if (encounter.name().equals(last)) {
                continue;
            }
            int uses = 0;
            for (String name : recent) {
                if (name.equals(encounter.name())) {
                    uses++;
                }
            }
            score *= (float) Math.pow(0.4, uses);
            // A hurt player gets warnings and distance, not things up close.
            if (s.health() < 0.4f && (encounter == Encounter.FOOTSTEPS_BEHIND || encounter == Encounter.WINDOW_FIGURE)) {
                score *= 0.3f;
            }
            if (s.health() < 0.4f && encounter == Encounter.BLACK_WARNING) {
                score *= 2.0f;
            }
            // Something real is coming for them and they have not seen it: that is
            // what the guardian is for.
            if (encounter == Encounter.BLACK_WARNING && PlayerModel.threat(s.world(), s.player()) != null) {
                score *= 4.0f;
            }
            scores.put(encounter, score * encounter.weight);
        }
        return scores;
    }

    private static float applicable(Encounter e, Situation s) {
        if (!s.stage().atLeast(e.minimum())) {
            return 0.0f;
        }
        boolean whiteExists = s.chapter().atLeast(Chapter.WHITE_HELP) && s.chapter() != Chapter.FINAL;
        return switch (e) {
            case SILHOUETTE_TREES -> !s.underground() && !s.sheltered() ? (s.night() ? 1.4f : 0.6f) : 0.0f;
            case CAVE_WATCHER -> s.underground() ? 1.3f : 0.0f;
            case WINDOW_FIGURE -> s.sheltered() && !s.underground() && s.night() ? 1.3f : 0.0f;
            case DOOR_AJAR -> s.sheltered() || s.nearHome() ? 1.0f : 0.0f;
            case FOOTSTEPS_BEHIND -> s.dark() || s.night() ? 1.0f : 0.3f;
            case DIGGING -> s.underground() ? 1.2f : 0.0f;
            case TUNNEL_END -> s.underground() ? 1.4f : 0.0f;
            case SIGN_AT_PLACE -> 0.8f;
            case HOME_CHANGED -> s.home() != null && s.homeDistance() > 48.0 ? 1.0f : 0.0f;
            case WHITE_OUTSIDE -> whiteExists && s.night() && s.sheltered() && !s.underground() ? 1.3f : 0.0f;
            case BLACK_WARNING -> s.chapter().atLeast(Chapter.RITUAL) && s.chapter() != Chapter.FINAL ? 1.0f : 0.0f;
            case VANISHING_FOLLOWER -> !s.sheltered() ? 1.0f : 0.3f;
            case WHISPER -> s.dark() ? 0.8f : 0.3f;
        };
    }

    /** Picks and stages one encounter. Returns what happened, or null if nothing could. */
    @Nullable
    public static Encounter run(Situation s) {
        Map<Encounter, Float> scores = score(s);
        List<Encounter> order = new ArrayList<>();
        Map<Encounter, Float> pool = new EnumMap<>(scores);
        while (!pool.isEmpty()) {
            float total = 0.0f;
            for (float value : pool.values()) {
                total += value;
            }
            float roll = s.random().nextFloat() * total;
            Encounter chosen = null;
            for (Map.Entry<Encounter, Float> entry : pool.entrySet()) {
                roll -= entry.getValue();
                if (roll <= 0.0f) {
                    chosen = entry.getKey();
                    break;
                }
            }
            if (chosen == null) {
                chosen = pool.keySet().iterator().next();
            }
            order.add(chosen);
            pool.remove(chosen);
        }
        for (Encounter encounter : order) {
            if (stage(encounter, s)) {
                s.story().noteEncounter(encounter.name(), s.now());
                s.story().tension *= 0.25f;
                return encounter;
            }
        }
        lastFailure = "nothing could be staged (" + scores.keySet() + ")";
        return null;
    }

    /** Forces one encounter, ignoring scores and cooldowns (commands and tests). */
    public static boolean force(Situation s, Encounter encounter) {
        boolean staged = stage(encounter, s);
        if (staged) {
            s.story().noteEncounter(encounter.name(), s.now());
        }
        return staged;
    }

    // ----------------------------------------------------------------- stage

    private static boolean stage(Encounter e, Situation s) {
        if (bodyNearby(s) && e != Encounter.DOOR_AJAR && e != Encounter.FOOTSTEPS_BEHIND
                && e != Encounter.DIGGING && e != Encounter.WHISPER && e != Encounter.SIGN_AT_PLACE
                && e != Encounter.HOME_CHANGED) {
            lastFailure = e + ": one of them is already here";
            return false;
        }
        boolean late = s.stage().atLeast(HorrorStage.BETRAYAL);
        return switch (e) {
            case SILHOUETTE_TREES -> silhouette(s);
            case CAVE_WATCHER -> watcherAt(s, SmileSenses.findVantage(s.world(), s.player(), null, 16.0, 30.0),
                    "no dark vantage in the cave");
            case WINDOW_FIGURE -> window(s);
            case DOOR_AJAR -> door(s);
            case FOOTSTEPS_BEHIND -> {
                SmileIllusions.footsteps(s.world(), s.player(), 4 + s.random().nextInt(4),
                        late ? ModSounds.WHITE_STEP : ModSounds.BLACK_STEP);
                yield true;
            }
            case DIGGING -> {
                Vec3d origin = s.player().getPos().add((s.random().nextDouble() - 0.5) * 24.0,
                        -3.0 - s.random().nextDouble() * 6.0, (s.random().nextDouble() - 0.5) * 24.0);
                for (int i = 0; i < 5; i++) {
                    SmileIllusions.soundAt(s.world(), origin, ModSounds.DIG_FAR, 0.6f,
                            0.9f + s.random().nextFloat() * 0.15f, 10 + i * 18 + s.random().nextInt(6));
                }
                yield true;
            }
            case TUNNEL_END -> watcherAt(s, SmileSenses.findAlongLook(s.world(), s.player(), 14.0, 36.0),
                    "not looking down a tunnel");
            case SIGN_AT_PLACE -> sign(s);
            case HOME_CHANGED -> homeChanged(s);
            case WHITE_OUTSIDE -> whiteOutside(s);
            case BLACK_WARNING -> warning(s);
            case VANISHING_FOLLOWER -> follower(s);
            case WHISPER -> {
                Vec3d pos = SmileSenses.behind(s.player(), 2.5, 0.0, s.random());
                SoundEvent sound = s.chapter().atLeast(Chapter.WHITE_HELP) ? ModSounds.WHITE_WHISPER : ModSounds.AMB_WHISPER;
                SmileIllusions.soundAt(s.world(), pos, sound, 0.55f, 0.95f, 6);
                yield true;
            }
        };
    }

    private static boolean bodyNearby(Situation s) {
        return !s.world().getEntitiesByClass(SmileBodyEntity.class, s.player().getBoundingBox().expand(64.0),
                entity -> entity.isAlive() && !entity.isLeaving()
                        && !(entity instanceof WhiteSmileEntity white && !white.brain().isVisitor()
                        && white.phase().stage() < WhitePhase.TURNING.stage())).isEmpty();
    }

    private static boolean silhouette(Situation s) {
        for (int attempt = 0; attempt < 6; attempt++) {
            BlockPos spot = SmileSenses.findVantage(s.world(), s.player(), null, 26.0, 46.0);
            if (spot != null && nearTrees(s.world(), spot)) {
                return watcherAt(s, spot, "");
            }
        }
        lastFailure = "SILHOUETTE_TREES: no vantage among trees";
        return false;
    }

    private static boolean nearTrees(ServerWorld world, BlockPos spot) {
        for (BlockPos pos : BlockPos.iterate(spot.add(-3, 0, -3), spot.add(3, 4, 3))) {
            BlockState state = world.getBlockState(pos);
            if (state.isIn(BlockTags.LOGS) || state.isIn(BlockTags.LEAVES)) {
                return true;
            }
        }
        return false;
    }

    /** Black Smile, standing somewhere, watching. */
    private static boolean watcherAt(Situation s, @Nullable BlockPos spot, String failure) {
        if (spot == null) {
            lastFailure = failure;
            return false;
        }
        SmileEntity black = spawnBlack(s, spot);
        if (black == null) {
            return false;
        }
        black.brain().setMode(BlackBrain.Mode.WATCH);
        black.setFace(s.random().nextInt(5) == 0 ? FaceState.BLINK : FaceState.RED);
        black.vanishAfter(20 * 45);
        return true;
    }

    private static boolean window(Situation s) {
        ServerWorld world = s.world();
        ServerPlayerEntity player = s.player();
        for (BlockPos pos : BlockPos.iterateOutwards(player.getBlockPos(), 9, 3, 9)) {
            BlockState state = world.getBlockState(pos);
            if (!state.isIn(BlockTags.IMPERMEABLE) && !(state.getBlock() instanceof net.minecraft.block.PaneBlock)) {
                continue;
            }
            Vec3d glass = Vec3d.ofCenter(pos);
            Vec3d out = glass.subtract(player.getEyePos()).multiply(1.0, 0.0, 1.0);
            if (out.lengthSquared() < 1.0) {
                continue;
            }
            Vec3d beyond = glass.add(out.normalize().multiply(2.2));
            BlockPos feet = SmileSenses.floorAt(world, MathHelper.floor(beyond.x), MathHelper.floor(beyond.z),
                    pos.getY() - 1, false);
            if (feet == null || Math.abs(feet.getY() - (pos.getY() - 1)) > 2) {
                continue;
            }
            boolean white = s.chapter().atLeast(Chapter.WHITE_HELP) && s.random().nextBoolean();
            SmileBodyEntity body = white ? spawnWhiteVisitor(s, feet) : spawnBlack(s, feet);
            if (body == null) {
                return false;
            }
            if (body instanceof SmileEntity black) {
                black.brain().setMode(BlackBrain.Mode.WATCH);
                black.brain().setFeintAllowed(false);
            }
            body.faceTowards(player.getEyePos());
            body.vanishAfter(20 * 30);
            return true;
        }
        lastFailure = "WINDOW_FIGURE: no window nearby";
        return false;
    }

    private static boolean door(Situation s) {
        ServerWorld world = s.world();
        // Around the player; and around the home they are standing near, whose
        // remembered height is only known to within a few blocks.
        BlockPos center = s.player().getBlockPos();
        int height = 4;
        if (s.nearHome() && s.home() != null) {
            center = s.home();
            height = 8;
        }
        for (BlockPos pos : BlockPos.iterateOutwards(center, 14, height, 14)) {
            BlockState state = world.getBlockState(pos);
            if (!(state.getBlock() instanceof DoorBlock door) || door.isOpen(state)
                    || state.get(Properties.DOUBLE_BLOCK_HALF) != net.minecraft.block.enums.DoubleBlockHalf.LOWER) {
                continue;
            }
            Vec3d at = Vec3d.ofCenter(pos);
            if (SmileSenses.inViewCone(s.player(), at, 0.5) && SmileSenses.clearLine(world, s.player().getEyePos(), at, null)) {
                continue; // it never happens while the player is watching
            }
            if (SmileTraces.openDoor(world, pos.toImmutable(), 20L * 60L * 3L)) {
                SmileIllusions.soundAt(world, at, ModSounds.DOOR_CREAK, 0.6f, 0.9f, 1);
                return true;
            }
        }
        lastFailure = "DOOR_AJAR: no closed door out of sight";
        return false;
    }

    private static boolean sign(Situation s) {
        SmilePlaces places = SmileDirector.places(s.player());
        BlockPos place = places.predict();
        if (place == null) {
            place = s.home();
        }
        String message;
        if (s.stage().atLeast(HorrorStage.WARNINGS) && s.random().nextInt(3) == 0) {
            message = SmileSigns.BLACK_LINES.get(s.random().nextInt(SmileSigns.BLACK_LINES.size()));
        } else {
            int reach = Math.min(SmileSigns.WHITE_LINES.size(), 3 + s.stage().level());
            message = SmileSigns.WHITE_LINES.get(s.random().nextInt(reach));
        }
        if (place != null && Math.sqrt(place.getSquaredDistance(s.player().getBlockPos())) > 24.0) {
            BlockPos center = SmileSenses.floorAt(s.world(), place.getX() + 8, place.getZ() + 8, place.getY() + 2,
                    true);
            if (center != null && SmileSigns.placeAtPlace(s.world(), center, Vec3d.ofCenter(center.south(3)),
                    s.random(), message) != null) {
                return true;
            }
        }
        // No known place far enough away: somewhere near, out of sight.
        return SmileSigns.placeHidden(s.world(), s.player(), s.random(), 14, message) != null;
    }

    /** Torches burning red, a candle on the floor. All of it goes back the way it was. */
    private static boolean homeChanged(Situation s) {
        BlockPos home = s.home();
        if (home == null) {
            return false;
        }
        ServerWorld world = s.world();
        if (!world.isChunkLoaded(home.getX() >> 4, home.getZ() >> 4)) {
            lastFailure = "HOME_CHANGED: home is not loaded";
            return false;
        }
        long duration = 20L * 60L * 15L;
        int changed = 0;
        for (BlockPos pos : BlockPos.iterateOutwards(home, 10, 4, 10)) {
            if (changed >= 4) {
                break;
            }
            BlockState state = world.getBlockState(pos);
            BlockState replacement = null;
            if (state.isOf(Blocks.TORCH)) {
                replacement = Blocks.REDSTONE_TORCH.getDefaultState();
            } else if (state.isOf(Blocks.WALL_TORCH)) {
                replacement = Blocks.REDSTONE_WALL_TORCH.getDefaultState()
                        .with(WallTorchBlock.FACING, state.get(WallTorchBlock.FACING));
            }
            if (replacement != null && SmileTraces.place(world, pos.toImmutable(), replacement, duration)) {
                changed++;
            }
        }
        for (BlockPos pos : BlockPos.iterateOutwards(home, 4, 2, 4)) {
            if (SmileSigns.fits(world, pos) && SmileTraces.place(world, pos.toImmutable(),
                    Blocks.BLACK_CANDLE.getDefaultState().with(CandleBlock.CANDLES, 3).with(CandleBlock.LIT, true),
                    duration)) {
                changed++;
                break;
            }
        }
        if (changed == 0) {
            lastFailure = "HOME_CHANGED: nothing at home that could change";
        }
        return changed > 0;
    }

    private static boolean whiteOutside(Situation s) {
        BlockPos spot = SmileSenses.findVantage(s.world(), s.player(), null, 9.0, 18.0);
        if (spot == null) {
            lastFailure = "WHITE_OUTSIDE: no spot with a line of sight";
            return false;
        }
        WhiteSmileEntity white = spawnWhiteVisitor(s, spot);
        if (white == null) {
            return false;
        }
        white.faceTowards(s.player().getEyePos());
        white.vanishAfter(20 * 40);
        return true;
    }

    private static boolean warning(Situation s) {
        BlockPos spot = SmileSenses.findHiddenSpot(s.world(), s.player(), null, 12.0, 20.0);
        if (spot == null) {
            spot = SmileSenses.findVantage(s.world(), s.player(), null, 12.0, 20.0);
        }
        if (spot == null) {
            lastFailure = "BLACK_WARNING: nowhere to step out from";
            return false;
        }
        SmileEntity black = spawnBlack(s, spot);
        if (black == null) {
            return false;
        }
        black.brain().warn(BlackBrain.chooseWord(s.world(), s.player(), s.story()));
        return true;
    }

    private static boolean follower(Situation s) {
        BlockPos spot = SmileSenses.findHiddenSpot(s.world(), s.player(), null, 20.0, 30.0);
        if (spot == null) {
            lastFailure = "VANISHING_FOLLOWER: no hidden spot behind";
            return false;
        }
        if (s.stage().atLeast(HorrorStage.STALKING)) {
            WhiteSmileEntity white = spawnWhite(s, spot, WhitePhase.HOSTILE);
            if (white != null) {
                white.vanishAfter(20 * 90);
            }
            return white != null;
        }
        SmileEntity black = spawnBlack(s, spot);
        if (black == null) {
            return false;
        }
        black.brain().setMode(BlackBrain.Mode.SHADOW);
        black.vanishAfter(20 * 90);
        return true;
    }

    // --------------------------------------------------------------- spawning

    @Nullable
    public static SmileEntity spawnBlack(Situation s, BlockPos spot) {
        return spawnBlack(s.world(), s.player(), spot);
    }

    @Nullable
    public static SmileEntity spawnBlack(ServerWorld world, ServerPlayerEntity player, BlockPos spot) {
        SmileEntity black = ModEntities.SMILE.create(world);
        if (black == null) {
            return null;
        }
        black.refreshPositionAndAngles(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, 0.0f, 0.0f);
        black.faceTowards(player.getPos());
        black.brain().setFocus(player);
        world.spawnEntity(black);
        black.arrive();
        return black;
    }

    @Nullable
    private static WhiteSmileEntity spawnWhiteVisitor(Situation s, BlockPos spot) {
        WhitePhase phase = SmileDirector.whitePhaseFor(s.story());
        WhiteSmileEntity white = spawnWhite(s, spot, phase);
        if (white != null) {
            white.brain().setVisitor(true);
        }
        return white;
    }

    @Nullable
    public static WhiteSmileEntity spawnWhite(Situation s, BlockPos spot, WhitePhase phase) {
        return spawnWhite(s.world(), s.player(), spot, phase);
    }

    @Nullable
    public static WhiteSmileEntity spawnWhite(ServerWorld world, ServerPlayerEntity player, BlockPos spot,
                                              WhitePhase phase) {
        WhiteSmileEntity white = ModEntities.WHITE_SMILE.create(world);
        if (white == null) {
            return null;
        }
        white.refreshPositionAndAngles(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, 0.0f, 0.0f);
        white.faceTowards(player.getPos());
        white.setPhase(phase);
        white.setMaterialized(phase == WhitePhase.SPECTRAL
                ? 0.15f + 0.22f * SmileDirector.story(player).whiteHelps : 1.0f);
        white.brain().setFocus(player);
        world.spawnEntity(white);
        white.arrive();
        return white;
    }

    /** How many of them stand within a range: used by tests to check for spam. */
    public static int bodiesNear(ServerWorld world, ServerPlayerEntity player, double range) {
        return world.getEntitiesByClass(SmileBodyEntity.class, player.getBoundingBox().expand(range),
                Entity::isAlive).size();
    }
}
