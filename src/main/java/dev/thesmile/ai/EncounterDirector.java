package dev.thesmile.ai;

import net.minecraft.util.hit.HitResult;
import net.minecraft.world.RaycastContext;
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
 * how long since the last encounter, how many days they have lived here and
 * how far the horror has escalated. Tension builds while the conditions are
 * right. When it is high enough and enough time has passed, every {@link Encounter} scores
 * itself against the situation, recently used ones are penalised, and one is
 * picked by weight. If it cannot actually be staged (no window, no tunnel, no
 * door) the next one is tried. The history is saved in the story, so the
 * pacing survives a restart and nothing repeats back to back.
 * <p>
 * Pacing has a floor and a ceiling: never two things inside the minimum gap
 * for the stage (so it never spams), and once the maximum gap has passed with
 * the player in the dark, something small happens even if tension is low (so
 * it never goes quiet for too long). Daylight on the surface is quiet.
 */
public final class EncounterDirector {
    /** Everything an encounter needs to know about the player right now. */
    public record Situation(ServerWorld world, ServerPlayerEntity player, SmileStory story,
                            HorrorStage stage, boolean underground, boolean sheltered, boolean dark,
                            boolean night, boolean alone, float health, @Nullable BlockPos home,
                            double homeDistance, long now, Random random) {
        boolean nearHome() {
            return this.home != null && this.homeDistance < 18.0;
        }

        /** The white one is in the world for this player. */
        boolean whiteHere() {
            return this.story.whiteArrived;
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
        /** White Smile, outside the house, at night. Only once it has arrived. */
        WHITE_OUTSIDE(HorrorStage.ARRIVAL, 12000, 7),
        /** Black Smile steps into view to warn. */
        BLACK_WARNING(HorrorStage.WARNINGS, 6000, 9),
        /** Something following at a distance that is gone when approached. */
        VANISHING_FOLLOWER(HorrorStage.DISTANT, 7200, 9),
        /** Slow breathing, right behind. Nothing there. */
        BREATH_BEHIND(HorrorStage.DISTANT, 4800, 6),
        /** Three knocks on the nearest wall or door. */
        KNOCKING(HorrorStage.ENVIRONMENT, 7200, 7),
        /** A head leaning out from behind a tree or a wall, that ducks back when looked at. */
        PEEK(HorrorStage.DISTANT, 6000, 9),
        /** Far away, something moves exactly as you move, reflected. */
        MIRROR(HorrorStage.ENVIRONMENT, 9000, 7),
        /** Turn round: it is right behind you, closer than anything should be. */
        BEHIND_YOU(HorrorStage.WARNINGS, 14400, 6),
        /** The torches near the player go out, one after another. They come back. */
        LIGHTS_OUT(HorrorStage.CLOSER, 18000, 6),
        /** Footsteps behind them that copy theirs, on the same ground. They stop, it takes one more step. */
        ECHO_STEPS(HorrorStage.UNCERTAINTY, 7200, 9),
        /** The animals all stop and look at the same place behind them. Look there and they look at you. */
        ANIMALS_STARE(HorrorStage.DISTANT, 9600, 8),
        /** A chest opens by itself behind their back, and shuts the moment they look. */
        CHEST_LID(HorrorStage.ENVIRONMENT, 14400, 7),
        /** Walking home at night: one of them is already standing at the door. */
        AT_THE_DOOR(HorrorStage.DISTANT, 24000, 8);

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
        return new Situation(world, player, story, HorrorStage.of(story),
                SmileSenses.isUnderground(world, pos), SmileSenses.isSheltered(world, pos),
                // The game calls it never day in the Nether and the End; that is not night either.
                SmileSenses.isDark(world, pos), world.getDimension().hasSkyLight() && !world.isDay(),
                SmileSenses.isAlone(world, player, 48.0),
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

        long gap = minGap(situation);
        if (RedNight.active(situation.world(), situation.player(), story)) {
            gap /= 2L; // a red night is closer
            story.tension = MathHelper.clamp(story.tension + 0.004f, 0.0f, 1.0f);
        }
        long since = situation.now() - story.lastEncounterAt;
        if (since < gap) {
            return false;
        }
        // Back turned, head in a chest: if it was nearly time anyway, it is time now.
        if (inContainer(situation.player()) && situation.stage().atLeast(HorrorStage.WARNINGS)
                && story.tension >= 0.5f * (0.6f - 0.03f * situation.stage().level())) {
            return true;
        }
        // Too long without anything, and it is dark: something small, now.
        if (since > maxGap(situation) && (situation.dark() || situation.night())) {
            return true;
        }
        float threshold = 0.6f - 0.03f * situation.stage().level();
        return story.tension >= threshold;
    }

    /**
     * The shortest quiet after something happened. It shrinks as the days go
     * by (about eight minutes at the start, under three at the end), and is
     * doubled in daylight above ground. The config's quiet setting scales it.
     */
    public static long minGap(Situation s) {
        double quiet = SmileConfig.INSTANCE.quietMinutesAfterEncounter / 6.0;
        double minutes = Math.max(2.5, 8.0 - 0.7 * s.stage().level());
        if (!s.night() && !s.underground()) {
            minutes *= 2.0;
        }
        return (long) (20L * 60L * minutes * quiet / Math.max(0.25f, SmileConfig.INSTANCE.intensity));
    }

    /** The longest it stays quiet in the dark before it does something anyway. */
    public static long maxGap(Situation s) {
        double minutes = Math.max(6.0, 20.0 - 1.6 * s.stage().level());
        return (long) (20L * 60L * minutes / Math.max(0.25f, SmileConfig.INSTANCE.intensity));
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
            score *= timing(encounter, s);
            // What has worked on this player before, they get more of.
            score *= 0.7f + 0.6f * s.story().reaction(encounter.name());
            scores.put(encounter, score * encounter.weight);
        }
        return scores;
    }

    /** Things that happen behind the player's back. */
    static boolean fromBehind(Encounter e) {
        return e == Encounter.FOOTSTEPS_BEHIND || e == Encounter.BREATH_BEHIND || e == Encounter.BEHIND_YOU
                || e == Encounter.ECHO_STEPS || e == Encounter.CHEST_LID;
    }

    /** Things that happen where the player is looking. */
    static boolean inFront(Encounter e) {
        return e == Encounter.PEEK || e == Encounter.MIRROR || e == Encounter.SILHOUETTE_TREES
                || e == Encounter.TUNNEL_END || e == Encounter.ANIMALS_STARE || e == Encounter.AT_THE_DOOR;
    }

    /**
     * Picks its moment the way a person would. Someone who keeps spinning round
     * to check behind them gets things in front of them instead, where they are
     * already looking; someone who never checks gets them from behind. Someone
     * with a chest open, head down in it, has their back to the room.
     */
    static float timing(Encounter e, Situation s) {
        return timing(e, PlayerModel.of(s.player()).paranoia(), inContainer(s.player()));
    }

    static float timing(Encounter e, float paranoia, boolean inContainer) {
        float factor = 1.0f;
        if (fromBehind(e)) {
            factor *= paranoia >= 3.0f ? 0.5f : paranoia < 1.0f ? 1.3f : 1.0f;
        } else if (inFront(e)) {
            factor *= paranoia >= 3.0f ? 1.6f : 1.0f;
        }
        if (inContainer) {
            factor *= e == Encounter.BEHIND_YOU ? 4.0f : e == Encounter.KNOCKING || e == Encounter.BREATH_BEHIND
                    ? 1.5f : 0.6f;
        }
        return factor;
    }

    /** In a chest, a furnace, a crafting table: their eyes are on the screen. */
    static boolean inContainer(ServerPlayerEntity player) {
        return player.currentScreenHandler != player.playerScreenHandler;
    }

    private static float applicable(Encounter e, Situation s) {
        if (!s.stage().atLeast(e.minimum())) {
            return 0.0f;
        }
        boolean whiteExists = s.whiteHere();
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
            // It warns more before the white one comes, and when the player is in trouble.
            case BLACK_WARNING -> !whiteExists && s.stage().atLeast(HorrorStage.WARNINGS) ? 1.4f : 1.0f;
            case VANISHING_FOLLOWER -> !s.sheltered() ? 1.0f : 0.3f;
            case BREATH_BEHIND -> s.dark() ? 0.9f : 0.2f;
            case KNOCKING -> s.sheltered() && !s.underground() ? (s.night() ? 1.3f : 0.4f) : 0.0f;
            case PEEK -> s.underground() ? 1.1f : s.night() ? 1.2f : 0.6f;
            case MIRROR -> !s.underground() && !s.sheltered() ? (s.night() ? 1.1f : 0.7f) : 0.0f;
            case BEHIND_YOU -> s.dark() && s.health() > 0.4f ? 1.0f : 0.0f;
            case LIGHTS_OUT -> whiteExists && s.night() && (s.sheltered() || s.nearHome()) ? 1.2f : 0.0f;
            case ECHO_STEPS -> !PlayerModel.of(s.player()).moving() || inContainer(s.player()) ? 0.0f
                    : s.dark() || s.night() ? 1.3f : 0.35f;
            case ANIMALS_STARE -> !s.underground() && SmileTricks.starers(s.world(), s.player()).size() >= 2
                    ? (s.night() ? 1.4f : 0.9f) : 0.0f;
            case CHEST_LID -> (s.sheltered() || s.nearHome()) && !inContainer(s.player()) ? 1.1f : 0.0f;
            case AT_THE_DOOR -> s.night() && headingHome(s) ? 1.8f : 0.0f;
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

    /** Forces one encounter, ignoring scores and cooldowns (tests). */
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
                && e != Encounter.DIGGING && e != Encounter.BREATH_BEHIND && e != Encounter.KNOCKING
                && e != Encounter.SIGN_AT_PLACE && e != Encounter.HOME_CHANGED && e != Encounter.LIGHTS_OUT
                && e != Encounter.ECHO_STEPS && e != Encounter.ANIMALS_STARE && e != Encounter.CHEST_LID) {
            lastFailure = e + ": one of them is already here";
            return false;
        }
        boolean late = s.whiteHere() && s.stage().atLeast(HorrorStage.CLOSER);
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
            case DIGGING -> digging(s);
            case TUNNEL_END -> watcherAt(s, SmileSenses.findAlongLook(s.world(), s.player(), 14.0, 36.0),
                    "not looking down a tunnel");
            case SIGN_AT_PLACE -> sign(s);
            case HOME_CHANGED -> homeChanged(s);
            case WHITE_OUTSIDE -> whiteOutside(s);
            case BLACK_WARNING -> warning(s);
            case VANISHING_FOLLOWER -> follower(s);
            case BREATH_BEHIND -> {
                Vec3d pos = SmileSenses.behind(s.player(), 1.6, 0.0, s.random());
                SoundEvent sound = late ? ModSounds.WHITE_BREATH : ModSounds.BLACK_BREATH;
                SmileIllusions.soundAt(s.world(), pos, sound, 0.6f, 0.95f, 6);
                yield true;
            }
            case KNOCKING -> knocking(s);
            case PEEK -> peek(s);
            case MIRROR -> mirror(s);
            case BEHIND_YOU -> behindYou(s);
            case LIGHTS_OUT -> lightsOut(s);
            case ECHO_STEPS -> {
                boolean started = SmileTricks.echo(s.world(), s.player(), late);
                if (!started) {
                    lastFailure = "ECHO_STEPS: something else is already going on";
                }
                yield started;
            }
            case ANIMALS_STARE -> {
                boolean started = SmileTricks.stare(s.world(), s.player());
                if (!started) {
                    lastFailure = "ANIMALS_STARE: not two animals near, one of them in sight";
                }
                yield started;
            }
            case CHEST_LID -> {
                BlockPos remembered = s.story().hasChest
                        ? new BlockPos(s.story().chestX, s.story().chestY, s.story().chestZ) : null;
                boolean started = SmileTricks.lid(s.world(), s.player(), remembered);
                if (!started) {
                    lastFailure = "CHEST_LID: no closed chest near";
                }
                yield started;
            }
            case AT_THE_DOOR -> atTheDoor(s);
        };
    }

    /**
     * Digging in the rock nearby. If they have been mining, it is the sound of
     * the block they were breaking, at their pace, and each block it breaks is
     * one block nearer to them.
     */
    private static boolean digging(Situation s) {
        ServerWorld world = s.world();
        BlockState mined = PlayerModel.of(s.player()).minedRecently(s.now());
        double angle = s.random().nextDouble() * Math.PI * 2.0;
        Vec3d direction = new Vec3d(Math.cos(angle), 0.0, Math.sin(angle));
        Vec3d start = s.player().getPos().add(direction.multiply(9.0 + s.random().nextDouble() * 3.0))
                .add(0.0, (s.random().nextDouble() - 0.3) * 4.0, 0.0);
        if (mined == null || mined.isAir()) {
            for (int i = 0; i < 5; i++) {
                SmileIllusions.soundAt(world, start, ModSounds.DIG_FAR, 0.6f,
                        0.9f + s.random().nextFloat() * 0.15f, 10 + i * 18 + s.random().nextInt(6));
            }
            return true;
        }
        net.minecraft.sound.BlockSoundGroup group = mined.getSoundGroup();
        int blocks = 3 + s.random().nextInt(2);
        int delay = 10;
        for (int b = 0; b < blocks; b++) {
            Vec3d at = start.subtract(direction.multiply(b * 1.0));
            int hits = 4 + s.random().nextInt(3);
            for (int h = 0; h < hits; h++) {
                SmileIllusions.soundAt(world, at, group.getHitSound(), 0.45f, group.getPitch() * 0.5f, delay,
                        net.minecraft.sound.SoundCategory.BLOCKS);
                delay += 4 + s.random().nextInt(2);
            }
            SmileIllusions.soundAt(world, at, group.getBreakSound(), 0.7f, group.getPitch() * 0.8f, delay,
                    net.minecraft.sound.SoundCategory.BLOCKS);
            delay += 18 + s.random().nextInt(14);
        }
        return true;
    }

    /** They are out at night, walking towards home, and not far now. */
    static boolean headingHome(Situation s) {
        if (s.home() == null || s.homeDistance() < 24.0 || s.homeDistance() > 80.0 || s.underground()) {
            return false;
        }
        PlayerModel model = PlayerModel.of(s.player());
        if (!model.moving()) {
            return false;
        }
        Vec3d velocity = model.velocity().normalize();
        Vec3d toHome = Vec3d.ofCenter(s.home()).subtract(s.player().getPos()).multiply(1.0, 0.0, 1.0).normalize();
        return velocity.dotProduct(toHome) > 0.8;
    }

    /**
     * Walking home in the dark, they see it before they get there: standing at
     * their door, facing them, waiting. Gone by the time they arrive.
     */
    private static boolean atTheDoor(Situation s) {
        BlockPos home = s.home();
        if (home == null || !headingHome(s)) {
            lastFailure = "AT_THE_DOOR: not on the way home";
            return false;
        }
        ServerWorld world = s.world();
        if (!SmileSenses.areaLoaded(world, home, 10)) {
            lastFailure = "AT_THE_DOOR: home is not loaded";
            return false;
        }
        BlockPos spot = null;
        for (BlockPos pos : BlockPos.iterateOutwards(home, 10, 4, 10)) {
            BlockState state = world.getBlockState(pos);
            if (!(state.getBlock() instanceof DoorBlock)
                    || state.get(Properties.DOUBLE_BLOCK_HALF) != net.minecraft.block.enums.DoubleBlockHalf.LOWER) {
                continue;
            }
            // Just outside it: of the two sides of the door, the one nearer the player.
            net.minecraft.util.math.Direction facing = state.get(DoorBlock.FACING);
            BlockPos a = pos.offset(facing);
            BlockPos b = pos.offset(facing.getOpposite());
            BlockPos outside = a.getSquaredDistance(s.player().getBlockPos()) < b.getSquaredDistance(s.player().getBlockPos())
                    ? a : b;
            if (SmileSenses.isStandable(world, outside)) {
                spot = outside.toImmutable();
                break;
            }
        }
        if (spot == null) {
            BlockPos floor = SmileSenses.floorAt(world, home.getX(), home.getZ(), home.getY() + 2, false);
            if (floor != null && SmileSenses.isStandable(world, floor)) {
                spot = floor;
            }
        }
        if (spot == null || !world.isChunkLoaded(spot.getX() >> 4, spot.getZ() >> 4)) {
            lastFailure = "AT_THE_DOOR: nowhere to stand at home";
            return false;
        }
        boolean white = s.whiteHere() && s.random().nextInt(3) > 0;
        SmileBodyEntity body = white ? spawnWhiteVisitor(s, spot) : spawnBlack(s, spot);
        if (body == null) {
            return false;
        }
        if (body instanceof SmileEntity black) {
            black.brain().setMode(BlackBrain.Mode.WATCH);
            black.brain().setFeintAllowed(false);
            black.setFace(FaceState.RED);
        }
        body.faceTowards(s.player().getEyePos());
        body.vanishAfter(20 * 60);
        return true;
    }

    /**
     * Finds something solid and two blocks tall in front of the player (a trunk,
     * a wall corner), stands just behind it, and leans out past the edge that
     * the player can see round.
     */
    @Nullable
    static Vec3d peekSpot(ServerWorld world, ServerPlayerEntity player, Random random) {
        Vec3d eye = player.getEyePos();
        Vec3d look = player.getRotationVec(1.0f).multiply(1.0, 0.0, 1.0);
        if (look.lengthSquared() < 1.0e-4) {
            return null;
        }
        look = look.normalize();
        double baseYaw = Math.atan2(look.z, look.x);
        // Sweep the view cone (60 degrees, 8 to 22 blocks), starting somewhere random.
        int angles = 21;
        int distances = 15;
        int start = random.nextInt(angles * distances);
        for (int k = 0; k < angles * distances; k++) {
            int cell = (start + k) % (angles * distances);
            double yaw = baseYaw + Math.toRadians(-30.0 + 3.0 * (cell % angles));
            double d = 8.0 + cell / angles;
            Vec3d dir = new Vec3d(Math.cos(yaw), 0.0, Math.sin(yaw));
            Vec3d at = player.getPos().add(dir.multiply(d));
            Vec3d past = at.add(dir);
            BlockPos behind = SmileSenses.floorAt(world, MathHelper.floor(past.x), MathHelper.floor(past.z),
                    player.getBlockY(), SmileSenses.searchBelow(world, player));
            if (behind == null || Math.abs(behind.getY() - player.getBlockY()) > 4) {
                continue;
            }
            // The cover, between them: solid at body and head height.
            BlockPos floor = new BlockPos(MathHelper.floor(at.x), behind.getY(), MathHelper.floor(at.z));
            if (floor.equals(behind) || !world.getBlockState(floor).isSolidBlock(world, floor)
                    || !world.getBlockState(floor.up()).isSolidBlock(world, floor.up())) {
                continue;
            }
            // Lean out past whichever side is open.
            Vec3d side = new Vec3d(-dir.z, 0.0, dir.x);
            for (int sign : random.nextBoolean() ? new int[]{1, -1} : new int[]{-1, 1}) {
                BlockPos edge = BlockPos.ofFloored(Vec3d.ofBottomCenter(floor).add(side.multiply(sign)));
                // The side it leans out on has to be open at body and head height.
                if (!SmileSenses.isOpen(world, edge) || !SmileSenses.isOpen(world, edge.up())) {
                    continue;
                }
                // Lean only as far as needed for the head to clear the edge.
                for (double lean : new double[]{0.6, 0.85, 1.05}) {
                    Vec3d stand = Vec3d.ofBottomCenter(behind).add(side.multiply(sign * lean));
                    Vec3d head = stand.add(0.0, 1.6, 0.0);
                    if (world.raycast(new RaycastContext(eye, head, RaycastContext.ShapeType.COLLIDER,
                            RaycastContext.FluidHandling.NONE, player)).getType() == HitResult.Type.MISS) {
                        return stand;
                    }
                }
            }
        }
        return null;
    }

    private static boolean peek(Situation s) {
        Vec3d stand = peekSpot(s.world(), s.player(), s.random());
        if (stand == null) {
            lastFailure = "PEEK: nothing to hide behind in front of them";
            return false;
        }
        SmileEntity black = spawnBlack(s, BlockPos.ofFloored(stand));
        if (black == null) {
            return false;
        }
        black.refreshPositionAndAngles(stand.x, stand.y, stand.z, black.getYaw(), 0.0f);
        black.faceTowards(s.player().getEyePos());
        black.brain().setMode(BlackBrain.Mode.PEEK);
        black.setFace(FaceState.RED);
        black.vanishAfter(20 * 40);
        return true;
    }

    /** Open ground the player is looking at, far off, with a clear line to it. */
    @Nullable
    static BlockPos inView(ServerWorld world, ServerPlayerEntity player, Random random, double min, double max) {
        Vec3d look = player.getRotationVec(1.0f).multiply(1.0, 0.0, 1.0);
        if (look.lengthSquared() < 1.0e-4) {
            return null;
        }
        double baseYaw = Math.atan2(look.z, look.x);
        for (int attempt = 0; attempt < 30; attempt++) {
            double yaw = baseYaw + Math.toRadians((random.nextDouble() - 0.5) * 40.0);
            double d = min + random.nextDouble() * (max - min);
            Vec3d at = player.getPos().add(Math.cos(yaw) * d, 0.0, Math.sin(yaw) * d);
            BlockPos feet = SmileSenses.floorAt(world, MathHelper.floor(at.x), MathHelper.floor(at.z),
                    player.getBlockY(), false);
            if (feet == null || Math.abs(feet.getY() - player.getBlockY()) > 8) {
                continue;
            }
            Vec3d head = Vec3d.ofBottomCenter(feet).add(0.0, 1.6, 0.0);
            if (world.raycast(new RaycastContext(player.getEyePos(), head, RaycastContext.ShapeType.COLLIDER,
                    RaycastContext.FluidHandling.NONE, player)).getType() == HitResult.Type.MISS) {
                return feet;
            }
        }
        return null;
    }

    private static boolean mirror(Situation s) {
        BlockPos spot = inView(s.world(), s.player(), s.random(), 22.0, 34.0);
        if (spot == null) {
            lastFailure = "MIRROR: no open ground in view";
            return false;
        }
        SmileEntity black = spawnBlack(s, spot);
        if (black == null) {
            return false;
        }
        black.brain().setMode(BlackBrain.Mode.MIRROR);
        black.setFace(FaceState.RED);
        black.vanishAfter(20 * 75);
        return true;
    }

    private static boolean bodyNearby(Situation s) {
        return !s.world().getEntitiesByClass(SmileBodyEntity.class, s.player().getBoundingBox().expand(64.0),
                entity -> entity.isAlive() && !entity.isLeaving() && !entity.placedByHand()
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
            boolean white = s.whiteHere() && s.random().nextInt(3) > 0;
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

    /**
     * A sign. Mostly Black Smile's, until the white one has come; then mostly
     * the white one's. Never more often than {@link SmileWriting#SIGN_GAP}.
     */
    private static boolean sign(Situation s) {
        if (!SmileWriting.signAllowed(s.story(), s.now())) {
            lastFailure = "SIGN_AT_PLACE: a sign was left too recently";
            return false;
        }
        boolean white = s.whiteHere() && s.random().nextInt(3) > 0;
        SmileSigns.Voice voice = white ? SmileSigns.Voice.WHITE : SmileSigns.Voice.BLACK;
        String line = white ? SmileWriting.whiteLine(s.story(), s.player(), s.random())
                : SmileWriting.blackLine(s.story(), s.player(), s.random(), s.underground());
        BlockPos cell = SmileDirector.mapsPlaces(s.world()) ? SmileDirector.places(s.player()).predict() : null;
        // The middle of the area they keep going back to, or else their home itself.
        BlockPos place = cell != null ? cell.add(8, 8, 8) : s.home();
        if (place != null && Math.sqrt(place.getSquaredDistance(s.player().getBlockPos())) > 24.0) {
            BlockPos center = SmileSenses.floorAt(s.world(), place.getX(), place.getZ(), place.getY(), true);
            if (center != null && SmileWriting.leaveAt(s.world(), center, Vec3d.ofCenter(center.south(3)),
                    s.story(), voice, line) != null) {
                return true;
            }
        }
        // No known place far enough away: somewhere near, out of sight.
        return SmileWriting.leave(s.world(), s.player(), s.story(), voice, line, 14) != null;
    }

    /** Three slow knocks on a wall or door of the room the player is in. */
    private static boolean knocking(Situation s) {
        ServerWorld world = s.world();
        BlockPos at = null;
        for (BlockPos pos : BlockPos.iterateOutwards(s.player().getBlockPos(), 6, 2, 6)) {
            BlockState state = world.getBlockState(pos);
            if (state.getBlock() instanceof DoorBlock
                    || state.isSolidBlock(world, pos) && pos.getY() >= s.player().getBlockY()
                    && world.getBlockState(pos.offset(net.minecraft.util.math.Direction.UP)).isSolidBlock(world, pos.up())) {
                if (pos.getSquaredDistance(s.player().getBlockPos()) > 9.0) {
                    at = pos.toImmutable();
                    break;
                }
            }
        }
        if (at == null) {
            lastFailure = "KNOCKING: no wall to knock on";
            return false;
        }
        Vec3d pos = Vec3d.ofCenter(at);
        int count = 2 + s.random().nextInt(2);
        for (int i = 0; i < count; i++) {
            SmileIllusions.soundAt(world, pos, ModSounds.BLACK_KNOCK, 0.9f, 0.95f + s.random().nextFloat() * 0.08f,
                    1 + i * (14 + s.random().nextInt(5)));
        }
        return true;
    }

    /**
     * Black Smile, right behind the player, close enough to touch. It is there
     * until they turn round, and gone the moment they do.
     */
    private static boolean behindYou(Situation s) {
        Vec3d back = SmileSenses.behind(s.player(), 2.2, 0.0, s.random());
        BlockPos feet = SmileSenses.floorAt(s.world(), MathHelper.floor(back.x), MathHelper.floor(back.z),
                s.player().getBlockY(), s.underground());
        if (feet == null || Math.abs(feet.getY() - s.player().getBlockY()) > 1
                || !SmileSenses.isStandable(s.world(), feet)) {
            lastFailure = "BEHIND_YOU: no room behind them";
            return false;
        }
        if (SmileSenses.inViewCone(s.player(), Vec3d.ofCenter(feet), 0.2)) {
            lastFailure = "BEHIND_YOU: they would see it arrive";
            return false;
        }
        SmileEntity black = spawnBlack(s, feet);
        if (black == null) {
            return false;
        }
        black.brain().setMode(BlackBrain.Mode.BEHIND);
        black.setFace(FaceState.RED);
        black.vanishAfter(20 * 40);
        return true;
    }

    /**
     * The lights around the player go out, one at a time, as though something
     * walked past them. Each comes back by itself a few minutes later.
     */
    private static boolean lightsOut(Situation s) {
        ServerWorld world = s.world();
        List<BlockPos> lights = new ArrayList<>();
        for (BlockPos pos : BlockPos.iterateOutwards(s.player().getBlockPos(), 10, 4, 10)) {
            BlockState state = world.getBlockState(pos);
            if (state.isOf(Blocks.TORCH) || state.isOf(Blocks.WALL_TORCH)) {
                lights.add(pos.toImmutable());
                if (lights.size() >= 6) {
                    break;
                }
            }
        }
        if (lights.size() < 2) {
            lastFailure = "LIGHTS_OUT: fewer than two torches nearby";
            return false;
        }
        // Furthest first, so the dark walks towards them.
        lights.sort((a, b) -> Double.compare(b.getSquaredDistance(s.player().getBlockPos()),
                a.getSquaredDistance(s.player().getBlockPos())));
        long duration = 20L * 60L * 3L;
        int done = 0;
        for (BlockPos pos : lights) {
            if (!SmileTraces.editable(world, pos) || SmileTraces.isTraced(world, pos)) {
                continue;
            }
            long delay = 12L + done * (16L + s.random().nextInt(10));
            // Each goes out a moment after the last. Every one is put back by the traces.
            SmileIllusions.later(world, delay, () -> {
                BlockState state = world.getBlockState(pos);
                if ((state.isOf(Blocks.TORCH) || state.isOf(Blocks.WALL_TORCH))
                        && SmileTraces.place(world, pos, Blocks.AIR.getDefaultState(), duration)) {
                    world.playSound(null, pos, net.minecraft.sound.SoundEvents.BLOCK_FIRE_EXTINGUISH,
                            net.minecraft.sound.SoundCategory.BLOCKS, 0.3f, 1.6f);
                }
            });
            done++;
        }
        if (done == 0) {
            lastFailure = "LIGHTS_OUT: none could be changed";
            return false;
        }
        SmileIllusions.soundAt(world, s.player().getPos(), ModSounds.WHITE_BREATH, 0.5f, 0.9f,
                (int) (14L + done * 20L));
        return true;
    }

    /** Torches burning red, a candle on the floor. All of it goes back the way it was. */
    private static boolean homeChanged(Situation s) {
        BlockPos home = s.home();
        if (home == null) {
            return false;
        }
        ServerWorld world = s.world();
        if (!SmileSenses.areaLoaded(world, home, 10)) {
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
            if (replacement != null && redstoneQuiet(world, pos)
                    && SmileTraces.place(world, pos.toImmutable(), replacement, duration)) {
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

    /**
     * Would a lit redstone torch here set anything off? It powers the blocks
     * next to it, the block above it, and through that the blocks around that
     * one; pistons and dispensers also react to power one block above them.
     * If anything there could react (a door, a piston, TNT, a lamp, dust, a
     * rail, anything with a block entity), the torch is left as it is.
     */
    static boolean redstoneQuiet(ServerWorld world, BlockPos torch) {
        BlockPos above = torch.up();
        for (net.minecraft.util.math.Direction d : net.minecraft.util.math.Direction.values()) {
            if (!inert(world, torch.offset(d)) || !inert(world, above.offset(d))
                    || !inert(world, torch.offset(d).down())) {
                return false;
            }
        }
        return true;
    }

    private static boolean inert(ServerWorld world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        if (state.isAir()) {
            return true;
        }
        if (world.getBlockEntity(pos) != null || state.emitsRedstonePower()) {
            return false;
        }
        net.minecraft.block.Block block = state.getBlock();
        return !(block instanceof DoorBlock || block instanceof net.minecraft.block.TrapdoorBlock
                || block instanceof net.minecraft.block.FenceGateBlock || block instanceof net.minecraft.block.PistonBlock
                || block instanceof net.minecraft.block.PistonHeadBlock || block instanceof net.minecraft.block.TntBlock
                || block instanceof net.minecraft.block.NoteBlock || block instanceof net.minecraft.block.RedstoneLampBlock
                || block instanceof net.minecraft.block.AbstractRailBlock || block instanceof net.minecraft.block.BulbBlock
                || block instanceof net.minecraft.block.RedstoneWireBlock
                || block instanceof net.minecraft.block.AbstractRedstoneGateBlock
                || block instanceof net.minecraft.block.BellBlock);
    }

    /**
     * The first time the white one is seen. It is night; it stands far off in the
     * open, in front of the player, pale and still, and is gone if they walk
     * towards it. Returns true once it is standing there.
     */
    public static boolean whiteArrival(Situation s) {
        if (bodyNearby(s)) {
            lastFailure = "arrival: one of them is already here";
            return false;
        }
        BlockPos spot = s.underground() ? null : inView(s.world(), s.player(), s.random(), 28.0, 40.0);
        if (spot == null) {
            spot = SmileSenses.findVantage(s.world(), s.player(), null, 24.0, 40.0);
        }
        if (spot == null) {
            lastFailure = "arrival: nowhere in sight to stand";
            return false;
        }
        WhiteSmileEntity white = spawnWhite(s, spot, WhitePhase.SPECTRAL);
        if (white == null) {
            return false;
        }
        white.brain().setVisitor(false);
        white.faceTowards(s.player().getEyePos());
        white.vanishAfter(20 * 60);
        s.story().noteEncounter("WHITE_ARRIVAL", s.now());
        return true;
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
        black.refreshPositionAndAngles(spot.getX() + 0.5, SmileSenses.standingY(world, spot), spot.getZ() + 0.5,
                0.0f, 0.0f);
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
        white.refreshPositionAndAngles(spot.getX() + 0.5, SmileSenses.standingY(world, spot), spot.getZ() + 0.5,
                0.0f, 0.0f);
        white.faceTowards(player.getPos());
        white.setPhase(phase);
        // Faint at first; a little more solid every night it has been here.
        SmileStory story = SmileDirector.story(player);
        int nights = story.whiteArrived ? Math.max(0, story.daysLived - story.whiteArrivedDay) : 0;
        float solid = phase == WhitePhase.SPECTRAL ? Math.min(0.85f, 0.45f + 0.08f * nights) : 1.0f;
        white.setMaterialized(solid);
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
