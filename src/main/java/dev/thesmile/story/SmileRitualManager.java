package dev.thesmile.story;

import dev.thesmile.SmileConfig;
import dev.thesmile.TheSmile;
import dev.thesmile.ai.BlackBrain;
import dev.thesmile.ai.Chapter;
import dev.thesmile.ai.EncounterDirector;
import dev.thesmile.ai.SmileDirector;
import dev.thesmile.block.ModBlocks;
import dev.thesmile.dialogue.DialogueEngine;
import dev.thesmile.entity.Gesture;
import dev.thesmile.entity.SmileBodyEntity;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.entity.VesselEntity;
import dev.thesmile.entity.WhitePhase;
import dev.thesmile.entity.WhiteSmileEntity;
import dev.thesmile.registry.ModEntities;
import dev.thesmile.registry.ModParticles;
import dev.thesmile.registry.ModSounds;
import net.minecraft.block.BlockState;
import net.minecraft.block.CandleBlock;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.math.MathHelper;
import org.joml.Vector3f;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The three rituals, played as short scenes in the world.
 * <p>
 * An altar only works inside a circle of at least four ritual stones. Offerings
 * are laid on it one at a time by hand (right-click while holding one), and are
 * remembered in the save, so nothing is lost if the player leaves half way.
 * When the last one is laid down, the scene plays:
 * <ul>
 * <li><b>first</b>: one body with two heads rises out of the altar and slowly
 * tears in two. The black half shakes its head at the player and is gone; the
 * white half stays, mostly not there.</li>
 * <li><b>second</b>: in the cave, White Smile becomes solid while the candles in
 * the room go out one by one and Black Smile arrives too late to stop it.</li>
 * <li><b>seal</b>: the torn pages go back in, Black Smile holds the altar, and
 * White Smile is pulled away.</li>
 * </ul>
 */
public final class SmileRitualManager {
    /** A scene in progress. */
    public static final class Running {
        final String kind;
        final UUID player;
        final BlockPos altar;
        final long start;
        final List<Step> steps = new ArrayList<>();
        int next;
        @Nullable
        UUID vessel;
        @Nullable
        UUID black;
        @Nullable
        UUID white;

        Running(String kind, UUID player, BlockPos altar, long start) {
            this.kind = kind;
            this.player = player;
            this.altar = altar;
            this.start = start;
        }

        public String kind() {
            return this.kind;
        }

        public long elapsed(ServerWorld world) {
            return world.getTime() - this.start;
        }
    }

    private record Step(int at, Consumer<Scene> action) {
    }

    /** What a step gets to work with. */
    private record Scene(ServerWorld world, ServerPlayerEntity player, Running running, Vec3d center) {
        @Nullable
        <T extends Entity> T entity(@Nullable UUID id, Class<T> type) {
            if (id == null) {
                return null;
            }
            Entity entity = this.world.getEntity(id);
            return type.isInstance(entity) && entity.isAlive() ? type.cast(entity) : null;
        }
    }

    private static final Map<ServerWorld, Running> RUNNING = new HashMap<>();

    private SmileRitualManager() {
    }

    @Nullable
    public static Running running(ServerWorld world) {
        return RUNNING.get(world);
    }

    // -------------------------------------------------------------- the altar

    /** Which ritual this altar is for right now, or null if none. */
    @Nullable
    public static String expected(SmileStory story) {
        return switch (Chapter.byId(story.chapter)) {
            case RITUAL -> "first";
            case CAVE -> "second";
            case TRUTH -> "seal";
            default -> null;
        };
    }

    public static Map<Item, Integer> needs(String kind) {
        return switch (kind) {
            case "first" -> SmileQuests.FIRST_RITUAL;
            case "second" -> SmileQuests.SECOND_RITUAL;
            default -> SmileQuests.SEALING;
        };
    }

    /** How many ritual stones stand around the altar, within three blocks, at its own height. */
    public static int circle(ServerWorld world, BlockPos altar) {
        int stones = 0;
        for (BlockPos pos : BlockPos.iterate(altar.add(-3, -1, -3), altar.add(3, 1, 3))) {
            if (world.getBlockState(pos).isOf(ModBlocks.RITUAL_STONE)) {
                stones++;
            }
        }
        return stones;
    }

    /** A right click on an altar. Always handles the click; returns whether anything changed. */
    public static boolean useAltar(ServerWorld world, ServerPlayerEntity player, BlockPos pos) {
        SmileStory story = SmileDirector.story(player);
        if (RUNNING.containsKey(world)) {
            return false;
        }
        String kind = expected(story);
        if (kind == null) {
            hint(player, "The altar is cold. It is not waiting for anything from you yet.");
            return false;
        }
        int stones = circle(world, pos);
        if (stones < 4) {
            int missing = 4 - stones;
            showSpots(world, pos);
            hint(player, missing + (missing == 1 ? " more ritual stone" : " more ritual stones")
                    + ". Put them where the marks are: two blocks out from the altar, one on each side.");
            return false;
        }
        if (kind.equals("second") && story.hasCaveTarget()
                && pos.getSquaredDistance(new BlockPos(story.caveX, story.caveY, story.caveZ)) > 24 * 24) {
            hint(player, "Not here. The map knows where.");
            return false;
        }
        Map<Item, Integer> needs = needs(kind);
        if (!kind.equals(story.ritualRunning)) {
            story.offerings.clear();
            story.ritualRunning = kind;
        }
        ItemStack held = player.getMainHandStack();
        Item item = SmileQuests.canonical(held.getItem());
        String id = Registries.ITEM.getId(item).toString();
        int want = needs.getOrDefault(item, 0);
        int given = story.offerings.getOrDefault(id, 0);
        if (want > 0 && given < want) {
            // The whole stack goes at once, up to what is still wanted: one click,
            // not eleven.
            int take = Math.min(want - given, player.isCreative() ? want - given : held.getCount());
            held.decrementUnlessCreative(take, player);
            story.offerings.put(id, given + take);
            story.altarX = pos.getX();
            story.altarY = pos.getY();
            story.altarZ = pos.getZ();
            Vec3d top = Vec3d.ofCenter(pos).add(0.0, 0.7, 0.0);
            world.playSound(null, top.x, top.y, top.z, ModSounds.RITUAL_OFFER, SoundCategory.BLOCKS,
                    0.9f * SmileConfig.INSTANCE.volume, 0.8f + 0.1f * given);
            world.spawnParticles(ModParticles.RITUAL_GLYPH, top.x, top.y, top.z, 10, 0.3, 0.2, 0.3, 0.02);
            hint(player, SmileQuests.progress(needs, story.offerings));
            if (complete(needs, story.offerings)) {
                begin(world, player, pos, kind);
            }
            return true;
        }
        hint(player, "The altar wants: " + SmileQuests.progress(needs, story.offerings));
        return false;
    }

    private static boolean complete(Map<Item, Integer> needs, Map<String, Integer> offered) {
        for (Map.Entry<Item, Integer> entry : needs.entrySet()) {
            if (offered.getOrDefault(Registries.ITEM.getId(entry.getKey()).toString(), 0) < entry.getValue()) {
                return false;
            }
        }
        return true;
    }

    private static void hint(ServerPlayerEntity player, String text) {
        player.sendMessage(Text.literal(text).formatted(Formatting.DARK_GRAY, Formatting.ITALIC), true);
    }

    // ---------------------------------------------------------------- scenes

    /** Starts a scene. Commands and tests can call this directly. */
    public static boolean begin(ServerWorld world, ServerPlayerEntity player, BlockPos altar, String kind) {
        if (RUNNING.containsKey(world)) {
            return false;
        }
        Running running = new Running(kind, player.getUuid(), altar.toImmutable(), world.getTime());
        switch (kind) {
            case "first" -> first(running);
            case "second" -> second(running);
            case "seal" -> seal(running);
            default -> {
                return false;
            }
        }
        RUNNING.put(world, running);
        SmileDirector.purgeEncounters(player, kind.equals("second"));
        return true;
    }

    // ------------------------------------------------------- placement marks

    /** Altars showing where their stones go, and until when. */
    private static final Map<BlockPos, Long> MARKED = new HashMap<>();
    private static final Map<BlockPos, ServerWorld> MARKED_IN = new HashMap<>();

    /** The four places the book shows: two blocks out from the altar, on each side. */
    public static List<BlockPos> spots(BlockPos altar) {
        List<BlockPos> spots = new ArrayList<>();
        for (Direction side : Direction.Type.HORIZONTAL) {
            spots.add(altar.offset(side, 2));
        }
        return spots;
    }

    /** For ten seconds, mark every spot round this altar that still has no stone. */
    public static void showSpots(ServerWorld world, BlockPos altar) {
        BlockPos key = altar.toImmutable();
        MARKED.put(key, world.getTime() + 200);
        MARKED_IN.put(key, world);
        markSpots(world, key);
    }

    /** How many spots are marked right now (for the tests). */
    public static int markedSpots(ServerWorld world, BlockPos altar) {
        Long until = MARKED.get(altar);
        if (until == null || until < world.getTime() || MARKED_IN.get(altar) != world) {
            return 0;
        }
        int open = 0;
        for (BlockPos spot : spots(altar)) {
            if (!world.getBlockState(spot).isOf(ModBlocks.RITUAL_STONE)) {
                open++;
            }
        }
        return open;
    }

    private static void markSpots(ServerWorld world, BlockPos altar) {
        int open = 0;
        for (BlockPos spot : spots(altar)) {
            if (world.getBlockState(spot).isOf(ModBlocks.RITUAL_STONE)) {
                continue;
            }
            open++;
            Vec3d at = Vec3d.ofBottomCenter(spot);
            world.spawnParticles(ModParticles.RITUAL_GLYPH, at.x, at.y + 0.15, at.z, 6, 0.25, 0.02, 0.25, 0.0);
            world.spawnParticles(ParticleTypes.END_ROD, at.x, at.y + 0.2, at.z, 3, 0.05, 0.3, 0.05, 0.01);
        }
        if (open == 0 || !world.getBlockState(altar).isOf(ModBlocks.RITUAL_ALTAR)) {
            MARKED.remove(altar);
            MARKED_IN.remove(altar);
        }
    }

    private static void tickMarks(ServerWorld world) {
        if (MARKED.isEmpty() || world.getTime() % 8 != 0) {
            return;
        }
        for (BlockPos altar : new ArrayList<>(MARKED.keySet())) {
            if (MARKED_IN.get(altar) != world) {
                continue;
            }
            if (MARKED.get(altar) < world.getTime()) {
                MARKED.remove(altar);
                MARKED_IN.remove(altar);
                continue;
            }
            markSpots(world, altar);
        }
    }

    public static void tick(ServerWorld world) {
        tickMarks(world);
        Running running = RUNNING.get(world);
        if (running == null) {
            return;
        }
        ServerPlayerEntity player = world.getServer().getPlayerManager().getPlayer(running.player);
        if (player == null) {
            player = SmileDirector.offlineTestPlayer(running.player);
        }
        if (player == null || player.getEntityWorld() != world) {
            // The player left mid-scene: it stops, and the offerings wait on the altar.
            abort(world, running);
            return;
        }
        Scene scene = new Scene(world, player, running, Vec3d.ofBottomCenter(running.altar).add(0.0, 1.0, 0.0));
        long elapsed = running.elapsed(world);
        while (running.next < running.steps.size() && running.steps.get(running.next).at() <= elapsed) {
            Step step = running.steps.get(running.next++);
            try {
                step.action().accept(scene);
            } catch (RuntimeException exception) {
                TheSmile.LOGGER.warn("[THE SMILE] a ritual step failed", exception);
            }
        }
        // Between steps the circle breathes.
        if (elapsed % 10 == 0) {
            glyphRing(world, running.altar, 6);
        }
        if (elapsed % 2 == 0) {
            bleed(world, running, elapsed);
        }
        if (running.next >= running.steps.size()) {
            RUNNING.remove(world);
        }
    }

    // ----------------------------------------------------------- the blood

    private static final DustParticleEffect BLOOD = new DustParticleEffect(new Vector3f(0.55f, 0.0f, 0.02f), 1.6f);
    private static final DustParticleEffect EMBER = new DustParticleEffect(new Vector3f(1.0f, 0.08f, 0.04f), 0.9f);
    private static final BlockStateParticleEffect DRIP =
            new BlockStateParticleEffect(ParticleTypes.FALLING_DUST, Blocks.RED_CONCRETE.getDefaultState());

    /**
     * What every ritual looks like while it runs: a ring of blood turning on
     * the ground, red cracks of light climbing from each stone to the altar,
     * black smoke rising off it, and a slow rain of red falling into the
     * circle. It builds over the first ten seconds; the seal burns hottest.
     * Particles only: nothing in the world is changed.
     */
    private static void bleed(ServerWorld world, Running running, long elapsed) {
        float build = MathHelper.clamp(elapsed / 200.0f, 0.15f, 1.0f);
        float heat = running.kind.equals("seal") ? 1.0f : running.kind.equals("second") ? 0.85f : 0.7f;
        Vec3d altar = Vec3d.ofBottomCenter(running.altar);
        // The ring: blood on the floor, turning.
        double spin = elapsed * 0.045;
        int points = 10;
        for (int i = 0; i < points; i++) {
            double a = spin + i * Math.PI * 2.0 / points;
            world.spawnParticles(BLOOD, altar.x + Math.cos(a) * 2.3, altar.y + 0.08, altar.z + Math.sin(a) * 2.3,
                    1, 0.02, 0.0, 0.02, 0.0);
        }
        // From each stone a line of embers crawls in to the altar.
        double reach = (elapsed % 40) / 40.0;
        for (BlockPos spot : spots(running.altar)) {
            Vec3d from = Vec3d.ofBottomCenter(spot).add(0.0, 1.05, 0.0);
            Vec3d at = from.lerp(altar.add(0.0, 1.05, 0.0), reach);
            world.spawnParticles(EMBER, at.x, at.y, at.z, 1, 0.03, 0.03, 0.03, 0.0);
        }
        // Black smoke rising off the altar.
        if (world.random.nextFloat() < build) {
            world.spawnParticles(ParticleTypes.LARGE_SMOKE, altar.x, altar.y + 1.1, altar.z,
                    1 + (int) (2 * heat), 0.18, 0.05, 0.18, 0.015);
            world.spawnParticles(ParticleTypes.SQUID_INK, altar.x, altar.y + 1.3, altar.z,
                    1, 0.25, 0.25, 0.25, 0.01);
        }
        // Red falling into the circle, as if from nowhere.
        int drops = (int) (3 * build * heat);
        for (int i = 0; i < drops; i++) {
            double a = world.random.nextDouble() * Math.PI * 2.0;
            double r = world.random.nextDouble() * 2.6;
            world.spawnParticles(DRIP, altar.x + Math.cos(a) * r, altar.y + 4.5 + world.random.nextDouble() * 2.0,
                    altar.z + Math.sin(a) * r, 1, 0.0, 0.0, 0.0, 0.0);
        }
        // Now and then the altar spits embers upward.
        if (elapsed % 30 == 0) {
            world.spawnParticles(ParticleTypes.LAVA, altar.x, altar.y + 1.0, altar.z, (int) (3 * heat), 0.1, 0.0, 0.1, 0.0);
            world.spawnParticles(EMBER, altar.x, altar.y + 1.6, altar.z, (int) (14 * heat), 0.25, 0.6, 0.25, 0.02);
        }
    }

    private static void abort(ServerWorld world, Running running) {
        for (UUID id : new UUID[]{running.vessel, running.black, running.white}) {
            if (id != null && world.getEntity(id) instanceof SmileBodyEntity body) {
                body.removeQuietly();
            }
        }
        RUNNING.remove(world);
    }

    private static void at(Running running, int tick, Consumer<Scene> action) {
        running.steps.add(new Step(tick, action));
    }

    private static void sound(Scene scene, SoundEvent sound, float volume, float pitch) {
        scene.world().playSound(null, scene.center().x, scene.center().y, scene.center().z, sound,
                SoundCategory.AMBIENT, volume * SmileConfig.INSTANCE.volume, pitch);
    }

    private static void glyphRing(ServerWorld world, BlockPos altar, int count) {
        for (int i = 0; i < count; i++) {
            double angle = world.getRandom().nextDouble() * Math.PI * 2.0;
            world.spawnParticles(ModParticles.RITUAL_GLYPH, altar.getX() + 0.5 + Math.cos(angle) * 3.0,
                    altar.getY() + 0.2, altar.getZ() + 0.5 + Math.sin(angle) * 3.0, 1, 0.05, 0.05, 0.05, 0.01);
        }
    }

    // ------------------------------------------------------------ the first

    private static void first(Running running) {
        at(running, 0, scene -> {
            sound(scene, ModSounds.RITUAL_BUILD, 1.0f, 1.0f);
            sound(scene, ModSounds.RITUAL_WHISPERS, 0.9f, 1.0f);
            SmileDirector.cinematic(scene.player(), "pulse", 500, 0.6f);
            SmileDialogueManager.narrate(scene.world(), scene.player(), "The stones answer the altar.", 10);
        });
        at(running, 40, scene -> {
            VesselEntity vessel = ModEntities.VESSEL.create(scene.world());
            if (vessel == null) {
                return;
            }
            vessel.refreshPositionAndAngles(scene.center().x, scene.center().y, scene.center().z, 0.0f, 0.0f);
            vessel.faceTowards(scene.player().getPos());
            vessel.setFocusId(scene.player().getUuid());
            scene.world().spawnEntity(vessel);
            vessel.arrive();
            running.vessel = vessel.getUuid();
            sound(scene, ModSounds.RITUAL_ENERGY, 1.0f, 0.9f);
        });
        for (int t = 60; t <= 360; t += 10) {
            final float split = (t - 60) / 300.0f;
            final int tick = t;
            at(running, t, scene -> {
                VesselEntity vessel = scene.entity(running.vessel, VesselEntity.class);
                if (vessel == null) {
                    return;
                }
                vessel.setSplit(split);
                vessel.faceTowards(scene.player().getPos());
                if (tick == 60) {
                    vessel.gesture(Gesture.STRAIN);
                }
                if (tick % 60 == 0) {
                    sound(scene, ModSounds.RITUAL_ENERGY, 0.6f + split * 0.5f, 0.8f + split * 0.3f);
                }
            });
        }
        at(running, 200, scene -> SmileDialogueManager.narrate(scene.world(), scene.player(),
                "It has two heads. Both of them are looking at you.", 1));
        at(running, 360, scene -> {
            VesselEntity vessel = scene.entity(running.vessel, VesselEntity.class);
            if (vessel != null) {
                vessel.vanish();
            }
            sound(scene, ModSounds.RITUAL_SPLIT, 1.0f, 1.0f);
            SmileDirector.cinematic(scene.player(), "flash", 6, 1.0f);
            Vec3d c = scene.center();
            Vec3d side = sideways(scene);
            SmileEntity black = EncounterDirector.spawnBlack(scene.world(), scene.player(),
                    BlockPos.ofFloored(c.add(side.multiply(1.3))).down());
            if (black != null) {
                black.brain().setMode(BlackBrain.Mode.SCENE);
                black.brain().setFeintAllowed(false);
                running.black = black.getUuid();
            }
            WhiteSmileEntity white = EncounterDirector.spawnWhite(scene.world(), scene.player(),
                    BlockPos.ofFloored(c.subtract(side.multiply(1.3))).down(), WhitePhase.SPECTRAL);
            if (white != null) {
                white.setMaterialized(0.15f);
                running.white = white.getUuid();
            }
        });
        at(running, 385, scene -> {
            SmileEntity black = scene.entity(running.black, SmileEntity.class);
            if (black != null) {
                black.faceTowards(scene.player().getEyePos());
                black.gesture(Gesture.SHAKE_HEAD);
                SmileDialogueManager.blackSay(scene.world(), scene.player(), "NO", 10);
            }
        });
        at(running, 430, scene -> {
            SmileEntity black = scene.entity(running.black, SmileEntity.class);
            if (black != null) {
                black.vanish();
            }
        });
        at(running, 455, scene -> {
            WhiteSmileEntity white = scene.entity(running.white, WhiteSmileEntity.class);
            if (white != null) {
                white.gesture(Gesture.WAVE);
            }
            finish(scene);
            SmileChapterManager.advance(scene.world(), scene.player(), Chapter.FIRST_SUMMONING);
        });
        at(running, 500, scene -> {
            SmileDirector.story(scene.player()).ritualComplete = true;
            SmileChapterManager.advance(scene.world(), scene.player(), Chapter.WHITE_HELP);
        });
    }

    // ----------------------------------------------------------- the second

    private static void second(Running running) {
        at(running, 0, scene -> {
            sound(scene, ModSounds.RITUAL_BUILD, 1.0f, 0.8f);
            sound(scene, ModSounds.RITUAL_WHISPERS, 1.0f, 0.85f);
            SmileDirector.cinematic(scene.player(), "pulse", 340, 0.8f);
            WhiteSmileEntity white = DialogueEngine.nearestWhite(scene.world(), scene.player());
            Vec3d spot = scene.center().subtract(sideways(scene).multiply(0.0));
            if (white == null) {
                white = EncounterDirector.spawnWhite(scene.world(), scene.player(), BlockPos.ofFloored(spot).down(),
                        WhitePhase.SPECTRAL);
            } else {
                white.refreshPositionAndAngles(spot.x, spot.y, spot.z, white.getYaw(), 0.0f);
            }
            if (white != null) {
                white.freeze();
                running.white = white.getUuid();
                white.gesture(Gesture.STRAIN);
            }
        });
        for (int t = 20; t <= 300; t += 10) {
            final float progress = t / 300.0f;
            at(running, t, scene -> {
                WhiteSmileEntity white = scene.entity(running.white, WhiteSmileEntity.class);
                if (white != null) {
                    white.setMaterialized(Math.max(white.materialized(), 0.4f + 0.6f * progress));
                    white.refreshPositionAndAngles(scene.center().x, scene.center().y, scene.center().z,
                            white.getYaw(), 0.0f);
                    white.faceTowards(scene.player().getPos());
                }
                extinguishOne(scene.world(), running.altar);
            });
        }
        at(running, 60, scene -> sound(scene, ModSounds.RITUAL_TRANSFORM, 1.0f, 1.0f));
        at(running, 100, scene -> {
            BlockPos spot = BlockPos.ofFloored(scene.center().add(sideways(scene).multiply(4.0))).down();
            SmileEntity black = EncounterDirector.spawnBlack(scene.world(), scene.player(), spot);
            if (black != null) {
                black.brain().setMode(BlackBrain.Mode.SCENE);
                black.brain().setFeintAllowed(false);
                black.vanishAfter(400);
                running.black = black.getUuid();
                black.gesture(Gesture.PALM_STOP);
            }
            SmileDialogueManager.blackSay(scene.world(), scene.player(), "NO", 8);
        });
        at(running, 170, scene -> {
            SmileEntity black = scene.entity(running.black, SmileEntity.class);
            if (black != null) {
                black.gesture(Gesture.SHAKE_HEAD);
            }
            SmileDialogueManager.blackSay(scene.world(), scene.player(), "STOP", 4);
        });
        at(running, 300, scene -> {
            WhiteSmileEntity white = scene.entity(running.white, WhiteSmileEntity.class);
            if (white != null) {
                white.setPhase(WhitePhase.COMPLETE);
                white.gesture(Gesture.HEAD_TILT);
                scene.world().spawnParticles(ModParticles.SPECTRAL_WISP, white.getX(), white.getY() + 1.0,
                        white.getZ(), 60, 0.4, 1.0, 0.4, 0.04);
            }
            sound(scene, ModSounds.RITUAL_SURGE, 1.0f, 0.9f);
            SmileDirector.cinematic(scene.player(), "flash", 8, 1.0f);
        });
        at(running, 330, scene -> {
            SmileEntity black = scene.entity(running.black, SmileEntity.class);
            if (black != null) {
                black.faceTowards(scene.player().getEyePos());
                black.gesture(Gesture.SHAKE_HEAD);
                black.vanishAfter(60);
            }
            SmileDialogueManager.blackSay(scene.world(), scene.player(), "YOU HELPED HIM", 10);
        });
        at(running, 400, scene -> {
            SmileStory story = SmileDirector.story(scene.player());
            story.secondDone = true;
            finish(scene);
            SmileChapterManager.advance(scene.world(), scene.player(), Chapter.SECOND_SUMMONING);
        });
    }

    /** Puts out one lit candle or lantern in the room, as part of the scene. Not restored. */
    private static void extinguishOne(ServerWorld world, BlockPos altar) {
        for (BlockPos pos : BlockPos.iterate(altar.add(-6, -1, -6), altar.add(6, 3, 6))) {
            BlockState state = world.getBlockState(pos);
            if (state.getBlock() instanceof CandleBlock && state.get(CandleBlock.LIT)) {
                world.setBlockState(pos, state.with(CandleBlock.LIT, false));
                world.playSound(null, pos, net.minecraft.sound.SoundEvents.BLOCK_CANDLE_EXTINGUISH,
                        SoundCategory.BLOCKS, 1.0f, 0.8f);
                return;
            }
            if (state.isOf(Blocks.SOUL_LANTERN) && world.getRandom().nextInt(4) == 0) {
                world.setBlockState(pos, Blocks.CHAIN.getDefaultState()
                        .with(Properties.AXIS, net.minecraft.util.math.Direction.Axis.Y));
                return;
            }
        }
    }

    // --------------------------------------------------------------- sealing

    private static void seal(Running running) {
        at(running, 0, scene -> {
            sound(scene, ModSounds.RITUAL_WHISPERS, 1.0f, 0.7f);
            SmileDirector.cinematic(scene.player(), "pulse", 280, 1.0f);
            SmileEntity black = EncounterDirector.spawnBlack(scene.world(), scene.player(),
                    BlockPos.ofFloored(scene.center().add(sideways(scene).multiply(1.5))).down());
            if (black != null) {
                black.brain().setMode(BlackBrain.Mode.SCENE);
                black.brain().setFeintAllowed(false);
                black.vanishAfter(600);
                running.black = black.getUuid();
            }
        });
        at(running, 50, scene -> {
            BlockPos spot = dev.thesmile.ai.SmileSenses.findVantage(scene.world(), scene.player(), null, 8.0, 14.0);
            if (spot != null) {
                WhiteSmileEntity white = EncounterDirector.spawnWhite(scene.world(), scene.player(), spot,
                        WhitePhase.HOSTILE);
                if (white != null) {
                    white.vanishAfter(600);
                    running.white = white.getUuid();
                }
            }
            DialogueEngine.speak(scene.world(), scene.player(), "idle", 5);
        });
        at(running, 90, scene -> {
            SmileEntity black = scene.entity(running.black, SmileEntity.class);
            if (black != null) {
                black.gesture(Gesture.PALM_STOP);
            }
            sound(scene, ModSounds.RITUAL_ENERGY, 1.0f, 0.7f);
        });
        at(running, 160, scene -> {
            WhiteSmileEntity white = scene.entity(running.white, WhiteSmileEntity.class);
            if (white != null) {
                white.gesture(Gesture.REACH);
                white.playAt(scene.world(), ModSounds.WHITE_SHRIEK, 1.0f, 0.8f);
            }
        });
        at(running, 210, scene -> {
            WhiteSmileEntity white = scene.entity(running.white, WhiteSmileEntity.class);
            if (white != null) {
                white.vanish();
            }
            sound(scene, ModSounds.RITUAL_SEAL, 1.0f, 1.0f);
            SmileDirector.cinematic(scene.player(), "flash", 10, 1.0f);
        });
        at(running, 250, scene -> {
            SmileEntity black = scene.entity(running.black, SmileEntity.class);
            if (black != null) {
                black.faceTowards(scene.player().getEyePos());
                black.gesture(Gesture.HEAD_TILT);
            }
        });
        at(running, 300, scene -> {
            SmileStory story = SmileDirector.story(scene.player());
            story.pagesFound = 3;
            finish(scene);
            SmileChapterManager.ending(scene.world(), scene.player(), SmileChapterManager.sealedEnding(story));
        });
    }

    private static void finish(Scene scene) {
        SmileStory story = SmileDirector.story(scene.player());
        story.offerings.clear();
        story.ritualRunning = "";
    }

    /** A horizontal vector to the right of the line from the player to the altar. */
    private static Vec3d sideways(Scene scene) {
        Vec3d toAltar = scene.center().subtract(scene.player().getPos()).multiply(1.0, 0.0, 1.0);
        if (toAltar.lengthSquared() < 0.01) {
            toAltar = new Vec3d(0.0, 0.0, 1.0);
        }
        toAltar = toAltar.normalize();
        return new Vec3d(-toAltar.z, 0.0, toAltar.x);
    }

    public static void clear(ServerWorld world) {
        RUNNING.remove(world);
    }
}
